package uk.co.gitwork.foundry.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.text.looselyContains
import uk.co.gitwork.foundry.session.LocalApp

/**
 * Picks one of your clients by its logo and name. [first] is a choice above them that isn't a client
 * ("Whole company", "None").
 */
@Composable
fun ClientPickerSheet(
    title: String,
    selected: String?,
    onDismiss: () -> Unit,
    first: String? = null,
    onFirst: () -> Unit = {},
    onPick: (ClientSummary) -> Unit,
) = FoundrySheet(onDismiss, title) { close ->
    ClientChoices(selected, first, { onFirst(); close() }) { onPick(it); close() }
}

/** The same choices on their own, for a page that starts with them. [selected] is a client's slug. */
@Composable
fun ClientChoices(selected: String?, first: String?, onFirst: () -> Unit, onPick: (ClientSummary) -> Unit) {
    val app = LocalApp.current
    var search by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { if (app.clientBook.clients == null) app.clientBook.refresh() }
    val all = app.clientBook.menu
    val shown = if (search.isBlank()) all else all.filter { it.name.looselyContains(search.trim()) }
    Column(Modifier.fillMaxWidth()) {
        if (all.size > 8) TextFieldRow("Find a client", search, { search = it })
        if (first != null && search.isBlank()) {
            Choice(first, isSelected = selected == null, { CompanyMark(40.dp) }, onFirst)
        }
        shown.forEach { client ->
            Choice(
                client.name, isSelected = client.slug == selected,
                { ClientMark(client.name, app.api.absoluteUrl(client.logoUrl), client.brandColour, size = 40.dp) },
            ) { onPick(client) }
        }
        if (shown.isEmpty() && app.clientBook.clients != null) GroupNote(if (search.isBlank()) "You have no clients yet." else "No client matches \u201C${search.trim()}\u201D.")
    }
}

/** Everything rather than one client: drawn in the same shape, so it lines up with the logos. */
@Composable
fun CompanyMark(size: Dp) {
    Surface(Modifier.size(size), clientShape, MaterialTheme.colorScheme.secondaryContainer) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Apartment, null, Modifier.size(size * 0.56f)) }
    }
}

@Composable
private fun Choice(name: String, isSelected: Boolean, mark: @Composable () -> Unit, onClick: () -> Unit) = ListItem(
    onClick = onClick,
    modifier = Modifier.padding(horizontal = 8.dp).semantics { selected = isSelected },
    leadingContent = mark,
    trailingContent = if (isSelected) { { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) } } else null,
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
) { Text(name) }
