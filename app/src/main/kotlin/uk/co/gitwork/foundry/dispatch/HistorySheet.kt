package uk.co.gitwork.foundry.dispatch

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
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
    desk.history?.conversations.orEmpty().forEach { chat ->
        // An empty id is a chat about the whole company; a client you no longer have is just left out.
        val about = if (chat.clientId.isEmpty()) DispatchDesk.WHOLE_COMPANY else app.clientBook.clients?.firstOrNull { it.id == chat.clientId }?.name
        ListItem(
            onClick = { desk.reopen(chat.id); close() },
            modifier = Modifier.padding(horizontal = 8.dp),
            supportingContent = { Text(listOfNotNull(about, Dates.ago(chat.updatedAt)).joinToString(" \u00B7 ")) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        ) { Text(chat.title ?: "Untitled chat", maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}
