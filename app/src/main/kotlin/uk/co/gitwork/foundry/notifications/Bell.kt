package uk.co.gitwork.foundry.notifications

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.FoundryNotification
import uk.co.gitwork.foundry.core.model.NotificationTab
import uk.co.gitwork.foundry.core.model.NotificationsApi
import uk.co.gitwork.foundry.core.model.UnreadCounts
import uk.co.gitwork.foundry.ui.Loadable

/**
 * The bell. One for the app, so its number is the same on Home, in the menu and on the list. [onRead]
 * hears which rows were read here, to take them off the phone's own notifications too.
 */
class Bell(private val api: ApiClient, private val onRead: (List<String>) -> Unit = {}) {
    private val lists = mutableStateMapOf<NotificationTab, Loadable<List<FoundryNotification>>>()
    private var counts by mutableStateOf(UnreadCounts(0, emptyMap()))

    val unread: Int get() = counts.unread
    fun unread(tab: NotificationTab): Int = counts[tab]
    fun list(tab: NotificationTab): Loadable<List<FoundryNotification>> = lists[tab] ?: Loadable.Loading

    suspend fun refreshCounts() {
        try { counts = api.send(NotificationsApi.unreadCounts()) } catch (_: ApiError) { }
    }

    suspend fun load(tab: NotificationTab): ApiError? {
        if (lists[tab]?.valueOrNull == null) api.cached(NotificationsApi.list(tab))?.let { lists[tab] = Loadable.Ready(it) }
        val failure = try {
            lists[tab] = Loadable.Ready(api.send(NotificationsApi.list(tab)))
            null
        } catch (error: ApiError) {
            if (lists[tab]?.valueOrNull == null) lists[tab] = Loadable.Failed(error)
            error
        }
        refreshCounts()
        return failure
    }

    /** Read at once; put back, with the reason returned, if Foundry refuses. */
    suspend fun markRead(item: FoundryNotification, tab: NotificationTab): ApiError? =
        if (item.read) null else mark(tab, NotificationsApi.markRead(listOf(item.id))) { it.id == item.id }

    suspend fun markAllRead(tab: NotificationTab): ApiError? = mark(tab, NotificationsApi.markAllRead(tab)) { true }

    private suspend fun mark(tab: NotificationTab, request: Endpoint<*>, matches: (FoundryNotification) -> Boolean): ApiError? {
        val list = lists[tab]
        val items = list?.valueOrNull ?: return null
        val before = counts
        val cleared = items.count { !it.read && matches(it) }
        lists[tab] = Loadable.Ready(items.map { if (matches(it)) it.copy(read = true) else it })
        val byTab = counts.byTab + (tab.key to maxOf(0, counts[tab] - cleared))
        counts = UnreadCounts(byTab[NotificationTab.FOR_YOU.key] ?: 0, byTab)
        return try {
            api.send(request)
            onRead(items.filter { !it.read && matches(it) }.map { it.id })
            refreshCounts()
            null
        } catch (error: ApiError) {
            lists[tab] = list
            counts = before
            error
        }
    }

    fun clear() { lists.clear(); counts = UnreadCounts(0, emptyMap()) }
}
