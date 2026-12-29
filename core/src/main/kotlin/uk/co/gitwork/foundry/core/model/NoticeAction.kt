package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.urlPathEncoded

/** A button on a notification. The server says which a person may use, and still decides when they do. */
enum class NoticeButton(
    val title: String,
    /** What to type first; null when a tap is enough. */
    val asks: String? = null,
    /** Decisions need the phone unlocked: anyone can press a button on a locked screen. */
    val needsUnlock: Boolean = false,
    /** While it's being sent. */
    val doing: String,
    val failed: String,
    /** Sending it twice does what sending it once does, so a lost answer can be tried again. */
    val isRepeatable: Boolean = true,
) {
    APPROVE("Approve", needsUnlock = true, doing = "Approving\u2026", failed = "Couldn\u2019t approve it"),
    DECLINE("Decline", "Reason", needsUnlock = true, doing = "Declining\u2026", failed = "Couldn\u2019t decline it"),
    REJECT("Reject", "Reason", needsUnlock = true, doing = "Rejecting\u2026", failed = "Couldn\u2019t reject it"),
    REPLY("Reply", "Reply", doing = "Sending\u2026", failed = "Your reply wasn\u2019t sent", isRepeatable = false),
    DONE("Mark done", needsUnlock = true, doing = "Marking done\u2026", failed = "Couldn\u2019t mark it done"),
    MAKE_TASK("Make a task", needsUnlock = true, doing = "Making a task\u2026", failed = "Couldn\u2019t make a task"),
    ACKNOWLEDGE("Acknowledge", doing = "Acknowledging\u2026", failed = "Couldn\u2019t acknowledge it"),
}

/** What a notification is about, and what can be done from it. One the app doesn't know has no buttons. */
enum class NoticeCategory(internal val target: String, vararg buttons: NoticeButton) {
    LEAVE("leave", NoticeButton.APPROVE, NoticeButton.DECLINE),
    EXPENSE("expense", NoticeButton.APPROVE, NoticeButton.REJECT),
    TASK("task", NoticeButton.REPLY, NoticeButton.DONE),
    REQUEST("request", NoticeButton.REPLY, NoticeButton.MAKE_TASK),
    /** The person may answer it but not make a task of it, or it already is one. */
    REQUEST_REPLY("request", NoticeButton.REPLY),
    MESSAGE("message", NoticeButton.REPLY),
    MONITOR("incident", NoticeButton.ACKNOWLEDGE),
    DISPATCH_WORK("dispatchRun"),
    CLIENT_CARD("card", NoticeButton.APPROVE, NoticeButton.REPLY),
    CLIENT_REQUEST("request", NoticeButton.REPLY),
    CLIENT_RELEASE("release", NoticeButton.APPROVE);

    val buttons: List<NoticeButton> = buttons.toList()

    /** Sent to a client, in their own wiki, and answered with their session rather than the team's. */
    val isClients: Boolean get() = name.startsWith("CLIENT_")
}

/** `action` on a notification: the one thing it's about. */
@Serializable(with = NoticeActionReader::class)
data class NoticeAction(val category: NoticeCategory, val id: String, val clientSlug: String? = null) {
    val buttons: List<NoticeButton> get() = if (needsClient && clientSlug == null) emptyList() else category.buttons
    private val needsClient get() = category in setOf(NoticeCategory.REQUEST, NoticeCategory.REQUEST_REPLY, NoticeCategory.MONITOR)

    /**
     * The request a button makes, or null when this has no such button or it needs words and has none.
     * [portal] is the client's own wiki, for theirs.
     */
    fun request(button: NoticeButton, words: String? = null, portal: WikiDoor.Client? = null): Endpoint<Empty>? {
        val text = words?.trim().orEmpty()
        if (button !in buttons || (button.asks != null && text.isEmpty())) return null
        val record = id.urlPathEncoded
        val approve = button == NoticeButton.APPROVE
        return when (category) {
            NoticeCategory.LEAVE -> post("api/backstage/leave/$record/${if (approve) "approve" else "reject"}") { if (!approve) put("note", text) }
            // Refused, not overturned, when a colleague has already decided it.
            NoticeCategory.EXPENSE -> post("api/backstage/expenses/$record/review") {
                put("status", if (approve) "APPROVED" else "REJECTED")
                if (!approve) put("note", text)
                put("onlyIfPending", true)
            }
            NoticeCategory.TASK -> if (button == NoticeButton.DONE) send(HttpMethod.PATCH, "api/tasks/$record", mapOf("status" to "DONE"))
            else post("api/tasks/$record/comments") { put("body", text) }
            NoticeCategory.REQUEST, NoticeCategory.REQUEST_REPLY -> {
                val item = WikiDoor.Team(clientSlug ?: return null).path("intake-items/$record")
                if (button == NoticeButton.MAKE_TASK) post("$item/promote") { } else post("$item/comments") { put("body", text) }
            }
            NoticeCategory.MESSAGE -> post("api/messages/$record/reply") { put("body", text) }
            NoticeCategory.MONITOR -> post(WikiDoor.Team(clientSlug ?: return null).path("monitors/incidents/$record")) { put("action", "acknowledge") }
            NoticeCategory.DISPATCH_WORK -> null
            // The server works out from the card's column whether this is a go-ahead or an approval.
            NoticeCategory.CLIENT_CARD -> post((portal ?: return null).path("board/tasks/$record/feedback")) {
                put("kind", if (approve) "approved" else "comment")
                if (!approve) put("body", text)
            }
            NoticeCategory.CLIENT_REQUEST -> post((portal ?: return null).path("intake-items/$record/comments")) { put("body", text) }
            NoticeCategory.CLIENT_RELEASE -> send(HttpMethod.POST, (portal ?: return null).path("changelog/approve"), mapOf("ids" to listOf(id)))
        }
    }

    private fun post(path: String, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): Endpoint<Empty> =
        send(HttpMethod.POST, path, buildJsonObject(body))

    companion object {
        /** From the server's words. Null for a category this version doesn't know, or one that isn't about what it says. */
        fun of(category: String?, type: String?, id: String?, clientSlug: String?): NoticeAction? {
            val known = NoticeCategory.entries.firstOrNull { it.name == category } ?: return null
            if (type != known.target || id.isNullOrBlank()) return null
            return NoticeAction(known, id, clientSlug?.ifBlank { null })
        }
    }
}

/** Anything that can't be read is no action at all: the notification still shows, without buttons. */
internal object NoticeActionReader : KSerializer<NoticeAction?> {
    override val descriptor = buildClassSerialDescriptor("uk.co.gitwork.foundry.NoticeAction")

    override fun deserialize(decoder: Decoder): NoticeAction? {
        val json = (decoder as JsonDecoder).decodeJsonElement() as? JsonObject ?: return null
        val target = json["target"] as? JsonObject ?: return null
        return NoticeAction.of(json.text("category"), target.text("type"), target.text("id"), target.text("clientSlug"))
    }

    override fun serialize(encoder: Encoder, value: NoticeAction?) = (encoder as JsonEncoder).encodeJsonElement(buildJsonObject {
        if (value == null) return@buildJsonObject
        put("category", value.category.name)
        put("target", buildJsonObject { put("type", value.category.target); put("id", value.id); value.clientSlug?.let { put("clientSlug", it) } })
    })

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
}
