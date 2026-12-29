package uk.co.gitwork.foundry.search

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.SearchHit
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.header

/** What the search page shows under its field: recent searches, then results in groups. */
@Composable
fun SearchResultsList(model: SearchModel, onClient: (ClientSummary) -> Unit, onHit: (SearchHit) -> Unit) {
    when {
        model.query == null && model.recents.isEmpty() ->
            EmptyState("Search Foundry", "Find a client, a task, a request, a meeting or a person.")
        model.query == null -> LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            header("Recent", action = "Clear", onAction = model::clearRecents)
            items(model.recents) { recent ->
                Row(recent, leading = { Icon(Icons.Rounded.History, null) }) { model.text.setTextAndPlaceCursorAtEnd(recent) }
            }
        }
        model.isEmpty && model.isSearching -> LoadingState()
        model.isEmpty && model.failed -> EmptyState("Couldn\u2019t search", "Check your connection, then try again.")
        // Not the same as there being nothing: part of it was never looked in.
        model.isEmpty && model.missed != null -> EmptyState("Couldn\u2019t search everything", "${model.missed} Nothing was found in the rest.")
        model.isEmpty -> EmptyState("Nothing found", "Try a different word, or fewer of them.")
        else -> Results(model, onClient, onHit)
    }
}

@Composable
private fun Results(model: SearchModel, onClient: (ClientSummary) -> Unit, onHit: (SearchHit) -> Unit) {
    val app = LocalApp.current
    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        if (model.clients.isNotEmpty()) {
            header("Clients")
            items(model.clients, key = { "client:${it.id}" }) { client ->
                Row(client.name, leading = { ClientMark(client.name, app.api.absoluteUrl(client.logoUrl), client.brandColour, size = 40.dp) }) { onClient(client) }
            }
        }
        SearchModel.groups.forEach { group ->
            val hits = model.results?.visible(group).orEmpty()
            if (hits.isEmpty()) return@forEach
            header(group.title)
            items(hits, key = { "$group:${it.id}" }) { hit -> Row(hit.title, hit.hint.ifEmpty { null }) { onHit(hit) } }
        }
        model.missed?.let { item { GroupNote(it) } }
    }
}

@Composable
private fun Row(title: String, detail: String? = null, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) = ListItem(
    onClick = onClick,
    leadingContent = leading,
    supportingContent = detail?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier,
) { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
