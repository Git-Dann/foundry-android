package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.JsonObjectReader
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.optional
import uk.co.gitwork.foundry.core.api.putChange
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.upload
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

// Client tasks: the cards on a client's task board (`/api/tasks`). Not My work: these belong to
// the client and the team, and My work only ever shows them, never stores them.

/**
 * The five statuses, named as the server spells them. `UI_DONE` is still accepted from older rows
 * and reads as In review, as the server does on read; anything unknown reads as To do rather than
 * failing the whole list.
 */
@Serializable(with = TaskStatusSerializer::class)
enum class TaskStatus(val label: String) {
    BACKLOG("Backlog"),
    TODO("To do"),
    DOING("Doing"),
    IN_REVIEW("In review"),
    DONE("Done");

    /** The web counts these as "you're on it now" (My work's Today shows them whatever the date). */
    val isActive: Boolean get() = this == DOING || this == IN_REVIEW

    companion object {
        /** The status the server sent as text, or null when it isn't one of these. */
        fun of(value: String): TaskStatus? = if (value == "UI_DONE") IN_REVIEW else entries.firstOrNull { it.name == value }

        /** A status the server sent as text, in words. */
        fun label(value: String): String = of(value)?.label ?: value
    }
}

internal object TaskStatusSerializer : KSerializer<TaskStatus> {
    override val descriptor = PrimitiveSerialDescriptor("TaskStatus", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: TaskStatus) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): TaskStatus = TaskStatus.of(decoder.decodeString()) ?: TaskStatus.TODO
}

@Serializable
data class TaskUserRef(val id: String, val name: String, val avatarUrl: String? = null)

@Serializable
data class TaskClientRef(val id: String, val name: String, val slug: String)

@Serializable
data class TaskReleaseRef(
    val id: String,
    val version: String? = null,
    val name: String? = null,
    /** The number to show: the changelog's when the client numbers releases that way. */
    val displayVersion: String? = null,
) {
    val number: String get() = displayVersion ?: version ?: ""
}

/** The client's own card a developer's task is part of. */
@Serializable
data class TaskCardRef(val id: String, val title: String)

/** The category (feature block) a task is planned in. */
@Serializable
data class TaskBlockRef(val id: String, val name: String)

/** Flagged for follow-up: the whole team sees who, when and why. */
@Serializable
data class TaskFlag(val at: String, val by: TaskUserRef? = null, val note: String? = null)

/** The server takes exactly these three; there is no "urgent". */
@Serializable
enum class TaskPriority(val label: String) { HIGH("High"), MEDIUM("Medium"), LOW("Low") }

/** A task's ticket type, worded as the web words it. */
@Serializable
enum class TaskLabel(val label: String) {
    BACKEND("Backend"), FRONTEND("Frontend"), UI_UX("UI/UX Done"), RESEARCH("Research"), DESIGN("Design"), SUPPORT("Support")
}

/**
 * One task as the list and the board show it. Fields the app doesn't use are left undecoded, and
 * everything the server can omit is optional, so a new field never breaks the board.
 */
@Serializable
data class ClientTask(
    val id: String,
    val client: TaskClientRef,
    val title: String,
    @Required val status: TaskStatus = TaskStatus.TODO,
    @Required val assignees: List<TaskUserRef> = emptyList(),
    val description: String? = null,
    val acceptanceCriteria: String? = null,
    val boardColumnId: String? = null,
    val priority: String? = null,
    val label: String? = null,
    @Required val orderKey: Double = 0.0,
    /** Full ISO date-time; the task's day is its first ten characters (UTC), as on the web. */
    val dueDate: String? = null,
    val archivedAt: String? = null,
    /**
     * What's needed from the client. Only the task itself carries it: the server's list leaves it
     * (and the description) out.
     */
    val blockedReason: String? = null,
    /** The client's answer to [blockedReason], from their wiki. */
    val blockedResponse: String? = null,
    val flag: TaskFlag? = null,
    val release: TaskReleaseRef? = null,
    val featureBlock: TaskBlockRef? = null,
    val parentId: String? = null,
    val startedAt: String? = null,
    val attachmentCount: Int? = null,
    val commentCount: Int? = null,
    val subtaskCount: Int? = null,
    val subtaskDoneCount: Int? = null,
    /** The client's say on it, from their wiki: "approved", "go_ahead" or "changes_requested". */
    val clientSignOff: String? = null,
    /**
     * Set when this is one of the client's own cards, which their wiki's board shows. Any other task
     * shows there only when that wiki is set to show everything.
     */
    val itemType: String? = null,
    val estimateHours: Double? = null,
    /** The client's card this task delivers. */
    val productCard: TaskCardRef? = null,
    val createdAt: String? = null,
) {
    /** "YYYY-MM-DD", or null when the task has no due date. */
    val dueDay: String? get() = dueDate?.take(10)
    val isBlocked: Boolean get() = !blockedReason.isNullOrEmpty()

    /**
     * The server's answer to a move says 0 subtasks are done, whatever the truth; only the list and
     * the task itself count them. Keeps what was known.
     */
    fun keepingCounts(before: ClientTask): ClientTask {
        val total = subtaskCount ?: 0
        return if (total > 0) copy(subtaskDoneCount = minOf(before.subtaskDoneCount ?: 0, total)) else this
    }

    /** The answer to an edit also leaves out the client's sign-off and the name of the card it delivers. */
    fun keepingDetails(before: ClientTask): ClientTask = keepingCounts(before).copy(
        clientSignOff = clientSignOff ?: before.clientSignOff,
        productCard = if (productCard?.id == before.productCard?.id) before.productCard else productCard,
    )

    /** Days since work started, for a task in progress (web `lib/tasks/stuck.ts`, UTC days). */
    fun daysInProgress(now: Instant = Instant.now()): Int? {
        val day = startedAt?.take(10).takeIf { status.isActive } ?: return null
        val started = runCatching { LocalDate.parse(day) }.getOrNull() ?: return null
        return ChronoUnit.DAYS.between(started, now.atOffset(ZoneOffset.UTC).toLocalDate()).toInt().coerceAtLeast(0)
    }

    /** Started five or more days ago and still going: the web's "stuck in progress". */
    fun isStuck(now: Instant = Instant.now()): Boolean = (daysInProgress(now) ?: 0) >= 5
}

@Serializable
data class TaskComment(val id: String, val author: TaskUserRef? = null, val body: String, val createdAt: String) {
    /** The body with `@[Name](userId)` mention tokens shown as "@Name". */
    val displayBody: String get() = body.replace(mention) { "@" + it.groupValues[1] }

    companion object { private val mention = Regex("@\\[([^\\]]+)\\]\\([^)]+\\)") }
}

/**
 * What the client and the team have said to each other about a card, on the client's own board
 * (`/api/tasks/{id}/client-feedback`). Comments are the team's; this the client reads.
 */
@Serializable
data class TaskFeedback(
    val id: String,
    /** comment, approved, go_ahead, changes_requested, or change (the board's own note of an edit). */
    val kind: String,
    val body: String? = null,
    val authorName: String,
    /** "client" or "team". */
    val side: String,
    val createdAt: String,
) {
    val isFromClient: Boolean get() = side == "client"
}

@Serializable data class TaskFeedbackList(val feedback: List<TaskFeedback>)
@Serializable data class TaskFeedbackSaved(val entry: TaskFeedback)

/**
 * Picking people with "@" in a comment. On the wire a mention is `@[Name](userId)`; the person types
 * and reads "@Name".
 */
object TaskMentions {
    /** The name being typed after the last "@", or null when the cursor isn't in one. */
    fun query(text: String): String? {
        val at = text.lastIndexOf('@')
        if (at < 0 || (at > 0 && !text[at - 1].isWhitespace())) return null
        val typed = text.substring(at + 1)
        // Two words at most ("Priya Sh"), so an "@" early in a sentence doesn't hold the list open.
        return typed.takeIf { '\n' !in it && it.split(" ").size <= 2 }
    }

    /** Replaces what's being typed with the chosen name. */
    fun completing(text: String, name: String): String {
        val at = text.lastIndexOf('@')
        return if (at < 0) text else text.substring(0, at) + "@$name "
    }

    /**
     * The comment as the server stores it: each chosen "@Name" becomes its token. Longer names go
     * first, so "@Tom Ellis" isn't read as "@Tom" and a stray surname.
     */
    fun encode(text: String, people: List<TaskUserRef>): String {
        var pieces = listOf(Piece(text, isToken = false))
        for (person in people.filter { it.name.isNotEmpty() }.sortedByDescending { it.name.length }) {
            val token = Piece("@[${person.name}](${person.id})", isToken = true)
            pieces = pieces.flatMap { piece ->
                if (piece.isToken) return@flatMap listOf(piece)
                piece.text.split("@${person.name}").flatMapIndexed { index, part ->
                    val plain = Piece(part, isToken = false)
                    if (index == 0) listOf(plain) else listOf(token, plain)
                }
            }
        }
        return pieces.joinToString("") { it.text }
    }

    private class Piece(val text: String, val isToken: Boolean)
}

@Serializable
data class TaskAttachment(val id: String, val mime: String, val filename: String? = null)

/** One of a client's releases (`/api/releases`). */
@Serializable
data class TaskRelease(val id: String, val version: String, val name: String? = null, val displayVersion: String? = null) {
    val ref: TaskReleaseRef get() = TaskReleaseRef(id, version, name, displayVersion)
    val title: String get() = listOfNotNull(displayVersion ?: version, name).filter { it.isNotEmpty() }.joinToString(" \u00B7 ")
}

/** Someone who can be given a task, from the team list. */
@Serializable
data class TaskPerson(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    val role: String? = null,
    val assignedClientIds: List<String>? = null,
) {
    val ref: TaskUserRef get() = TaskUserRef(id, name, avatarUrl)
    private val isAdmin: Boolean get() = role == "ADMIN" || role == "SUPER_ADMIN"

    companion object {
        /**
         * Who the web offers for a client's task: the people on that client, then the admins. Anyone
         * already on the task stays in the list, so they can be taken off it.
         */
        fun assignable(people: List<TaskPerson>, clientId: String, current: List<TaskUserRef> = emptyList()): List<TaskUserRef> {
            val sorted = people.sortedWith(compareBy(TextRules.byName) { it.name })
            val team = sorted.filter { !it.isAdmin && clientId in it.assignedClientIds.orEmpty() }
            val offered = (team + sorted.filter { it.isAdmin }).map { it.ref }
            return current.filter { person -> offered.none { it.id == person.id } } + offered
        }
    }
}

/** A new client task (web `taskInputSchema`). A null field isn't sent. */
@Serializable
data class TaskDraft(
    val clientId: String,
    val title: String,
    val description: String? = null,
    val acceptanceCriteria: String? = null,
    val status: TaskStatus? = null,
    val priority: TaskPriority? = null,
    val label: TaskLabel? = null,
    val assigneeIds: List<String>? = null,
    val featureBlockId: String? = null,
    val releaseId: String? = null,
    val parentId: String? = null,
    /** "YYYY-MM-DD". */
    val dueDate: String? = null,
    val estimateHours: Double? = null,
)

/**
 * A change to a client task (web `taskUpdateSchema`). A field left null isn't sent;
 * `FieldChange.clear` clears it.
 */
data class TaskPatch(
    val title: String? = null,
    val description: FieldChange<String>? = null,
    val acceptanceCriteria: FieldChange<String>? = null,
    val status: TaskStatus? = null,
    val priority: TaskPriority? = null,
    val label: FieldChange<TaskLabel>? = null,
    val assigneeIds: List<String>? = null,
    val featureBlockId: FieldChange<String>? = null,
    val releaseId: FieldChange<String>? = null,
    val dueDate: FieldChange<String>? = null,
    val archived: Boolean? = null,
    val blockedReason: FieldChange<String>? = null,
    val flag: FieldChange<Flag>? = null,
    val estimateHours: FieldChange<Double>? = null,
) {
    data class Flag(val note: String? = null)

    fun toJson(): JsonObject = buildJsonObject {
        title?.let { put("title", it) }
        putChange("description", description, ::JsonPrimitive)
        putChange("acceptanceCriteria", acceptanceCriteria, ::JsonPrimitive)
        status?.let { put("status", it.name) }
        priority?.let { put("priority", it.name) }
        putChange("label", label) { JsonPrimitive(it.name) }
        assigneeIds?.let { ids -> putJsonArray("assigneeIds") { ids.forEach { add(it) } } }
        putChange("featureBlockId", featureBlockId, ::JsonPrimitive)
        putChange("releaseId", releaseId, ::JsonPrimitive)
        putChange("dueDate", dueDate, ::JsonPrimitive)
        archived?.let { put("archived", it) }
        putChange("blockedReason", blockedReason, ::JsonPrimitive)
        putChange("flag", flag) { flag -> buildJsonObject { flag.note?.let { put("note", it) } } }
        putChange("estimateHours", estimateHours) { JsonPrimitive(it) }
    }
}

/** `GET /api/tasks/{id}`: the task with its full text, comments, subtasks and attachments. */
@Serializable(with = TaskDetailReader::class)
data class TaskDetail(
    val task: ClientTask,
    val comments: List<TaskComment> = emptyList(),
    val subtasks: List<ClientTask> = emptyList(),
    val attachments: List<TaskAttachment> = emptyList(),
)

internal object TaskDetailReader : JsonObjectReader<TaskDetail>("TaskDetail") {
    override fun read(json: JsonObject) = TaskDetail(
        task = FoundryJson.decodeFromJsonElement(ClientTask.serializer(), json),
        comments = json.optional("comments") ?: emptyList(),
        subtasks = json.optional("subtasks") ?: emptyList(),
        attachments = json.optional("attachments") ?: emptyList(),
    )
}

object TasksApi {
    /**
     * Top-level tasks. `assigneeId = "me"` is the caller's own; with [clientId], one client's board.
     * The server keeps done tasks from the last 90 days by default.
     */
    fun tasks(assigneeId: String? = null, clientId: String? = null, limit: Int = 200): Endpoint<List<ClientTask>> =
        get("api/tasks", "limit" to "$limit", "assigneeId" to assigneeId, "clientId" to clientId)

    /** A client's archived tasks: off the board, but not deleted. */
    fun archived(clientId: String): Endpoint<List<ClientTask>> =
        get("api/tasks", "limit" to "500", "clientId" to clientId, "archived" to "true")

    fun task(id: String): Endpoint<TaskDetail> = get("api/tasks/$id")
    fun create(draft: TaskDraft): Endpoint<ClientTask> = send(HttpMethod.POST, "api/tasks", draft)
    fun update(id: String, patch: TaskPatch): Endpoint<ClientTask> = send(HttpMethod.PATCH, "api/tasks/$id", patch.toJson())

    /**
     * Moves a card: its status, its place in the lane, and the custom column it sits in. [beforeId]
     * is the card it was dropped in front of: when two cards share an order key, no midpoint fits
     * between them, and the server needs it to put the card where it was dropped.
     */
    fun move(id: String, status: TaskStatus, orderKey: Double, boardColumnId: String?, beforeId: String? = null): Endpoint<ClientTask> {
        val body = buildJsonObject {
            put("status", status.name)
            put("orderKey", orderKey)
            // Always sent: null puts the task in its status's own lane.
            val column: JsonElement = boardColumnId?.let(::JsonPrimitive) ?: JsonNull
            put("boardColumnId", column)
            beforeId?.let { put("beforeId", it) }
        }
        return send(HttpMethod.POST, "api/tasks/$id/move", body)
    }

    /** For good, with its subtasks, comments and pictures. Archiving is the one that can be undone. */
    fun delete(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/tasks/$id")

    /** A picture on a task: JPEG, PNG, WebP, GIF or HEIC, up to 8 MB. */
    fun attach(id: String, image: ByteArray, filename: String, mimeType: String = "image/jpeg"): Endpoint<TaskAttachment> =
        upload(HttpMethod.POST, "api/tasks/$id/attachments", image, field = "file", filename = filename, mimeType = mimeType)

    fun deleteAttachment(taskId: String, id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/tasks/$taskId/attachments/$id")

    fun feedback(taskId: String): Endpoint<TaskFeedbackList> = get("api/tasks/$taskId/client-feedback")

    /** A reply the client reads on their board. */
    fun replyToClient(taskId: String, body: String): Endpoint<TaskFeedbackSaved> =
        send(HttpMethod.POST, "api/tasks/$taskId/client-feedback", mapOf("kind" to "comment", "body" to body))

    fun comment(id: String, body: String): Endpoint<TaskComment> =
        send(HttpMethod.POST, "api/tasks/$id/comments", mapOf("body" to body))

    fun releases(clientId: String): Endpoint<List<TaskRelease>> = get("api/releases", "clientId" to clientId)

    /** A client's plan: the categories its tasks belong in. */
    fun categories(clientId: String): Endpoint<List<TaskBlockRef>> = get("api/feature-blocks", "clientId" to clientId)

    /** The team, with who is on which client. Refused to a guest. */
    fun people(): Endpoint<List<TaskPerson>> = get("api/backstage/team")

    /** A client's extra lanes. The five status lanes always exist besides these. */
    fun boardColumns(clientId: String): Endpoint<List<BoardColumn>> = get("api/board-columns", "clientId" to clientId)
}
