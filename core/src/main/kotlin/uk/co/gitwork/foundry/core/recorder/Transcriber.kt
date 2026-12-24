package uk.co.gitwork.foundry.core.recorder

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** What a transcript needs from the speech models, so the bookkeeping is tested without them. */
interface SpeechModels {
    /** Telling speech from silence, for one run. Always closed. */
    suspend fun <T> detecting(block: suspend ((FloatArray) -> Boolean) -> T): T
    suspend fun transcribe(chunk: Chunker.Chunk): List<SpokenLine>
    suspend fun speakers(audio: RecordingAudio): List<SpeakerTurn>
}

/**
 * Makes a recording's transcript, saving as it goes: if Android stops it, or another recording
 * starts, the next run carries on from the last piece saved. Words first, then who said them.
 */
class Transcriber(private val store: RecordingStore, private val models: SpeechModels) {
    /** Asks for a transcript of everything that has none. [again] tries a failed one from where it stopped. */
    suspend fun queue(id: String, again: Boolean = false) {
        store.update(id) { r ->
            val t = r.transcript
            if (t.state == TranscriptState.NONE || (again && t.state == TranscriptState.FAILED)) r.copy(transcript = t.copy(state = TranscriptState.QUEUED, attempts = 0, problem = null)) else r
        }
    }

    /**
     * Works on one until it's done, has failed, or [keepGoing] says to stop for now, when it's left
     * queued. True once there's a transcript.
     */
    suspend fun run(id: String, keepGoing: () -> Boolean): Boolean {
        val r = change(id) { it.copy(state = TranscriptState.RUNNING, attempts = it.attempts + 1, problem = null) } ?: return false
        if (r.transcript.attempts > MAX_ATTEMPTS) return fail(id, "It stopped $MAX_ATTEMPTS times. Try again while the phone is charging.")
        try {
            if (r.sound.isEmpty()) throw SpeechException("This recording has no sound in it.")
            val audio = RecordingAudio(store.files(r), r.sound.map { it.durationMs })
            val start = r.transcript.progressMs

            val heard = start >= audio.totalMs || models.detecting { isSpeech ->
                val chunker = Chunker(isSpeech, start)
                suspend fun save(chunk: Chunker.Chunk) {
                    val said = models.transcribe(chunk)
                    // Getting somewhere starts the count again: only a run that gets nowhere is held against it.
                    change(id) { it.copy(progressMs = chunk.endMs, attempts = 1, lines = it.lines + said) }
                }
                for ((_, block) in audio.blocks(start)) {
                    for (chunk in chunker.feed(block)) {
                        currentCoroutineContext().ensureActive()
                        if (!keepGoing()) return@detecting false
                        save(chunk)
                    }
                }
                chunker.finish()?.let { save(it) }
                true
            }
            if (!heard || !keepGoing()) {
                change(id) { it.copy(state = TranscriptState.QUEUED, attempts = 0) }
                return false
            }
            val lines = change(id) { it.copy(progressMs = audio.totalMs) }?.transcript ?: return false

            // Who said what is a bonus: if it can't be worked out, the words still stand.
            val turns = if (lines.lines.isEmpty() || lines.attempts >= MAX_ATTEMPTS) null else orNull { models.speakers(audio) }
            change(id) { it.copy(state = TranscriptState.READY, lines = if (turns.isNullOrEmpty()) it.lines else Lines.withSpeakers(it.lines, turns)) }
            return true
        } catch (e: SpeechException) {
            return fail(id, e.message)
        }
    }

    private suspend fun fail(id: String, why: String?): Boolean {
        change(id) { it.copy(state = TranscriptState.FAILED, problem = why) }
        return false
    }

    private suspend fun change(id: String, change: (LocalRecording.Transcript) -> LocalRecording.Transcript): LocalRecording? =
        store.update(id) { it.copy(transcript = change(it.transcript)) }

    companion object {
        const val MAX_ATTEMPTS = 4

        /** The next to work on: the oldest asked for. One left running was cut off, so it counts. */
        fun next(recordings: List<LocalRecording>): LocalRecording? = recordings
            .filter { !it.isUnfinished && !it.deleting && !it.finished && it.transcript.state in setOf(TranscriptState.QUEUED, TranscriptState.RUNNING) }
            .minByOrNull { it.startedAt }
    }
}
