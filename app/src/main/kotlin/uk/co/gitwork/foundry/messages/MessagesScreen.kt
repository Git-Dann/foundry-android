package uk.co.gitwork.foundry.messages

import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material3.Badge
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.TeamMessage
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.MessageRoute
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.SwipeRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.linkedText

/** What's been written to you. Admins can write one, so they have Sent too. */
@Composable
fun MessagesScreen() {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val model = sessionModel { MessagesModel(it.api) }
    val admin = app.me?.isAdmin == true
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var writing by rememberSaveable { mutableStateOf(false) }
    ErrorSnackbar(model.error) { model.error = null }
    DetailPage(
        "Messages", navigator::back,
        floatingActionButton = {
            if (admin) AddButton("Write message", Icons.Rounded.Edit) { writing = true }
        },
    ) { padding ->
        val sides = LocalLayoutDirection.current
        Column(Modifier.padding(top = padding.calculateTopPadding(), start = padding.calculateStartPadding(sides), end = padding.calculateEndPadding(sides))) {
            if (admin) {
                PrimaryTabRow(tab, containerColor = Color.Transparent) {
                    listOf("Inbox", "Sent").forEachIndexed { index, title ->
                        Tab(tab == index, { tab = index }, text = { Text(title) }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // Room for the last message to clear the button that floats over it.
            MessageList(model, sent = admin && tab == 1, PaddingValues(top = 12.dp, bottom = padding.calculateBottomPadding() + if (admin) 96.dp else 0.dp))
        }
    }
    if (writing) MessageForm(model) { writing = false }
}

@Composable
private fun MessageList(model: MessagesModel, sent: Boolean, padding: PaddingValues) {
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(sent) {
        val reading = scope.launch { model.load(sent) }
        onPauseOrDispose { reading.cancel() }
    }
    LoadableContent(model.box(sent), { scope.launch { model.load(sent) } }) { page ->
        Refreshable({ model.load(sent) }, Modifier.fillMaxSize()) {
            if (page.messages.isEmpty()) {
                return@Refreshable EmptyState(
                    if (sent) "Nothing sent yet" else "No messages",
                    if (sent) "Messages you send to the team show here, with who has read them." else "Messages from your team show here.",
                    icon = Icons.Rounded.MailOutline,
                )
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                group(page.messages, { it.id }) { message, position -> MessageRow(message, sent, model, position, Modifier.animateItem()) }
                if (page.nextCursor != null) item("more") {
                    LaunchedEffect(page.nextCursor) { model.loadMore(sent) }
                    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { LoadingIndicator() }
                }
            }
        }
    }
}

@Composable
private fun MessageRow(message: TeamMessage, sent: Boolean, model: MessagesModel, position: RowPosition, modifier: Modifier) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val unread = !sent && message.readAt == null
    val readIcon = if (unread) Icons.Rounded.MarkEmailRead else Icons.Rounded.MarkEmailUnread
    val readLabel = if (unread) "Mark as read" else "Mark as unread"
    val who = if (sent) "To ${message.recipients.joinToString(", ") { it.displayName }}" else message.author.displayName
    Box(modifier) {
        SwipeRow(
            position,
            start = if (sent) null else SwipeAction(readLabel, readIcon) { model.setRead(message, unread) },
            end = if (sent) SwipeAction("Delete", Icons.Rounded.Delete, destructive = true) { deleting = true } else SwipeAction("Remove", Icons.Rounded.Delete, destructive = true) { model.dismiss(message, app.snackbar) },
        ) {
            GroupRow(
                Modifier.semantics { if (!sent) stateDescription = if (unread) "Unread" else "Read" }, position,
                overline = { Text("$who \u00B7 ${Dates.ago(message.createdAt)}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supporting = { Text(message.body.replace('\n', ' '), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                leading = if (sent) null else { { Avatar(message.author.displayName, app.api.absoluteUrl("/api/avatars/${message.author.id}")) } },
                trailing = if (unread) { { Badge(containerColor = MaterialTheme.colorScheme.primary) } } else null,
                onLongClick = { menu = true }, onLongClickLabel = "More actions", onClick = { navigator.open(MessageRoute(message.id)) },
            ) { Text(message.subject, fontWeight = if (unread) FontWeight.Bold else null, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        ActionMenu(menu, { menu = false }, if (sent) listOf(MenuAction("Delete for everyone", Icons.Rounded.Delete, destructive = true) { deleting = true })
        else listOf(MenuAction(readLabel, readIcon) { model.setRead(message, unread) }, MenuAction("Remove", Icons.Rounded.Delete, destructive = true) { model.dismiss(message, app.snackbar) }))
    }
    if (deleting) DeleteForEveryone({ deleting = false }) { deleting = false; model.delete(message) }
}

@Composable
private fun DeleteForEveryone(onDismiss: () -> Unit, onDelete: () -> Unit) =
    ConfirmDialog("Delete this message?", "It goes from everyone\u2019s inbox, including people who have read it.", "Delete", onDismiss = onDismiss, onConfirm = onDelete)

/** One message in full. Opening it marks it read. */
@Composable
fun MessageScreen(id: String) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val model = sessionModel { MessagesModel(it.api) }
    var state by remember(id) { mutableStateOf<Loadable<TeamMessage>>(model.known(id)?.let { Loadable.Ready(it) } ?: Loadable.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(id, attempt) {
        try { state = Loadable.Ready(model.open(id)) } catch (error: ApiError) { if (state.valueOrNull == null) state = Loadable.Failed(error) }
    }
    val message = state.valueOrNull
    DetailPage(
        message?.subject ?: "Message", navigator::back,
        actions = {
            if (message != null) OverflowMenu(
                if (message.isAuthor) listOf(MenuAction("Delete for everyone", Icons.Rounded.Delete, destructive = true) { deleting = true })
                else listOf(
                    MenuAction("Mark as unread", Icons.Rounded.MarkEmailUnread) { model.setRead(message, false); navigator.back() },
                    MenuAction("Remove", Icons.Rounded.Delete, destructive = true) { model.dismiss(message, app.snackbar); navigator.back() },
                ),
            )
        },
    ) { padding ->
        LoadableContent(state, { state = Loadable.Loading; attempt++ }, Modifier.padding(padding)) { shown ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(bottom = 24.dp)) {
                GroupRow(
                    shown.author.displayName, supporting = Dates.dayAndTime(shown.createdAt),
                    leading = { Avatar(shown.author.displayName, app.api.absoluteUrl("/api/avatars/${shown.author.id}")) },
                )
                SelectionContainer(Modifier.padding(horizontal = PageMargin + 8.dp, vertical = 20.dp)) {
                    Text(linkedText(shown.body), style = MaterialTheme.typography.bodyLarge)
                }
                SectionHeader(if (shown.isAuthor) "Read by ${shown.readCount} of ${shown.recipients.size}" else "To")
                shown.recipients.forEachIndexed { index, person ->
                    GroupRow(
                        person.displayName, position = RowPosition(index, shown.recipients.size),
                        supporting = if (!shown.isAuthor) null else person.readAt?.let { "Read ${Dates.ago(it).replaceFirstChar(Char::lowercase)}" } ?: "Not read yet",
                        leading = { Avatar(person.displayName, app.api.absoluteUrl("/api/avatars/${person.userId}")) },
                    )
                }
            }
        }
    }
    if (deleting && message != null) DeleteForEveryone({ deleting = false }) { deleting = false; model.delete(message); navigator.back() }
}
