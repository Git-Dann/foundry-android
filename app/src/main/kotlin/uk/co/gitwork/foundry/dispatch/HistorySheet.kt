package uk.co.gitwork.foundry.dispatch

import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.ActionRow
import uk.co.gitwork.foundry.core.model.DispatchConversationList
import uk.co.gitwork.foundry.core.api.ApiError
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.FoundrySheet

/** The chats you've had, newest first. */
@Composable
internal fun HistorySheet(onDismiss: () -> Unit) = FoundrySheet(onDismiss, "Earlier chats") { close ->
    val app = LocalApp.current
    val desk = app.dispatch
    LaunchedEffect(Unit) { desk.refreshHistory() }
    val chats = desk.history?.conversations
    var failure by remember { mutableStateOf<ApiError?>(null) }
    var deleting by remember { mutableStateOf<DispatchConversationList.Summary?>(null) }
    val scope = rememberCoroutineScope()
    if (chats == null) return@FoundrySheet LoadingState(Modifier.height(200.dp))
    if (chats.isEmpty()) GroupNote("No earlier chats yet.")
    chats.forEachIndexed { index, chat ->
        // An empty id is a chat about the whole company; a client you no longer have is just left out.
        val about = if (chat.clientId.isEmpty()) DispatchDesk.WHOLE_COMPANY else app.clientBook.clients?.firstOrNull { it.id == chat.clientId }?.name
        val position = RowPosition(index, chats.size)
        ActionRow(position, end = SwipeAction("Delete", Icons.Rounded.Delete, destructive = true) { deleting = chat }) { menu ->
            GroupRow(
                chat.title ?: "Untitled chat", position = position, supporting = listOfNotNull(about, Dates.ago(chat.updatedAt)).joinToString(" \u00B7 "),
                onLongClick = menu, onLongClickLabel = "More actions",
            ) { desk.reopen(chat.id); close() }
        }
    }
    deleting?.let { chat ->
        ConfirmDialog("Delete this chat?", "It can\u2019t be brought back.", "Delete", onDismiss = { deleting = null }) { deleting = null; scope.launch { failure = desk.delete(chat.id) } }
    }
    failure?.let { MessageDialog("Couldn\u2019t delete it", it.message) { failure = null } }
}
