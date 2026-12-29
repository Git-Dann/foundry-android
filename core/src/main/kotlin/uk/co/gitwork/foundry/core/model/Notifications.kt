package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.send

/**
 * The bell (web `src/lib/notifications/tabs.ts`): For you is aimed at you and is the only tab its
 * number counts; Clients and Monitoring never ring and read as read after two days.
 */
enum class NotificationTab(val key: String, val title: String) {
    FOR_YOU("for-you", "For you"),
    CLIENTS("clients", "Clients"),
    MONITORING("monitoring", "Monitoring"),
}

/** One row of the bell: `GET /api/notifications`. */
@Serializable
data class FoundryNotification(
    val id: String,
    val event: String,
    val title: String,
    val body: String? = null,
    /** How many times it happened, folded into one row. */
    val count: Int,
    val read: Boolean,
    val actionUrl: String? = null,
    val updatedAt: Timestamp,
) {
    /** The title without the coloured circle some alerts start with: that's for Slack, and here the words already say it. */
    val words: String get() {
        val first = title.codePointAt(0.takeIf { title.isNotEmpty() } ?: return title)
        if (Character.getType(first) != Character.OTHER_SYMBOL.toInt()) return title
        return title.drop(Character.charCount(first)).trimStart('\uFE0F').trim()
    }

    val route: NotificationRoute? get() = actionUrl?.let { NotificationRoute.of(it) }
}

/** `GET /api/notifications/unread-count`. */
@Serializable
data class UnreadCounts(
    /** For you only: the bell's number. */
    val unread: Int,
    val byTab: Map<String, Int>,
) {
    operator fun get(tab: NotificationTab): Int = byTab[tab.key] ?: 0
}

object NotificationsApi {
    fun list(tab: NotificationTab, limit: Int = 60): Endpoint<List<FoundryNotification>> =
        get("api/notifications", "tab" to tab.key, "limit" to "$limit")

    fun unreadCounts(): Endpoint<UnreadCounts> = get("api/notifications/unread-count")

    fun markRead(ids: List<String>): Endpoint<Empty> = send(HttpMethod.POST, "api/notifications/read", mapOf("ids" to ids))

    fun markAllRead(tab: NotificationTab): Endpoint<Empty> =
        send(HttpMethod.POST, "api/notifications/read", buildJsonObject { put("all", true); put("tab", tab.key) })
}
