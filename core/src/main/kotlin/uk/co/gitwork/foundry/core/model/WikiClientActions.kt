package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.SkippingBadItems
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.putChange
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.upload
import uk.co.gitwork.foundry.core.api.urlPathEncoded

// What a client can do in their own wiki, as their page's routes take it
// (`src/app/api/wiki/[token]`). Editing a reply and writing in Pages are the same routes for the
// team, so those take either door.

/** A change to a request the team hasn't picked up yet. Only what's set is sent. */
@Serializable
data class WikiRequestEdit(
    val title: String? = null,
    val description: String? = null,
    val priority: String? = null,
    val categoryId: String? = null,
) {
    val isEmpty: Boolean get() = this == WikiRequestEdit()
}

/** Who the approval was recorded as. */
@Serializable
data class WikiApproval(val approvedByName: String? = null)

object WikiClientApi {
    /**
     * The client's answer to something the team is waiting on. No words is still an answer: it says
     * it's sorted, and the route wants the null written.
     */
    fun answer(door: WikiDoor, taskId: String, response: String?): Endpoint<Empty> =
        send(HttpMethod.POST, door.path("blockers/${taskId.urlPathEncoded}"), buildJsonObject { put("response", JsonPrimitive(response)) })

    fun editRequest(door: WikiDoor, id: String, edit: WikiRequestEdit): Endpoint<ClientWiki.Request> =
        send(HttpMethod.PATCH, door.path("intake-items/${id.urlPathEncoded}"), edit)

    fun editReply(door: WikiDoor, requestId: String, id: String, body: String): Endpoint<ClientWiki.Comment> =
        send(HttpMethod.PATCH, reply(door, requestId, id), mapOf("body" to body))

    fun deleteReply(door: WikiDoor, requestId: String, id: String): Endpoint<ClientWiki.Comment> =
        request(HttpMethod.DELETE, reply(door, requestId, id))

    /** The most one approval takes. A client approves; only the team takes an approval back. */
    const val APPROVALS_AT_ONCE = 20
    fun approve(door: WikiDoor, ids: List<String>): Endpoint<WikiApproval> =
        send(HttpMethod.POST, door.path("changelog/approve"), mapOf("ids" to ids))

    /** The words as they've changed them. Empty puts the starting draft back. */
    fun editDoc(door: WikiDoor, key: String, body: String): Endpoint<WikiLaunchpadReply> =
        send(HttpMethod.PATCH, door.path("launchpad/docs/${key.urlPathEncoded}"), mapOf("body" to body))

    fun approveDoc(door: WikiDoor, key: String, approved: Boolean): Endpoint<WikiLaunchpadReply> =
        send(HttpMethod.POST, door.path("launchpad/docs/${key.urlPathEncoded}"), mapOf("approved" to approved))

    private fun reply(door: WikiDoor, requestId: String, id: String) =
        door.path("intake-items/${requestId.urlPathEncoded}/comments/${id.urlPathEncoded}")
}

// Pages

@Serializable
data class WikiPageDraft(
    val title: String? = null,
    val content: String? = null,
    /**
     * When the copy being edited was saved, so someone else's newer words aren't lost: the server
     * refuses if the page has moved on.
     */
    val baseUpdatedAt: Timestamp? = null,
    /** The team's own page. Left out for a client, who can't make one. */
    val teamOnly: Boolean? = null,
)

@Serializable
data class WikiPageReply(val page: ClientWiki.TextPage)

object WikiPagesApi {
    fun add(door: WikiDoor, draft: WikiPageDraft): Endpoint<WikiPageReply> = send(HttpMethod.POST, door.path("text-pages"), draft)
    fun edit(door: WikiDoor, id: String, draft: WikiPageDraft): Endpoint<WikiPageReply> = send(HttpMethod.PATCH, path(door, id), draft)
    fun delete(door: WikiDoor, id: String): Endpoint<Empty> = request(HttpMethod.DELETE, path(door, id))
    private fun path(door: WikiDoor, id: String) = door.path("text-pages/${id.urlPathEncoded}")
}

// The Plan's cards

/** What a client can say about a card, with `SIGN_OFF_LABELS` as the button that does it. */
enum class WikiSignOff(val wire: String, val title: String) {
    COMMENT("comment", "Comment"),
    APPROVED("approved", "Approve"),
    GO_AHEAD("go_ahead", "Go ahead"),
    CHANGES("changes_requested", "Changes needed"),

    /** Not kept as itself: the card moves to Done and is approved. */
    COMPLETED("completed", "Mark as completed");

    companion object {
        /** `BOARD_LIMITS.feedback`. */
        const val MAX_WORDS = 4_000
        fun of(wire: String?): WikiSignOff? = entries.firstOrNull { it.wire == wire }
    }
}

/** One entry on a card: a word from someone, a sign-off, or a change the board wrote down. */
@Serializable
data class WikiCardFeedback(
    val id: String,
    /** comment, approved, go_ahead, changes_requested, or change. */
    val kind: String,
    val body: String? = null,
    val authorName: String,
    /** client or team */
    val side: String,
    val createdAt: Timestamp? = null,
) {
    val isClient: Boolean get() = side == "client"
}

@Serializable
data class WikiCardThread(@Serializable(with = SkippingBadItems::class) val feedback: List<WikiCardFeedback> = emptyList())

/** What was said, as kept. A completed card is moved rather than said something about, so it may have none. */
@Serializable
data class WikiCardEntry(val entry: WikiCardFeedback? = null)

@Serializable private data class WikiSignOffBody(val kind: String, val body: String? = null)
@Serializable private data class WikiCardMove(val laneKey: String, val orderKey: Double)

/** What to change on a card; null is left alone, and a [FieldChange] of null takes the detail away. */
data class WikiCardEdit(
    val title: String? = null,
    val priority: String? = null,
    val description: FieldChange<String>? = null,
    val release: FieldChange<String>? = null,
    /** "YYYY-MM-DD" */
    val due: FieldChange<String>? = null,
) {
    val isEmpty: Boolean get() = this == WikiCardEdit()

    fun toJson(): JsonObject = buildJsonObject {
        title?.let { put("title", it) }
        priority?.let { put("priority", it) }
        putChange("description", description, ::JsonPrimitive)
        putChange("releaseId", release, ::JsonPrimitive)
        putChange("dueDate", due, ::JsonPrimitive)
    }
}

object WikiCardsApi {
    fun card(door: WikiDoor, id: String): Endpoint<WikiCardReply> = get(path(door, id))
    fun edit(door: WikiDoor, id: String, edit: WikiCardEdit): Endpoint<WikiCardReply> = send(HttpMethod.PATCH, path(door, id), edit.toJson())
    fun delete(door: WikiDoor, id: String): Endpoint<Empty> = request(HttpMethod.DELETE, path(door, id))

    /** To another column, or another place in its own. */
    fun move(door: WikiDoor, id: String, laneKey: String, orderKey: Double): Endpoint<WikiCardReply> =
        send(HttpMethod.POST, "${path(door, id)}/move", WikiCardMove(laneKey, orderKey))

    /** Off the Plan's Timeline, or back on it. The card itself stays. */
    fun hide(door: WikiDoor, id: String, hidden: Boolean): Endpoint<WikiCardReply> = send(HttpMethod.POST, "${path(door, id)}/hidden", mapOf("hidden" to hidden))

    fun feedback(door: WikiDoor, id: String): Endpoint<WikiCardThread> = get("${path(door, id)}/feedback")
    fun say(door: WikiDoor, id: String, kind: WikiSignOff, words: String?): Endpoint<WikiCardEntry> =
        send(HttpMethod.POST, "${path(door, id)}/feedback", WikiSignOffBody(kind.wire, words))

    fun addImage(door: WikiDoor, id: String, jpeg: ByteArray): Endpoint<WikiCardReply> =
        upload(HttpMethod.POST, "${path(door, id)}/images", jpeg, field = "file", filename = "Screenshot.jpg", mimeType = "image/jpeg")
    fun deleteImage(door: WikiDoor, id: String, imageId: String): Endpoint<WikiCardReply> = request(HttpMethod.DELETE, image(door, id, imageId))
    fun image(door: WikiDoor, id: String, imageId: String): String = "${path(door, id)}/images/${imageId.urlPathEncoded}"

    private fun path(door: WikiDoor, id: String) = door.path("${door.cards}/${id.urlPathEncoded}")
}

// The Plan's dates

/** A date on the Plan that isn't a release: a launch, an event, a content drop. */
data class WikiKeyDateDraft(
    val title: String,
    /** "YYYY-MM-DD" */
    val date: String,
    val note: String? = null,
) {
    /** An emptied note is sent as null, which clears it. */
    fun toJson(): JsonObject = buildJsonObject {
        put("title", title)
        put("date", date)
        put("note", note?.let(::JsonPrimitive) ?: JsonNull)
    }
}

/** The Plan is read again after each of these, so the answers aren't. */
object WikiDatesApi {
    fun add(door: WikiDoor, draft: WikiKeyDateDraft): Endpoint<Empty> = send(HttpMethod.POST, door.path("board/key-dates"), draft.toJson())
    fun edit(door: WikiDoor, id: String, draft: WikiKeyDateDraft): Endpoint<Empty> = send(HttpMethod.PATCH, path(door, id), draft.toJson())
    fun delete(door: WikiDoor, id: String): Endpoint<Empty> = request(HttpMethod.DELETE, path(door, id))
    private fun path(door: WikiDoor, id: String) = door.path("board/key-dates/${id.urlPathEncoded}")

    /** The client's own way to add or move a release: the same facts the team's form has. */
    fun addRelease(door: WikiDoor, draft: WikiReleaseDraft): Endpoint<Empty> = send(HttpMethod.POST, door.path("board/releases"), draft.toBoardJson())
    fun editRelease(door: WikiDoor, id: String, draft: WikiReleaseDraft): Endpoint<Empty> =
        send(HttpMethod.PATCH, door.path("board/releases/${id.urlPathEncoded}"), draft.toBoardJson())
}
