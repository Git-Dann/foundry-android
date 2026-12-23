package uk.co.gitwork.foundry.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.JsonObjectReader
import uk.co.gitwork.foundry.core.api.ServerSentEvent
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.TimestampSerializer
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.optional
import uk.co.gitwork.foundry.core.api.putChange
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.required
import uk.co.gitwork.foundry.core.api.send
import java.time.Instant
import java.time.ZoneId

// Dispatch: Foundry's assistant, the same one as the web panel and Slack. One brain; this is
// another way in. Contract: src/app/api/dispatch/** on the web (all take the mobile token).

object Dispatch {
    /** The whole company rather than one client (Admins and Super Admins). */
    const val COMPANY_SLUG = "_company"
}

@Serializable(with = DispatchToneSerializer::class)
enum class DispatchTone { DANGER, WARNING, BRAND, NEUTRAL }

/** A tone this version doesn't know is neutral. */
internal object DispatchToneSerializer : KSerializer<DispatchTone> {
    override val descriptor = PrimitiveSerialDescriptor("DispatchTone", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: DispatchTone) = encoder.encodeString(value.name.lowercase())
    override fun deserialize(decoder: Decoder): DispatchTone {
        val text = decoder.decodeString()
        return DispatchTone.entries.firstOrNull { it.name.lowercase() == text } ?: DispatchTone.NEUTRAL
    }
}

/** What Dispatch opens on, worked out on the server with no AI call. */
@Serializable
data class DispatchBrief(
    val client: Client,
    val stats: List<Stat>,
    val needsYou: List<NeedsYouRow>,
    val nothingMine: String? = null,
    /** Open tasks per person; Admins only. */
    val team: List<TeamCount>? = null,
    val unassigned: Int,
    val focus: Focus? = null,
    val suggestions: List<Suggestion>,
    val week: String,
) {
    @Serializable
    data class Stat(
        val key: String,
        val value: String,
        val label: String,
        val tone: DispatchTone,
        /** Asked when the tile is picked. */
        val prompt: String,
    )

    @Serializable
    data class NeedsYouRow(val id: String, val title: String, val clientSlug: String? = null, val reason: String, val tone: DispatchTone)

    @Serializable
    data class Suggestion(
        val id: String,
        val title: String,
        /** Why it's suggested now. */
        val reason: String,
        val prompt: String,
        val needsInput: Boolean? = null,
    )

    @Serializable
    data class Focus(val id: String, val title: String, val facts: List<String>, val tone: DispatchTone, val state: String)

    @Serializable data class TeamCount(val name: String, val count: Int)
    @Serializable data class Client(val slug: String, val name: String)
}

@Serializable
data class DispatchConversationList(
    /** False when Dispatch isn't switched on for this person: hide it, don't show an error. */
    val available: Boolean,
    /** May ask about the whole company. */
    val company: Boolean,
    val conversations: List<Summary>,
) {
    @Serializable
    data class Summary(
        val id: String,
        /** Empty for a whole-company chat. */
        val clientId: String,
        val title: String? = null,
        val updatedAt: Timestamp,
    )
}

@Serializable
data class DispatchConversation(
    val id: String,
    val title: String? = null,
    val client: Client? = null,
    val timeline: List<DispatchTimelineItem>,
) {
    @Serializable data class Client(val id: String, val slug: String, val name: String)
}

@Serializable(with = DispatchTimelineItemReader::class)
sealed interface DispatchTimelineItem {
    val id: String

    data class Question(val text: String, val at: Instant, val pictures: Int = 0) : DispatchTimelineItem {
        override val id: String get() = "q-${at.toEpochMilli()}"
    }

    data class Answer(val text: String, val at: Instant) : DispatchTimelineItem {
        override val id: String get() = "a-${at.toEpochMilli()}"
    }

    data class Action(val record: DispatchActionRecord) : DispatchTimelineItem {
        override val id: String get() = record.id
    }
}

internal object DispatchTimelineItemReader : JsonObjectReader<DispatchTimelineItem>("DispatchTimelineItem") {
    override fun read(json: JsonObject): DispatchTimelineItem = when (json.required<String>("type")) {
        "question" -> DispatchTimelineItem.Question(json.required("text"), json.at(), json.optional("pictures") ?: 0)
        "answer" -> DispatchTimelineItem.Answer(json.required("text"), json.at())
        else -> DispatchTimelineItem.Action(FoundryJson.decodeFromJsonElement(DispatchActionRecord.serializer(), json))
    }

    private fun JsonObject.at(): Instant = FoundryJson.decodeFromJsonElement(TimestampSerializer, required<JsonElement>("at"))
}

/** Something Dispatch proposed doing, kept in the conversation with what became of it. */
@Serializable
data class DispatchActionRecord(
    val id: String,
    val kind: String,
    val title: String,
    val lines: List<String>,
    /** pending, done, cancelled or failed (kept as text: the server may add one). */
    val status: String,
    val message: String? = null,
    val at: Timestamp,
)

@Serializable
data class DispatchCitation(
    /** task, meeting, wiki, document, drive, slack, release, overview, code, design, page, file or mail. */
    val kind: String,
    val id: String,
    val label: String,
    val href: String? = null,
)

@Serializable
data class DispatchActionCard(val id: String, val kind: String, val title: String, val lines: List<String>)

@Serializable
data class DispatchActionResult(
    /** done, cancelled or failed. */
    val status: String,
    val message: String,
    val taskIds: List<String>? = null,
)

/** One event of a Dispatch answer, decoded from the server-sent stream. */
sealed interface DispatchEvent {
    /** Sent first: a new chat learns its id. */
    data class Conversation(val id: String) : DispatchEvent
    /** More of the answer's text (markdown). */
    data class Text(val delta: String) : DispatchEvent
    /** What Dispatch is doing right now ("Reading the board..."). */
    data class Status(val text: String) : DispatchEvent
    /** A change Dispatch proposes; nothing happens until the person confirms. */
    data class Action(val card: DispatchActionCard) : DispatchEvent
    data class Sources(val citations: List<DispatchCitation>) : DispatchEvent
    /** A problem to show, in plain words. */
    data class Notice(val text: String) : DispatchEvent
    /** The chat moved to another of the person's clients. */
    data class Client(val slug: String, val name: String) : DispatchEvent
    data object Done : DispatchEvent
    /** An event this version doesn't know: ignored, so the server can add one safely. */
    data class Unknown(val event: String) : DispatchEvent

    companion object {
        fun of(event: ServerSentEvent): DispatchEvent = runCatching { read(event) }.getOrNull() ?: Unknown(event.event)

        private fun read(event: ServerSentEvent): DispatchEvent? {
            fun field(name: String): String = FoundryJson.decodeFromString<JsonObject>(event.data).required(name)
            return when (event.event) {
                "conversation" -> Conversation(field("id"))
                "text" -> Text(field("delta"))
                "status" -> Status(field("text"))
                "notice" -> Notice(field("text"))
                "action" -> Action(FoundryJson.decodeFromString(event.data))
                "sources" -> Sources(FoundryJson.decodeFromString(event.data))
                "client" -> Client(field("slug"), field("name"))
                "done" -> Done
                else -> null
            }
        }
    }
}

@Serializable
data class DispatchQuestion(
    val question: String,
    /** Follow-ups carry the conversation; a new chat names its client instead. */
    val conversationId: String? = null,
    val clientSlug: String? = null,
    /** The task Dispatch was opened from. */
    val focusTaskId: String? = null,
    /** So times come back in the person's own zone. */
    val timeZone: String? = ZoneId.systemDefault().id,
    /** Screenshots as data URLs, already shrunk (the server checks again). */
    val images: List<String>? = null,
)

/**
 * What the person changed on a proposed action before confirming it. Only the parts that are set are
 * sent; a cleared date is sent as null so the server can tell "clear" from "unchanged".
 */
data class DispatchActionEdits(
    /** For new tasks: one entry per proposed task, in the same order. */
    val tasks: List<TaskEdit>? = null,
    /** For a task update. */
    val title: String? = null,
    /** "YYYY-MM-DD". */
    val dueDate: FieldChange<String>? = null,
    val status: String? = null,
) {
    data class TaskEdit(val title: String? = null, val dueDate: FieldChange<String>? = null, val assignToMe: Boolean? = null)

    val isEmpty: Boolean get() = tasks == null && title == null && dueDate == null && status == null

    fun toJson(): JsonObject = buildJsonObject {
        tasks?.let { tasks ->
            putJsonArray("tasks") {
                tasks.forEach { task ->
                    addJsonObject {
                        task.title?.let { put("title", it) }
                        putChange("dueDate", task.dueDate, ::JsonPrimitive)
                        task.assignToMe?.let { put("assignToMe", it) }
                    }
                }
            }
        }
        title?.let { put("title", it) }
        putChange("dueDate", dueDate, ::JsonPrimitive)
        status?.let { put("status", it) }
    }
}

object DispatchApi {
    fun brief(clientSlug: String, taskId: String? = null): Endpoint<DispatchBrief> =
        get("api/dispatch/brief", "clientSlug" to clientSlug, "taskId" to taskId)

    fun conversations(clientSlug: String? = null): Endpoint<DispatchConversationList> =
        get("api/dispatch/conversations", "clientSlug" to clientSlug)

    fun conversation(id: String): Endpoint<DispatchConversation> = get("api/dispatch/conversations/$id")
    fun deleteConversation(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/dispatch/conversations/$id")

    /** Streams; read it with [ApiClient.ask], never `send`. */
    fun ask(question: DispatchQuestion): Endpoint<Empty> = send(HttpMethod.POST, "api/dispatch/chat", question)

    /**
     * Confirm or cancel a proposed action. [edits] are the person's changes from the review sheet,
     * applied by the server on confirm only (and only within the rules it already holds).
     */
    fun decide(id: String, confirm: Boolean, edits: DispatchActionEdits? = null): Endpoint<DispatchActionResult> {
        val body = buildJsonObject {
            put("decision", if (confirm) "confirm" else "cancel")
            if (confirm && edits != null) put("edits", edits.toJson())
        }
        return send(HttpMethod.POST, "api/dispatch/actions/$id", body)
    }
}

/** Ask Dispatch; the answer arrives as events. Stop collecting to stop it. */
fun ApiClient.ask(question: DispatchQuestion): Flow<DispatchEvent> = events(DispatchApi.ask(question)).map { DispatchEvent.of(it) }
