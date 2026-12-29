package uk.co.gitwork.foundry.core.recorder

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.api.FoundryJson
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * The recordings on this phone: a folder each, with the sound and one small file saying what has
 * been done with it. That file is replaced whole, so a crash leaves the old one or the new one.
 */
class RecordingStore(private val root: File, private val format: RecordingFormat = RecordingFormat()) {
    private val lock = Mutex()
    private var loaded = false
    private val state = MutableStateFlow<List<LocalRecording>>(emptyList())

    private val notes = ConcurrentHashMap<String, String>()

    /** The note a recording became, if the phone has let go of it since the app was opened. */
    fun noteOf(id: String): String? = notes[id]

    /** Newest first. Empty until [load]. */
    val recordings: StateFlow<List<LocalRecording>> = state

    fun folder(id: String) = File(root, id)
    fun file(id: String, part: Int) = File(folder(id), "part-%05d.wav".format(part))
    fun files(r: LocalRecording): List<File> = r.sound.map { file(r.id, it.index) }

    suspend fun load(): List<LocalRecording> = locked { state.value }

    suspend fun get(id: String): LocalRecording? = locked { state.value.firstOrNull { it.id == id } }

    suspend fun add(r: LocalRecording) = locked {
        folder(r.id).mkdirs()
        write(r)
        state.value = (state.value.filterNot { it.id == r.id } + r).sortedByDescending { it.startedAt }
    }

    /** Null if it has been deleted meanwhile: whoever was working on it has nothing left to do. */
    suspend fun update(id: String, change: (LocalRecording) -> LocalRecording): LocalRecording? = locked {
        val old = state.value.firstOrNull { it.id == id } ?: return@locked null
        val new = change(old)
        if (new != old) {
            write(new)
            state.value = state.value.map { if (it.id == id) new else it }
        }
        new
    }

    suspend fun remove(id: String) {
        locked {
            state.value = state.value.filterNot { it.id == id }
            folder(id).deleteRecursively()
        }
    }

    /**
     * Foundry has everything, so it all goes. Bookmarks it wouldn't take are kept, without the sound.
     * False if there's still something to tell it: renamed, filed or deleted a moment ago. Looked at and
     * let go of in one step, so nothing can be picked in between and lost.
     */
    suspend fun finish(id: String): Boolean = locked {
        val r = state.value.firstOrNull { it.id == id } ?: return@locked true
        if (r.owesChange || r.deleting) return@locked false
        r.upload.noteId?.let { notes[id] = it }
        if (r.bookmarks.isEmpty() || r.upload.bookmarksSent) {
            state.value = state.value.filterNot { it.id == id }
            folder(id).deleteRecursively()
        } else {
            val kept = r.copy(finished = true, transcript = r.transcript.copy(lines = emptyList()))
            write(kept)
            state.value = state.value.map { if (it.id == id) kept else it }
            r.parts.forEach { file(id, it.index).delete() }
        }
        true
    }

    /** Deleted for the person at once. What Foundry holds is deleted when it can be reached. */
    suspend fun delete(id: String) {
        val r = get(id) ?: return
        if (r.upload.uploadId == null) return remove(id)
        // Whatever stopped it being sent doesn't stop it being deleted.
        update(id) { it.copy(deleting = true, upload = it.upload.copy(stuck = false, nextAt = 0, attempts = 0, problem = null)) }
        locked { r.parts.forEach { file(id, it.index).delete() } }
    }

    /**
     * Puts right anything a crash, a kill or a flat battery left half written. Nothing is believed from
     * the note of it: every file is measured and hashed again. One is dropped only when all of it was read
     * and there was no sound in it. One that couldn't be read is kept, and tried again next time.
     * [recording] is the one being made now, if any. Returns the ids put right.
     */
    suspend fun recover(recording: String? = null): List<String> {
        val cutOff = load().filter { it.isUnfinished && it.id != recording }
        return cutOff.mapNotNull { r ->
            try {
                val parts = locked { measure(r.id) }
                when {
                    parts.isNotEmpty() -> {
                        update(r.id) { it.copy(parts = parts, durationMs = parts.sumOf { p -> p.durationMs }, capture = CaptureState.RECOVERED) }
                        r.id
                    }
                    // It had sound once, so files that aren't there now are a fault, not silence.
                    r.parts.isNotEmpty() -> { unreadable(r.id); null }
                    else -> { remove(r.id); null }
                }
            } catch (_: IOException) { unreadable(r.id); null }
        }
    }

    private fun measure(id: String): List<LocalRecording.Part> {
        val files = folder(id).listFiles() ?: throw IOException("The recording\u2019s folder couldn\u2019t be read.")
        return files.mapNotNull { f -> Regex("part-(\\d{5})\\.wav").matchEntire(f.name)?.let { it.groupValues[1].toInt() to f } }
            .sortedBy { it.first }.mapNotNull { (index, f) ->
                val sound = Wav.repair(f, format.sampleRateHz, format.channels, format.bitsPerSample)
                if (sound == 0L) { f.delete(); null } else LocalRecording.Part(index, f.length(), sound * 1000 / format.bytesPerSecond, Wav.sha256(f))
            }
    }

    /** Still unfinished, so the next launch tries again. Said in memory only: the disk may be what's at fault. */
    private suspend fun unreadable(id: String) = locked {
        state.value = state.value.map { if (it.id == id) it.copy(capture = CaptureState.UNREADABLE) else it }
    }

    /** Bookmarks that couldn't be sent outlive the sound by a month, which is as long as Foundry keeps it to play. */
    suspend fun prune(now: Long) = load().filter { it.finished && now - it.startedAt > KEPT_MS }.forEach { remove(it.id) }

    private suspend fun <T> locked(work: () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!loaded) read()?.let { state.value = it; loaded = true }
            work()
        }
    }

    /** Null when the phone couldn't say what's there, which is not the same as nothing: it's asked again. */
    private fun read(): List<LocalRecording>? = (root.listFiles() ?: if (root.exists()) null else emptyArray())?.mapNotNull { folder ->
        // A phone that loses power can lose the rename and keep the draft, which was whole before it was renamed.
        listOf(NAME, DRAFT).firstNotNullOfOrNull { name -> runCatching { FoundryJson.decodeFromString<LocalRecording>(File(folder, name).readText()) }.getOrNull() }
    }?.sortedByDescending { it.startedAt }

    private fun write(r: LocalRecording) {
        val target = File(folder(r.id), NAME)
        val draft = File(folder(r.id), DRAFT)
        FileOutputStream(draft).use { out -> out.write(FoundryJson.encodeToString(LocalRecording.serializer(), r).toByteArray()); out.fd.sync() }
        try {
            Files.move(draft.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) { draft.delete(); throw e }
    }

    private companion object {
        const val NAME = "recording.json"
        const val DRAFT = "$NAME.new"
        const val KEPT_MS = 31L * 86_400_000
    }
}
