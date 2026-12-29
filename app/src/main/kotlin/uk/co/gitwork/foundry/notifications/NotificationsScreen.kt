package uk.co.gitwork.foundry.notifications

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.FoundryNotification
import uk.co.gitwork.foundry.core.model.NotificationTab
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.ActionRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import java.time.ZoneId

/** The bell's list. Only For you counts towards its number; the other two are there to look through. */
@Composable
fun NotificationsScreen() {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { NotificationTab.entries.size }
    val shown = NotificationTab.entries[pager.currentPage]
    var error by remember { mutableStateOf<ApiError?>(null) }

    ErrorSnackbar(error) { error = null }
    DetailPage(
        "Notifications", navigator::back,
        actions = {
            if (app.bell.unread(shown) > 0) {
                IconButton({ app.viewModelScope.launch { error = app.bell.markAllRead(shown) } }) { Icon(Icons.Rounded.DoneAll, "Mark all as read") }
            }
        },
    ) { padding ->
        val sides = LocalLayoutDirection.current
        Column(Modifier.padding(top = padding.calculateTopPadding(), start = padding.calculateStartPadding(sides), end = padding.calculateEndPadding(sides))) {
            PrimaryTabRow(pager.currentPage, containerColor = Color.Transparent) {
                NotificationTab.entries.forEachIndexed { index, tab ->
                    Tab(
                        index == pager.currentPage, { scope.launch { pager.animateScrollToPage(index) } },
                        text = {
                            val unread = app.bell.unread(tab)
                            // Only For you is a number to work through.
                            androidx.compose.foundation.layout.Row(
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(androidx.compose.ui.unit.Dp(6f)),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                Text(tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (tab == NotificationTab.FOR_YOU && unread > 0) Badge { Text(if (unread > 99) "99+" else "$unread") }
                            }
                        },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                NotificationList(NotificationTab.entries[page], PaddingValues(bottom = padding.calculateBottomPadding())) { error = it }
            }
        }
    }
}

@Composable
private fun NotificationList(tab: NotificationTab, padding: PaddingValues, onError: (ApiError?) -> Unit) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(tab) {
        val reading = scope.launch { app.bell.load(tab) }
        onPauseOrDispose { reading.cancel() }
    }
    LoadableContent(app.bell.list(tab), { scope.launch { app.bell.load(tab) } }) { items ->
        val days = items.groupBy { it.updatedAt.atZone(ZoneId.systemDefault()).toLocalDate() }
        Refreshable({ app.bell.load(tab) }, Modifier.fillMaxSize()) {
            if (items.isEmpty()) return@Refreshable EmptyState("Nothing yet", tab.empty, icon = Icons.Rounded.NotificationsNone)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                days.forEach { (day, rows) ->
                    header(Dates.day(day), key = "day:$day")
                    group(rows, { it.id }) { item, position ->
                        // Not this page's to cancel: tapping one leaves the page before Foundry has heard.
                        val read: () -> Unit = { app.viewModelScope.launch { onError(app.bell.markRead(item, tab)) } }
                        ActionRow(position, Modifier.animateItem(), start = if (item.read) null else SwipeAction("Mark as read", Icons.Rounded.DoneAll, run = read)) { menu ->
                            NotificationRow(item, position, menu, onDone = read) {
                                read()
                                val route = item.route
                                if (route != null && route.isNative) navigator.open(route, context) else if (item.actionUrl != null) openWeb(context, item.actionUrl)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Unread is bold with a dot, as Gmail marks a message. */
@Composable
private fun NotificationRow(item: FoundryNotification, position: RowPosition, onMenu: (() -> Unit)?, onDone: () -> Unit, onOpen: () -> Unit) {
    val action = item.action?.takeIf { !item.read && it.buttons.isNotEmpty() }
    GroupRow(
        Modifier.semantics { stateDescription = if (item.read) "Read" else "Unread" }, position,
        supporting = if (item.body.isNullOrBlank() && action == null) null else { {
            Column {
                item.body?.takeIf { it.isNotBlank() }?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (action != null) NoticeButtons(item, action, onDone)
            }
        } },
        overline = { Text(Dates.time(item.updatedAt) + if (item.count > 1) " \u00B7 ${item.count} times" else "") },
        trailing = if (item.read) null else { { Box { Badge(containerColor = MaterialTheme.colorScheme.primary) } } },
        onLongClick = onMenu, onLongClickLabel = "More actions", onClick = onOpen,
    ) { Text(item.words, fontWeight = if (item.read) null else FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

private val NotificationTab.empty: String get() = when (this) {
    NotificationTab.FOR_YOU -> "Mentions, tasks given to you and anything waiting on you show here."
    NotificationTab.CLIENTS -> "What clients and the team have done shows here."
    NotificationTab.MONITORING -> "Warnings, recoveries and digests show here."
}
