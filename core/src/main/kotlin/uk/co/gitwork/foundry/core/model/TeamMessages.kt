package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send

/** Something a person wrote to named people (web `/app/messages`, `src/server/team-messages.ts`). */
@Serializable
data class TeamMessage(
    val id: String,
    val subject: String,
    val body: String,
    val createdAt: Timestamp,
    val author: Author,
    val recipients: List<Recipient>,
    /** When you read it; null on one you sent (or haven't opened). */
    val readAt: Timestamp? = null,
    val isAuthor: Boolean,
) {
    @Serializable
    data class Author(val id: String, val name: String? = null, val email: String) {
        val displayName: String get() = name.orEmpty().ifEmpty { email }
    }

    @Serializable
    data class Recipient(val userId: String, val name: String? = null, val email: String, val readAt: Timestamp? = null) {
        val displayName: String get() = name.orEmpty().ifEmpty { email }
    }

    val readCount: Int get() = recipients.count { it.readAt != null }
}

@Serializable
data class TeamMessagePage(val messages: List<TeamMessage>, val nextCursor: String? = null)

@Serializable
data class TeamMessageReply(val message: TeamMessage)

/** Who an Admin can write to: `GET /api/team`. */
@Serializable
data class TeamAccounts(val members: List<Account>) {
    @Serializable
    data class Account(val userId: String, val name: String? = null, val email: String, val role: String) {
        val displayName: String get() = name.orEmpty().ifEmpty { email }
        /** Foundry serves everyone's photo from here, whether it was uploaded or came from Google. */
        val photoPath: String get() = "/api/avatars/$userId"
    }
}

object TeamMessagesApi {
    fun list(sent: Boolean = false, cursor: String? = null): Endpoint<TeamMessagePage> =
        get("api/messages", "sent" to if (sent) "1" else null, "cursor" to cursor)

    fun message(id: String): Endpoint<TeamMessageReply> = get("api/messages/$id")

    fun send(subject: String, body: String, recipientIds: List<String>): Endpoint<TeamMessageReply> =
        send(HttpMethod.POST, "api/messages", MessageBody(subject, body, recipientIds))

    fun accounts(): Endpoint<TeamAccounts> = get("api/team")

    fun setRead(id: String, read: Boolean): Endpoint<Empty> =
        request(if (read) HttpMethod.POST else HttpMethod.DELETE, "api/messages/$id/read")

    /** Takes a message out of your own list and nobody else's. */
    fun dismiss(id: String): Endpoint<Empty> = request(HttpMethod.POST, "api/messages/$id/dismiss")

    /** Takes back a message you sent, for everyone. */
    fun delete(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/messages/$id")

    @Serializable
    private data class MessageBody(val subject: String, val body: String, val recipientIds: List<String>)
}
