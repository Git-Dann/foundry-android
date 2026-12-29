package uk.co.gitwork.foundry.core.recorder

import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.model.NewTranscript
import uk.co.gitwork.foundry.core.model.NewUpload
import uk.co.gitwork.foundry.core.model.NotesApi
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What a recording is of. Foundry writes a different summary for each. */
@Serializable
enum class CaptureMode(val label: String, val needsConsent: Boolean = false) {
    VOICE_NOTE("Voice note"),
    MEETING("Meeting", needsConsent = true),
    INTERVIEW("Interview", needsConsent = true),
    BRAIN_DUMP("Brain dump"),
    PRODUCT_IDEA("Product idea"),
    JOURNAL("Journal"),
    DEV_INSTRUCTION("Development instruction"),
    RESEARCH_QUESTION("Research question"),
}

@Serializable
data class RecordingFormat(val container: String = "wav", val codec: String = "pcm_s16le", val sampleRateHz: Int = SAMPLE_RATE, val channels: Int = 1, val bitsPerSample: Int = 16) {
    val bytesPerSecond: Int get() = sampleRateHz * channels * bitsPerSample / 8
}

/** Whether the sound is still being written. [RECOVERED] was cut off, and put right afterwards.
 * [UNREADABLE] was cut off, and the phone couldn't read it back: it's kept, and tried again. */
@Serializable enum class CaptureState { RECORDING, SAVED, RECOVERED, UNREADABLE }

@Serializable enum class TranscriptState { NONE, QUEUED, RUNNING, READY, FAILED }

/**
 * A recording still on this phone. It stays, sound and all, until Foundry has the audio and the
 * transcript both. One left [finished] is what version 3 kept of a recording because Foundry couldn't
 * be told it: bookmarks, or that nothing was heard. It's sent, and then goes too.
 */
@Serializable
data class LocalRecording(
    val id: String,
    /** Who made it. It is never sent as, or shown to, anyone else who signs in on this phone. */
    val owner: String,
    val title: String,
    val mode: CaptureMode,
    val startedAt: Long,
    val durationMs: Long = 0,
    val capture: CaptureState = CaptureState.RECORDING,
    val parts: List<Part> = emptyList(),
    /** Milliseconds from the start. */
    val bookmarks: List<Long> = emptyList(),
    val transcript: Transcript = Transcript(),
    val upload: Upload = Upload(),
    val finished: Boolean = false,
    val nothingHeard: Boolean = false,
    /** Deleted here, and still to be deleted in Foundry. */
    val deleting: Boolean = false,
    /** The client picked while recording, filed once Foundry has the note. */
    val client: Filing? = null,
    /** Renamed after the upload was started, so Foundry has yet to hear the new title. */
    val renamed: Boolean = false,
    /** Filed, and then taken back out: Foundry has to be told, or the team can still read it. */
    val takeBack: Boolean = false,
    /** The client Foundry has it under. */
    val filed: Filing? = null,
) {
    /** One file. [sha256] is null while it's being written. */
    @Serializable data class Part(val index: Int, val bytes: Long = 0, val durationMs: Long = 0, val sha256: String? = null)

    @Serializable data class Filing(val id: String, val name: String)

    @Serializable
    data class Transcript(
        val state: TranscriptState = TranscriptState.NONE,
        val progressMs: Long = 0,
        val attempts: Int = 0,
        val problem: String? = null,
        val lines: List<SpokenLine> = emptyList(),
    )

    @Serializable
    data class Upload(
        val uploadId: String? = null,
        val sent: Set<Int> = emptySet(),
        /** The note's id once the audio is all there. */
        val noteId: String? = null,
        /** Foundry has the words: ours, or its own. */
        val transcriptSent: Boolean = false,
        val bookmarksSent: Boolean = false,
        val attempts: Int = 0,
        /** Not before this. */
        val nextAt: Long = 0,
        val problem: String? = null,
        /** It was refused, so trying again by itself would only be refused again. */
        val stuck: Boolean = false,
        /** Foundry may have the title already, even if its answer never came. It reads one only once. */
        val offered: Boolean = false,
    )

    fun renamedTo(title: String): LocalRecording {
        val clean = title.trim().take(NotesApi.TITLE_MAX)
        return if (clean.isEmpty() || clean == this.title) this else copy(title = clean, renamed = upload.offered || upload.uploadId != null)
    }

    /** Under a client, or back to being theirs alone. */
    fun filedUnder(client: Filing?): LocalRecording = copy(client = client, takeBack = client == null && upload.noteId != null)

    /** The one to show: what was picked last, whether or not Foundry has heard. */
    val shownClient: Filing? get() = client ?: filed.takeUnless { takeBack }

    /** Something was picked for the note that Foundry has yet to hear. */
    val owesChange: Boolean get() = upload.noteId != null && (client != null || renamed || takeBack)

    val isRecording: Boolean get() = capture == CaptureState.RECORDING
    /** Not to be played, written out or sent yet. */
    val isUnfinished: Boolean get() = isRecording || capture == CaptureState.UNREADABLE
    val sound: List<Part> get() = parts.filter { it.sha256 != null && it.durationMs > 0 }
    /** The whole recording is spoken for: nothing left to transcribe or send. */
    val hasNoWords: Boolean get() = transcript.state == TranscriptState.READY && transcript.lines.isEmpty()

    fun newUpload() = NewUpload(
        idempotencyKey = id, clientRecordingId = id, title = title.take(NotesApi.TITLE_MAX), mode = mode.name, capturedAt = startedAt, durationMs = durationMs,
        segments = sound.map { NewUpload.Part(it.index, it.bytes, it.sha256!!, it.durationMs) },
    )

    fun newTranscript(): NewTranscript {
        val turns = ArrayList<NewTranscript.Turn>()
        for (line in transcript.lines) {
            val voice = "SPEAKER_%02d".format(Locale.ROOT, (line.speaker ?: 1) - 1)
            val last = turns.lastOrNull()
            if (last?.speaker == voice) turns[turns.lastIndex] = last.copy(end = line.endMs / 1000.0)
            else turns += NewTranscript.Turn(line.startMs / 1000.0, line.endMs / 1000.0, voice)
        }
        return NewTranscript(transcript.lines.map { NewTranscript.Said(it.startMs / 1000.0, it.endMs / 1000.0, it.text) }, turns, names = null)
    }

    companion object {
        private val stamp = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.UK)

        /** "Meeting, 24 Dec, 10:30", until someone calls it something better. */
        fun title(mode: CaptureMode, at: Long, zone: ZoneId = ZoneId.systemDefault()): String =
            "${mode.label}, ${stamp.format(Instant.ofEpochMilli(at).atZone(zone))}"
    }
}

/** Where a recording has got to, in the words its row uses. */
sealed interface Stage {
    data object Recording : Stage
    data object Unreadable : Stage
    /** Nothing can happen until the speech download is here. */
    data object NeedsSpeech : Stage
    data class Transcribing(val percent: Int?) : Stage
    data class TranscriptFailed(val why: String) : Stage
    data class Uploading(val percent: Int) : Stage
    data class WaitingToUpload(val why: String?) : Stage
    data class UploadFailed(val why: String) : Stage
    data object WritingSummary : Stage
    data object NothingHeard : Stage

    companion object {
        fun of(r: LocalRecording, hasSpeech: Boolean, sending: Boolean): Stage {
            val upload = r.upload
            return when {
                r.isRecording -> Recording
                r.capture == CaptureState.UNREADABLE -> Unreadable
                r.hasNoWords && upload.noteId != null -> NothingHeard
                upload.transcriptSent -> WritingSummary
                upload.stuck -> UploadFailed(upload.problem ?: "Foundry couldn\u2019t take this recording.")
                sending && upload.noteId == null -> Uploading(if (r.sound.isEmpty()) 0 else upload.sent.size * 100 / r.sound.size)
                r.transcript.state == TranscriptState.RUNNING -> Transcribing((r.transcript.progressMs * 100 / r.durationMs.coerceAtLeast(1)).toInt().coerceIn(0, 100))
                r.transcript.state == TranscriptState.FAILED -> TranscriptFailed(r.transcript.problem ?: "The transcript couldn\u2019t be made.")
                r.transcript.state != TranscriptState.READY && !hasSpeech -> NeedsSpeech
                r.transcript.state != TranscriptState.READY -> Transcribing(null)
                sending && upload.noteId != null -> WritingSummary
                else -> WaitingToUpload(upload.problem)
            }
        }
    }
}
