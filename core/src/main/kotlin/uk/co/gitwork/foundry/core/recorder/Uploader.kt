package uk.co.gitwork.foundry.core.recorder

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.NotesApi
import java.io.IOException

/**
 * Sends a recording to Foundry a step at a time, each one saved before the next: start the upload,
 * send each part, finish it, then the transcript. Whatever stops it, the next go carries on from
 * the step it was at, and the sound stays on the phone until Foundry has all of it.
 */
class Uploader(
    private val store: RecordingStore,
    private val api: ApiClient,
    /** Foundry wouldn't take a name or a client, in words for the person. Said once. */
    private val onRefused: suspend (String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Everything there is to do now for [owner], oldest first. Returns when to look again, or null if nothing is waiting. */
    suspend fun run(owner: String, onSending: (String?) -> Unit = {}, onWritten: (title: String, noteId: String) -> Unit = { _, _ -> }): Long? {
        try {
            for (r in store.load().reversed()) {
                if (!wants(r, owner) || r.upload.nextAt > clock()) continue
                onSending(r.id)
                send(r.id, onWritten)
            }
        } finally { onSending(null) }
        return store.load().filter { wants(it, owner) }.minOfOrNull { it.upload.nextAt }
    }

    private suspend fun send(id: String, onWritten: (String, String) -> Unit) {
        try {
            val r = store.get(id) ?: return
            if (r.deleting) return remove(r)
            if (r.finished) return handOver(r)
            if (r.upload.noteId == null) sendSound(id)
            val here = store.get(id) ?: return
            // Not worth holding the words up for: tried again after them.
            val late = try { file(id); null } catch (e: ApiError) { if (e.isConnection || e == ApiError.SignedOut) throw e else e }
            mark(here)
            if (!here.upload.transcriptSent && here.transcript.state == TranscriptState.READY && sendWords(here)) here.upload.noteId?.let { onWritten(here.title, it) }
            late?.let { throw it }
            while (store.get(id)?.upload?.transcriptSent == true && !store.finish(id)) {
                if (store.get(id)?.deleting == true) return
                // Renamed or filed while all that was going on.
                file(id)
            }
        } catch (e: ApiError) {
            when (e) {
                // The app is on its way to sign-in; this waits for them to come back.
                ApiError.SignedOut -> throw e
                // Foundry hasn't got this route yet, or is away. Neither is the recording's fault.
                ApiError.NotFound -> later(id, "Foundry isn\u2019t taking recordings from the app yet.", counts = false)
                ApiError.Offline, ApiError.Unreachable -> later(id, null, counts = false)
                // A deletion is never given up on: they were told it had gone.
                is ApiError.Rejected -> if (store.get(id)?.deleting == true) later(id, e.message) else stuck(id, e.message)
                else -> later(id, e.message)
            }
        } catch (_: IOException) {
            stuck(id, "Part of the sound couldn\u2019t be read from this phone.")
        }
    }

    private suspend fun sendSound(id: String) {
        // Twice round at most: once for parts Foundry says it never got, or an upload it has forgotten.
        repeat(2) { round ->
            val session = start(id, afresh = round > 0) ?: return
            val r = store.get(id) ?: return
            try {
                for (part in r.sound) {
                    if (part.index in (store.get(id) ?: return).upload.sent) continue
                    val wav = withContext(Dispatchers.IO) { store.file(id, part.index).readBytes() }
                    api.send(NotesApi.putPart(session, part.index, wav, part.sha256!!))
                    change(id) { it.copy(sent = it.sent + part.index, attempts = 0) }
                }
                val done = api.send(NotesApi.completeUpload(session))
                change(id) { it.copy(noteId = done.recordingId, attempts = 0, problem = null) }
                return
            } catch (e: ApiError) {
                val retry = round == 0 && (e == ApiError.NotFound || (e as? ApiError.Rejected)?.status == 409)
                if (!retry) throw e
            }
        }
    }

    /** The upload to send to. Asking again with the same key gives the same one, and what it holds. */
    private suspend fun start(id: String, afresh: Boolean): String? {
        store.get(id)?.upload?.uploadId?.let { if (!afresh) return it }
        // Noted before it's asked: if the answer is lost, a new title still knows to be sent.
        val r = change(id) { it.copy(offered = true) } ?: return null
        val session = api.send(NotesApi.createUpload(r.newUpload()))
        change(id) { it.copy(uploadId = session.uploadId, sent = session.receivedSegments.toSet()) } ?: return null
        return session.uploadId
    }

    /** True if this is what gave Foundry the words, so there's a new note to tell someone about. */
    private suspend fun sendWords(r: LocalRecording): Boolean {
        val upload = r.upload.uploadId ?: return false
        try {
            // Sent even with nothing in it, which is how Foundry knows nothing was heard.
            api.send(NotesApi.sendTranscript(upload, r.newTranscript()))
            done(r.id)
            return r.transcript.lines.isNotEmpty()
        } catch (e: ApiError) {
            when {
                // It already has one (ours, if the answer to the last go was lost).
                e is ApiError.Rejected && (e.status == 409 || e.status == 422) -> done(r.id)
                // Deleted on the web, or only this address is missing for now. Sound and words go only for the first.
                e == ApiError.NotFound && isGone(r.upload.noteId) -> done(r.id)
                else -> throw e
            }
        }
        return false
    }

    private suspend fun isGone(note: String?): Boolean = try {
        api.send(NotesApi.note(note ?: return false))
        false
    } catch (e: ApiError) { if (e == ApiError.NotFound) true else throw e }

    private suspend fun done(id: String) = change(id) { it.copy(transcriptSent = true, attempts = 0, problem = null) }.let { }

    /** What was picked for a note Foundry has already, told now: it's tiny, so it doesn't wait for Wi-Fi. If it can't be, it's still owed. */
    suspend fun tell(id: String) { try { file(id) } catch (_: ApiError) { } }

    /** The title, and the client, picked since the upload began. One at a time, so one refused doesn't lose the other. */
    private suspend fun file(id: String) {
        val r = store.get(id) ?: return
        val note = r.upload.noteId ?: return
        if (r.renamed) {
            offer("The new name couldn\u2019t be saved.", NotesApi.change(note, title = r.title))
            store.update(id) { it.copy(renamed = it.renamed && it.title != r.title) }
        }
        if (r.client != null || r.takeBack) {
            val taken = offer(
                if (r.client == null) "It couldn\u2019t be taken back from its client." else "It couldn\u2019t be filed under ${r.client.name}, so only you can see it.",
                NotesApi.change(note, client = FieldChange(r.client?.id)),
            )
            // Another picked meanwhile is still to be sent.
            store.update(id) {
                val now = if (taken) it.copy(filed = r.client) else it
                if (it.client == r.client && it.takeBack == r.takeBack) now.copy(client = null, takeBack = !taken && r.client != null) else now
            }
            // It may still be under the one before, and they've been told it's theirs alone.
            if (!taken && r.client != null) file(id)
        }
    }

    /** Whether it was taken. A no is said, and not asked for again. Anything else is thrown, to be tried again later. */
    private suspend fun offer(what: String, change: Endpoint<*>): Boolean {
        try { api.send(change); return true } catch (e: ApiError) {
            when (e) {
                is ApiError.Rejected, is ApiError.Forbidden -> onRefused("$what ${e.message}")
                // The note has gone, and what was picked for it with it.
                ApiError.NotFound -> {}
                else -> throw e
            }
        }
        return false
    }

    /** The moments marked while recording. Never worth holding the words up for: they're kept, and offered again. */
    private suspend fun mark(r: LocalRecording): Boolean {
        val note = r.upload.noteId ?: return false
        if (r.bookmarks.isEmpty() || r.upload.bookmarksSent) return true
        try { api.send(NotesApi.setBookmarks(note, r.bookmarks)) } catch (e: ApiError) {
            if (e.isConnection || e == ApiError.SignedOut) throw e
            return false
        }
        change(r.id) { it.copy(bookmarksSent = true) }
        return true
    }

    /** What's left of one whose sound and words went earlier, once Foundry can be told the rest. */
    private suspend fun handOver(r: LocalRecording) {
        if (!mark(r) && !isGone(r.upload.noteId)) return later(r.id, null)
        if (r.nothingHeard) sendWords(r)
        store.remove(r.id)
    }

    private suspend fun remove(r: LocalRecording) {
        try { r.upload.uploadId?.let { api.send(NotesApi.deleteUpload(it)) } } catch (e: ApiError) { if (e != ApiError.NotFound) throw e }
        store.remove(r.id)
    }

    private suspend fun later(id: String, why: String?, counts: Boolean = true) = change(id) {
        val attempts = if (counts) it.attempts + 1 else it.attempts
        it.copy(attempts = attempts, nextAt = clock() + if (counts) wait(attempts) else if (why == null) SHORT_MS else LONG_MS, problem = why)
    }.let { }

    private suspend fun stuck(id: String, why: String) = change(id) { it.copy(problem = why, stuck = true) }.let { }

    private suspend fun change(id: String, change: (LocalRecording.Upload) -> LocalRecording.Upload) = store.update(id) { it.copy(upload = change(it.upload)) }

    companion object {
        private const val SHORT_MS = 30_000L
        private const val LONG_MS = 15 * 60_000L

        /** 30 seconds, a minute, two, and so on up to a quarter of an hour. */
        internal fun wait(attempts: Int): Long = minOf(LONG_MS, SHORT_MS shl (attempts - 1).coerceIn(0, 10))

        /** Whether there's a step to take for this one: the sound, the words, or a deletion. */
        fun wants(r: LocalRecording, owner: String): Boolean = r.owner == owner && !r.isUnfinished && (r.deleting || !r.upload.stuck) && when {
            r.deleting || r.finished -> true
            r.sound.isEmpty() -> false
            r.upload.noteId == null || r.owesChange -> true
            else -> r.transcript.state == TranscriptState.READY
        }
    }
}
