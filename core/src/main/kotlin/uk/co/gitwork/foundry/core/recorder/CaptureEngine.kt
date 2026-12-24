package uk.co.gitwork.foundry.core.recorder

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/** The phone's microphone, or a stand-in for it. Only ever used from one thread at a time. */
interface Microphone : AutoCloseable {
    fun start()
    fun stop()
    /** Waits for sound and returns how many bytes of it there are, or less than 0 if the microphone has gone. */
    fun read(buffer: ByteArray): Int
    /** Android is feeding this app silence because a call or another app has the microphone. */
    val isSilenced: Boolean
}

/** The one recording being made, if there is one. */
sealed interface CaptureStatus {
    data object Idle : CaptureStatus

    data class Active(
        val id: String,
        val title: String,
        val mode: CaptureMode,
        val isPaused: Boolean = false,
        val elapsedMs: Long = 0,
        /** How loud the last few seconds were, oldest first, each 0 to 1. */
        val levels: List<Float> = emptyList(),
        val isSilenced: Boolean = false,
        val bookmarks: Int = 0,
        /** Counts up with every level, so a drawing of them knows how far they have moved. */
        val beat: Long = 0,
    ) : CaptureStatus

    /** [kept] is false when there was nothing in it to keep. */
    data class Stopped(val id: String, val reason: StopReason, val kept: Boolean) : CaptureStatus
}

enum class StopReason { PERSON, STORAGE_LOW, MICROPHONE_LOST, TOO_LONG }

sealed interface StartResult {
    data class Started(val id: String) : StartResult
    data object AlreadyRecording : StartResult
    data class NoRoom(val freeBytes: Long) : StartResult
    data class NoMicrophone(val why: String) : StartResult
}

/**
 * Writes the microphone to minute-long files. Each is finished, measured and noted before the next is
 * opened, so what the phone says it has is always on the disk, and a recording of any length takes the
 * same little memory.
 */
class CaptureEngine(
    private val store: RecordingStore,
    private val scope: CoroutineScope,
    private val openMicrophone: () -> Microphone,
    private val freeBytes: () -> Long,
    private val format: RecordingFormat = RecordingFormat(),
    private val partMs: Long = 60_000,
    private val maxMs: Long = MAX_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val state = MutableStateFlow<CaptureStatus>(CaptureStatus.Idle)
    val status: StateFlow<CaptureStatus> = state

    private val starting = Mutex()
    @Volatile private var paused = false
    @Volatile private var stopping: StopReason? = null
    private var loop: Job? = null

    suspend fun start(owner: String, mode: CaptureMode, client: LocalRecording.Filing? = null): StartResult = starting.withLock {
        if (state.value is CaptureStatus.Active) return StartResult.AlreadyRecording
        val free = freeBytes()
        if (free < ROOM_TO_START) return StartResult.NoRoom(free)
        val microphone = try {
            openMicrophone().also { try { it.start() } catch (e: Exception) { it.close(); throw e } }
        } catch (e: Exception) { return StartResult.NoMicrophone(e.message ?: "The microphone couldn\u2019t be opened.") }

        val now = clock()
        val recording = LocalRecording(UUID.randomUUID().toString(), owner, LocalRecording.title(mode, now), mode, now, client = client)
        try { store.add(recording) } catch (e: IOException) { microphone.close(); throw e }
        paused = false
        stopping = null
        state.value = CaptureStatus.Active(recording.id, recording.title, mode)
        loop = scope.launch(Dispatchers.IO) { record(recording, microphone) }
        StartResult.Started(recording.id)
    }

    fun pause() { if (state.value is CaptureStatus.Active) paused = true }
    fun resume() { if (state.value is CaptureStatus.Active) paused = false }

    /** Returns once everything is safely written. */
    suspend fun stop(reason: StopReason = StopReason.PERSON) {
        if (state.value !is CaptureStatus.Active) return
        stopping = reason
        loop?.join()
    }

    /** Marks this moment, to find again when playing it back. */
    suspend fun bookmark() {
        val active = state.value as? CaptureStatus.Active ?: return
        val at = active.elapsedMs
        val saved = store.update(active.id) { it.copy(bookmarks = (it.bookmarks + at).distinct().sorted()) } ?: return
        publish { it.copy(bookmarks = saved.bookmarks.size) }
    }

    /** The screen has said how it ended. */
    fun acknowledge() { if (state.value is CaptureStatus.Stopped) state.value = CaptureStatus.Idle }

    private suspend fun record(recording: LocalRecording, microphone: Microphone) {
        val id = recording.id
        val buffer = ByteArray(format.bytesPerSecond / LEVELS_A_SECOND)
        val partBytes = format.bytesPerSecond * partMs / 1000
        val levels = ArrayDeque<Float>()
        var beat = 0L
        var listening = true
        var done = 0L
        var index = 0
        var reason = StopReason.PERSON
        var writer: WavSegmentWriter? = null
        try {
            while (true) {
                stopping?.let { reason = it }
                if (stopping != null) break
                // This loop alone starts and stops the microphone, so neither can land in the middle of a read.
                if (paused == listening) {
                    if (paused) microphone.stop() else microphone.start()
                    listening = !paused
                    publish { it.copy(isPaused = !listening) }
                }
                if (!listening) { Thread.sleep(40); continue }

                val n = microphone.read(buffer)
                if (n < 0) { reason = StopReason.MICROPHONE_LOST; break }
                if (n == 0) continue
                val part = writer ?: WavSegmentWriter(store.file(id, index), format.sampleRateHz, format.channels, format.bitsPerSample).also { writer = it }
                part.write(buffer, n)
                levels.addLast(Levels.height(Levels.decibels(buffer, n)))
                if (levels.size > LEVELS_KEPT) levels.removeFirst()
                beat++
                val elapsed = done + part.durationMs
                publish { it.copy(elapsedMs = elapsed, levels = levels.toList(), beat = beat, isSilenced = microphone.isSilenced) }

                if (part.dataBytes >= partBytes) {
                    done += close(id, index, part)
                    index++
                    writer = null
                    if (freeBytes() < ROOM_TO_CARRY_ON) { reason = StopReason.STORAGE_LOW; break }
                    if (done >= maxMs) { reason = StopReason.TOO_LONG; break }
                }
            }
        } catch (_: IOException) {
            // The disk filled between checks. What was written still counts.
            reason = StopReason.STORAGE_LOW
        } catch (_: RuntimeException) {
            reason = StopReason.MICROPHONE_LOST
        } finally {
            try { microphone.close() } catch (_: RuntimeException) { }
            withContext(Dispatchers.IO) {
                try {
                    writer?.let { done += close(id, index, it) }
                    if (done > 0) store.update(id) { it.copy(durationMs = done, capture = CaptureState.SAVED) } else store.remove(id)
                } catch (_: IOException) {
                    // Sound that couldn't be finished is not no sound. Put right from its files, now or at the next launch.
                    writer?.release()
                    store.recover()
                }
            }
            state.value = CaptureStatus.Stopped(id, reason, kept = store.get(id) != null)
        }
    }

    private suspend fun close(id: String, index: Int, writer: WavSegmentWriter): Long {
        writer.close()
        val ms = writer.durationMs
        if (writer.dataBytes == 0L) { writer.file.delete(); return 0 }
        val part = LocalRecording.Part(index, writer.file.length(), ms, Wav.sha256(writer.file))
        store.update(id) { r -> r.copy(parts = r.parts.filterNot { it.index == index } + part, durationMs = r.durationMs + ms) }
        return ms
    }

    private inline fun publish(change: (CaptureStatus.Active) -> CaptureStatus.Active) {
        while (true) {
            val old = state.value as? CaptureStatus.Active ?: return
            if (state.compareAndSet(old, change(old))) return
        }
    }

    companion object {
        const val LEVELS_A_SECOND = 20
        const val LEVELS_KEPT = 120
        const val ROOM_TO_START = 200L * 1024 * 1024
        const val ROOM_TO_CARRY_ON = 50L * 1024 * 1024
        /** Foundry takes a gigabyte, which is a little over nine hours. */
        const val MAX_MS = 9L * 3_600_000
    }
}
