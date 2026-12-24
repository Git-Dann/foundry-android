package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.ForgivingEnumSerializer
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.NullAsEmptyListSerializer
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.putChange
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.urlPathEncoded
import uk.co.gitwork.foundry.core.recorder.RecordingFormat
import uk.co.gitwork.foundry.core.text.Dates as Moments
import java.time.LocalDate
import java.time.ZoneId

/** A recording in Foundry and what was made of it: the web's Recordings page, as "Notes" here. */
@Serializable(with = NoteStatusSerializer::class)
enum class NoteStatus { AWAITING_TRANSCRIPT, TRANSCRIBED, SUMMARISED, NO_TRANSCRIPT, ERROR, UNKNOWN }

internal object NoteStatusSerializer : ForgivingEnumSerializer<NoteStatus>("NoteStatus", NoteStatus.entries, NoteStatus.UNKNOWN)

/** The state in the web's own words, and the sentence that explains it. Null once there's a summary to read. */
data class NoteState(val label: String, val detail: String, val failed: Boolean = false)

@Serializable
data class NoteRow(
    val id: String,
    val title: String,
    val startedAt: Timestamp? = null,
    val durationMs: Long? = null,
    val status: NoteStatus = NoteStatus.UNKNOWN,
    val summary: String? = null,
    val client: TaskClientRef? = null,
)

@Serializable
data class NoteList(@Required val recordings: List<NoteRow> = emptyList(), val clients: List<TaskClientRef> = emptyList())

@Serializable
data class NoteAction(
    val id: String,
    val title: String = "",
    val text: String = "",
    val owner: String? = null,
    val dueDate: Timestamp? = null,
    val done: Boolean = false,
) {
    /** The short name if there is one; the whole sentence is then the detail. */
    val name: String get() = title.ifBlank { text }.trim()
    val detail: String? get() = text.trim().takeIf { it.isNotEmpty() && it != name }
}

/** One person's stretch of talking. Times are in seconds from the start. */
@Serializable
data class SpokenEntry(val speaker: String = "", val voice: String? = null, val text: String = "", val startTime: Double = 0.0, val endTime: Double? = null) {
    val startMs: Long get() = (startTime * 1000).toLong()
}

@Serializable
data class Note(
    val id: String,
    val title: String,
    val startedAt: Timestamp? = null,
    val durationMs: Long? = null,
    val status: NoteStatus = NoteStatus.UNKNOWN,
    val summary: String? = null,
    val client: TaskClientRef? = null,
    val summaryError: String? = null,
    @Serializable(Texts::class) val decisions: List<String> = emptyList(),
    val analysis: Analysis? = null,
    @Serializable(Entries::class) val transcriptData: List<SpokenEntry> = emptyList(),
    val osUpload: Upload? = null,
    @Serializable(Marks::class) val bookmarks: List<Bookmark> = emptyList(),
    @Serializable(Actions::class) val actionItems: List<NoteAction> = emptyList(),
) {
    @Serializable data class Person(val name: String = "", val role: String? = null)
    @Serializable data class KeyDate(val date: String? = null, val text: String = "", val what: String = "")
    @Serializable data class Line(val text: String = "")
    /** A moment marked while recording: milliseconds from the start, and what was being said. */
    @Serializable data class Bookmark(val at: Long, val words: String? = null)
    @Serializable data class Upload(val id: String, val audioDeleteAfter: Timestamp? = null, val audioDeletedAt: Timestamp? = null)

    @Serializable
    data class Analysis(
        @Serializable(People::class) val people: List<Person> = emptyList(),
        @Serializable(Dates::class) val dates: List<KeyDate> = emptyList(),
        @Serializable(TextLines::class) val followUps: List<Line> = emptyList(),
        @Serializable(TextLines::class) val openQuestions: List<Line> = emptyList(),
    )

    internal object Texts : NullAsEmptyListSerializer<String>(String.serializer())
    internal object Entries : NullAsEmptyListSerializer<SpokenEntry>(SpokenEntry.serializer())
    internal object Marks : NullAsEmptyListSerializer<Bookmark>(Bookmark.serializer())
    internal object Actions : NullAsEmptyListSerializer<NoteAction>(NoteAction.serializer())
    internal object People : NullAsEmptyListSerializer<Person>(Person.serializer())
    internal object Dates : NullAsEmptyListSerializer<KeyDate>(KeyDate.serializer())
    internal object TextLines : NullAsEmptyListSerializer<Line>(Line.serializer())

    val row: NoteRow get() = NoteRow(id, title, startedAt, durationMs, status, summary, client)
    /** Kept for 30 days, then deleted. */
    val hasAudio: Boolean get() = osUpload != null && osUpload.audioDeletedAt == null
    val speakers: List<Speaker>
        get() = transcriptData.filter { it.voice != null }.distinctBy { it.voice }.map { Speaker(it.voice!!, it.speaker) }

    data class Speaker(val voice: String, val name: String)

    /** The note as plain text, for the share sheet. */
    fun shareText(zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        appendLine(title)
        val at = startedAt?.let { Moments.dayAndTime(it, zone = zone) }
        listOfNotNull(client?.name, at).takeIf { it.isNotEmpty() }?.let { appendLine(it.joinToString(", ")) }
        fun part(name: String, lines: List<String>) {
            if (lines.isEmpty()) return
            appendLine(); appendLine(name); lines.forEach { appendLine("- $it") }
        }
        summary?.trim()?.takeIf { it.isNotEmpty() }?.let { appendLine(); appendLine(it) }
        part("Decisions", decisions)
        part("Action items", actionItems.map { a -> a.name + a.owner?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty() + if (a.done) ", done" else "" })
        part("Dates", analysis?.dates.orEmpty().map { it.line })
        part("Open questions", analysis?.openQuestions.orEmpty().map { it.text })
        part("Follow-ups", analysis?.followUps.orEmpty().map { it.text })
    }.trim()

    /** The whole transcript as text, a paragraph to each turn. */
    fun transcriptText(): String = transcriptData.joinToString("\n\n") { "${it.speaker}: ${it.text}" }
}

/** "Friday 2 January: contract signed", from whichever parts were found. */
val Note.KeyDate.line: String get() = listOf(text.ifBlank { date.orEmpty() }, what).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(": ")

val NoteStatus.state: NoteState?
    get() = when (this) {
        NoteStatus.SUMMARISED, NoteStatus.UNKNOWN -> null
        NoteStatus.TRANSCRIBED -> NoteState("Writing the summary", "The transcript is here. The summary is being written.")
        NoteStatus.AWAITING_TRANSCRIPT -> NoteState("No transcript yet", "The audio is in Foundry. Its transcript hasn\u2019t been made yet.")
        NoteStatus.ERROR -> NoteState("Summary failed", "The summary couldn\u2019t be written.", failed = true)
        NoteStatus.NO_TRANSCRIPT -> NoteState("Nothing heard", "No words were found in this recording.")
    }

enum class NoteFilter(val label: String) { ALL("All"), FILED("Filed"), NOT_FILED("Not filed") }

object Notes {
    /** The web's own search: every word somewhere in the title, the summary or the client's name. */
    fun find(notes: List<NoteRow>, query: String, filter: NoteFilter = NoteFilter.ALL): List<NoteRow> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return notes.filter { note ->
            val kept = when (filter) {
                NoteFilter.ALL -> true
                NoteFilter.FILED -> note.client != null
                NoteFilter.NOT_FILED -> note.client == null
            }
            kept && matches(words, note.title, note.summary, note.client?.name)
        }
    }

    fun matches(words: List<String>, vararg texts: String?): Boolean {
        val all = texts.filterNotNull().joinToString(" ").lowercase()
        return words.all { it in all }
    }

    /** 0:42, 12:05, 1:03:20. */
    fun clock(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** "42 sec", "12 min", "1 hr 3 min". */
    fun length(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 500) / 1000
        val m = (s + 30) / 60
        return when {
            s < 60 -> "$s sec"
            m < 60 -> "$m min"
            m % 60 == 0L -> "${m / 60} hr"
            else -> "${m / 60} hr ${m % 60} min"
        }
    }

    fun day(at: java.time.Instant, zone: ZoneId = ZoneId.systemDefault()): LocalDate = at.atZone(zone).toLocalDate()

    /** The line being said at [ms]: the last to have started. -1 before the first. */
    fun lineAt(entries: List<SpokenEntry>, ms: Long): Int = entries.indexOfLast { it.startMs <= ms }
}

@Serializable data class NoteAnswer(val answer: String)
@Serializable data class NoteMessage(val role: String, val text: String)

/** The audio's parts, and which of them Foundry already has. */
@Serializable data class UploadSession(val uploadId: String, val receivedSegments: List<Int> = emptyList())
@Serializable data class UploadDone(val uploadId: String, val recordingId: String)

@Serializable
data class NewUpload(
    val idempotencyKey: String,
    val clientRecordingId: String,
    val title: String?,
    val mode: String?,
    val capturedAt: Long,
    val durationMs: Long,
    val segments: List<Part>,
    val format: RecordingFormat = RecordingFormat(),
) {
    @Serializable data class Part(val index: Int, val bytes: Long, val sha256: String, val durationMs: Long)
}

@Serializable
data class NewTranscript(val segments: List<Said>, val turns: List<Turn>, val names: Map<String, String>?, val language: String = "en") {
    /** Seconds from the start. */
    @Serializable data class Said(val start: Double, val end: Double, val text: String)
    @Serializable data class Turn(val start: Double, val end: Double, val speaker: String)
}

object NotesApi {
    @Serializable private data class One(val recording: Note)
    const val TITLE_MAX = 200
    const val NAME_MAX = 60

    fun list(): Endpoint<NoteList> = get("api/recordings")
    fun note(id: String): Endpoint<Note> = Endpoint(HttpMethod.GET, path(id), unwrapped)
    fun audioPath(id: String): String = "${path(id)}/audio"
    fun delete(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, path(id))
    /** Only once writing it has failed. */
    fun writeSummary(id: String): Endpoint<Note> = Endpoint(HttpMethod.POST, "${path(id)}/summary", unwrapped, timeoutSeconds = 300)
    fun setDone(actionId: String, done: Boolean): Endpoint<Empty> =
        send(HttpMethod.PATCH, "api/recordings/actions/${actionId.urlPathEncoded}", buildJsonObject { put("done", done) })

    /** [client] holding null takes the note back out of its client. [names] are by voice, and an empty one puts "Speaker 2" back. */
    fun change(id: String, title: String? = null, client: FieldChange<String>? = null, names: Map<String, String>? = null): Endpoint<Empty> {
        val body: JsonObject = buildJsonObject {
            title?.let { put("title", it.trim().take(TITLE_MAX)) }
            putChange("clientId", client) { JsonPrimitive(it) }
            if (names != null) putJsonObject("speakers") { names.forEach { (voice, name) -> put(voice, cleanName(name)) } }
        }
        return send(HttpMethod.PATCH, path(id), body)
    }

    /** All of them, in milliseconds from the start. */
    fun setBookmarks(id: String, bookmarks: List<Long>): Endpoint<Empty> = send(HttpMethod.PATCH, path(id), mapOf("bookmarks" to bookmarks))

    fun ask(id: String, messages: List<NoteMessage>): Endpoint<NoteAnswer> =
        send(HttpMethod.POST, "${path(id)}/ask", mapOf("messages" to messages), timeoutSeconds = 180)

    fun createUpload(new: NewUpload): Endpoint<UploadSession> = send(HttpMethod.POST, "api/recordings/uploads", new)
    fun putPart(uploadId: String, index: Int, wav: ByteArray, sha256: String): Endpoint<Empty> = Endpoint(
        HttpMethod.PUT, "${uploadPath(uploadId)}/segments/$index", Empty.serializer(), body = wav, contentType = "audio/wav",
        timeoutSeconds = 120, headers = listOf("X-Content-SHA256" to sha256),
    )
    fun completeUpload(uploadId: String): Endpoint<UploadDone> = request(HttpMethod.POST, "${uploadPath(uploadId)}/complete", timeoutSeconds = 60)
    /** Answers once the summary is written, which can take minutes. */
    fun sendTranscript(uploadId: String, transcript: NewTranscript): Endpoint<Empty> =
        send(HttpMethod.POST, "${uploadPath(uploadId)}/transcript", transcript, timeoutSeconds = 300)
    fun deleteUpload(uploadId: String): Endpoint<Empty> = request(HttpMethod.DELETE, uploadPath(uploadId))

    /** One line and no colon, which ends a name in the transcript's text. */
    fun cleanName(name: String): String = name.replace(Regex("[\\r\\n:]+"), " ").trim().take(NAME_MAX).trim()

    private fun path(id: String) = "api/recordings/${id.urlPathEncoded}"
    private fun uploadPath(id: String) = "api/recordings/uploads/${id.urlPathEncoded}"
    private val unwrapped: KSerializer<Note> = object : KSerializer<Note> {
        override val descriptor = One.serializer().descriptor
        override fun deserialize(decoder: kotlinx.serialization.encoding.Decoder) = One.serializer().deserialize(decoder).recording
        override fun serialize(encoder: kotlinx.serialization.encoding.Encoder, value: Note) = One.serializer().serialize(encoder, One(value))
    }
}
