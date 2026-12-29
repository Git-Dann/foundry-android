package uk.co.gitwork.foundry.documents

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.FoundryDocument
import uk.co.gitwork.foundry.core.model.FoundryDocument.Status
import uk.co.gitwork.foundry.core.model.Me
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.DocumentRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SearchPage
import uk.co.gitwork.foundry.ui.SnackbarMessage
import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.SwipeRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Every document this person may see, newest change first. */
@Composable
internal fun DocumentsScreen() {
    val library = documentLibrary()
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var archiving by remember { mutableStateOf<FoundryDocument?>(null) }
    LaunchedEffect(library) { library.refresh() }
    SnackbarMessage(library.message) { library.message = null }

    SearchPage("Search documents", library.search, { library.search = it }, navigator::back, actions = { GroupBy(library) }) { padding ->
        LoadableContent(library.documents, { scope.launch { library.refresh() } }, Modifier.padding(padding)) {
            val groups = library.groups()
            Refreshable({ library.refresh(asked = true) }, Modifier.padding(top = padding.calculateTopPadding())) {
                LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp)) {
                    item("filters") { Filters(library) }
                    groups.forEach { group ->
                        header(group.title)
                        group(group.documents, key = { it.id }) { document, position ->
                            DocumentRow(library, document, position, Modifier.animateItem()) { archiving = document }
                        }
                    }
                    if (groups.isEmpty()) item("empty") { Box(Modifier.fillParentMaxHeight(0.7f)) { Nothing(library) } }
                }
            }
        }
    }
    archiving?.let { ArchiveDialog(it, { archiving = null }) { library.archive(it) } }
}

@Composable
private fun Nothing(library: DocumentLibrary) = when {
    library.search.isNotBlank() -> EmptyState("No results for \u201C${library.search.trim()}\u201D", "Try a title, a client or a number.")
    library.isFiltered -> EmptyState("Nothing matches", "No documents have that status and type.", action = "Clear filters", onAction = library::clearFilters)
    else -> EmptyState("No documents", "Documents made on the web show here.")
}

@Composable
private fun GroupBy(library: DocumentLibrary) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Group by ${library.grouping.label.lowercase()}") }
        ChoiceMenu(open, { open = false }, library.grouping, Grouping.entries, { it.label }) { library.grouping = it }
    }
}

@Composable
private fun Filters(library: DocumentLibrary) = LazyRow(
    contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    item { Filter("Status", library.status, library.statuses, "All but archived", { it.label }) { library.status = it } }
    item { Filter("Type", library.kind, library.kinds, "All types", { it.label }) { library.kind = it } }
}

/** One filter, named until something is picked and then saying what was. */
@Composable
private fun <T : Any> Filter(name: String, selected: T?, options: List<T>, all: String, label: (T) -> String, onSelect: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected != null, { open = true }, { Text(selected?.let(label) ?: name) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(FilterChipDefaults.IconSize)) },
        )
        ChoiceMenu(open, { open = false }, selected, listOf<T?>(null) + options, { if (it == null) all else label(it) }, onSelect)
    }
}

@Composable
private fun DocumentRow(library: DocumentLibrary, document: FoundryDocument, position: RowPosition, modifier: Modifier, onArchive: () -> Unit) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val star = starAction(library, document, app.me)
    val archive = archiveAction(library, document, app.me, onArchive)
    Box(modifier) {
        SwipeRow(
            position, start = star?.let { SwipeAction(if (document.isFavorite == true) "Remove" else "Favourite", it.icon!!, run = it.run) },
            end = archive?.let { SwipeAction(it.label, it.icon!!, run = it.run) },
        ) {
            GroupRow(
                position = position,
                supporting = {
                    Column {
                        Text(listOfNotNull(document.client, document.documentType.label).joinToString(" \u00B7 "), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(state(document))
                    }
                },
                onLongClick = { menu = true }, onLongClickLabel = "More",
                onClick = { navigator.open(DocumentRoute(document.id, document.title)) },
            ) { Text(document.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        ActionMenu(menu, { menu = false }, listOfNotNull(star, webAction(document, context), archive))
    }
}

/** "Sent · 3 hr ago", or an invoice's "Overdue · 3 hr ago", with only where it's got to in colour. */
@Composable
private fun state(document: FoundryDocument) = buildAnnotatedString {
    val payment = document.payment?.takeIf { document.status != Status.ARCHIVED }
    withStyle(SpanStyle(color = payment?.colour ?: document.status.colour)) { append(payment?.label ?: document.status.label) }
    append(" \u00B7 " + Dates.ago(document.updatedAt))
}

@Composable
internal fun ArchiveDialog(document: FoundryDocument, onDismiss: () -> Unit, onConfirm: () -> Unit) = ConfirmDialog(
    "Archive this document?",
    "\u201C${document.title}\u201D leaves the list and any link to it stops working. You can find it under Status, Archived, and bring it back as a draft.",
    "Archive", destructive = false, onDismiss = onDismiss,
) { onDismiss(); onConfirm() }

internal fun starAction(library: DocumentLibrary, document: FoundryDocument, me: Me?): MenuAction? {
    if (!me.canManageDocuments()) return null
    val starred = document.isFavorite == true
    return MenuAction(if (starred) "Remove from favourites" else "Add to favourites", if (starred) Icons.Rounded.StarOutline else Icons.Rounded.Star) {
        library.setFavourite(document, !starred)
    }
}

internal fun archiveAction(library: DocumentLibrary, document: FoundryDocument, me: Me?, onArchive: () -> Unit): MenuAction? = when {
    !me.canArchive(document) -> null
    document.status == Status.ARCHIVED -> MenuAction("Unarchive", Icons.Rounded.Unarchive) { library.unarchive(document) }
    else -> MenuAction("Archive", Icons.Rounded.Archive, run = onArchive)
}

internal fun webAction(document: FoundryDocument, context: Context) =
    MenuAction("Open on the web", Icons.AutoMirrored.Rounded.OpenInNew) { openWeb(context, document.webPath) }

internal val Status.colour: Color
    @Composable get() = when (this) {
        Status.ACCEPTED, Status.APPROVED -> FoundryTheme.severity.success
        Status.DECLINED -> FoundryTheme.severity.danger
        Status.PRODUCT_SIGN_OFF, Status.TECH_SIGN_OFF, Status.IN_REVIEW -> FoundryTheme.severity.warning
        Status.SENT -> MaterialTheme.colorScheme.primary
        Status.DRAFT, Status.ARCHIVED, Status.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }

/** "Paid", "Overdue" or "Due 10 Jan". It's due all day, on the day the invoice says. */
internal val FoundryDocument.Payment.label: String? get() {
    if (isPaid) return "Paid"
    val day = due?.let(::utcDay) ?: return null
    return if (day < LocalDate.now()) "Overdue" else "Due ${Dates.short(day)}"
}

internal val FoundryDocument.Payment.colour: Color?
    @Composable get() = when {
        isPaid -> FoundryTheme.severity.success
        due?.let { utcDay(it) < LocalDate.now() } == true -> FoundryTheme.severity.danger
        else -> null
    }

internal fun utcDay(at: Instant): LocalDate = at.atZone(ZoneOffset.UTC).toLocalDate()
