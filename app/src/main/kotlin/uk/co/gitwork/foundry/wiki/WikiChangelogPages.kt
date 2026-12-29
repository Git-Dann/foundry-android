package uk.co.gitwork.foundry.wiki

import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.ClientWiki.ChangelogEntry
import uk.co.gitwork.foundry.core.model.WikiChangeDraft
import uk.co.gitwork.foundry.core.model.WikiChangeEdit
import uk.co.gitwork.foundry.core.model.WikiCourseRequests.CourseRequest
import uk.co.gitwork.foundry.core.text.looselyContains
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DateRow
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SearchPage
import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.SwipeRow
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group

/** Release notes, newest version first, one group a version. [focus] is an entry to go to, from search. */
@Composable
fun ChangelogPage(model: WikiModel, wiki: ClientWiki, focus: String?) {
    val list = rememberLazyListState()
    val writes = model.rights.writes
    val platforms = wiki.changelog.mapNotNull { it.platform?.uppercase() }.filter { it != "ALL" }.distinct()
    var platform by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<ChangelogEntry?>(null) }
    var approvingAll by remember { mutableStateOf(false) }
    val approves = model.isClient
    val pending = if (approves) wiki.changelog.filter { it.isPending } else emptyList()
    var found by rememberSaveable { mutableStateOf(focus == null) }
    val versions = wiki.changelog.versions(platform)
    LaunchedEffect(Unit) {
        if (found) return@LaunchedEffect
        found = true
        var at = if (pending.size > 1) 1 else 0
        for ((_, entries) in versions) {
            val row = entries.indexOfFirst { it.id == focus }
            // The client's own card first, then one item for each version's title.
            if (row >= 0) { list.scrollToItem(at + if (row == 0) 0 else row + 1); break }
            at += entries.size + 1
        }
    }
    DetailPage(
        "Changelog", LocalNavigator.current::back, subtitle = platform?.let(::platformName),
        actions = {
            if (platforms.size > 1) Box {
                IconButton({ choosing = true }) { Icon(Icons.Rounded.FilterList, "Filter by platform") }
                ChoiceMenu(choosing, { choosing = false }, platform, listOf(null) + platforms, { it?.let(::platformName) ?: "All platforms" }) { platform = it }
            }
        },
        floatingActionButton = { if (writes) AddButton("New entry") { adding = true } },
    ) { padding ->
        WikiList(padding, { model.load() }, writes, if (versions.isEmpty()) "No release notes" to "What changed in each version appears here." else null, list) {
            if (pending.size > 1) item("pending") {
                TextCard(Modifier.animateItem().padding(bottom = 24.dp)) {
                    Text("${pending.size} changes to approve", style = MaterialTheme.typography.titleLargeEmphasized)
                    Text("Read them below, then approve each one or all of them.", Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({ approvingAll = true }, ButtonDefaults.shapes(), Modifier.padding(top = 12.dp)) { Text("Approve all") }
                }
            }
            versions.forEach { (version, entries) ->
                item("version:$version") { VersionRow(version, entries, RowPosition(0, entries.size + 1), Modifier.animateItem().padding(top = if (version == versions.first().first) 0.dp else 24.dp)) }
                group(entries, { it.id }) { entry, position ->
                    ChangeRow(
                        entry, RowPosition(position.index + 1, entries.size + 1), Modifier.animateItem(), platform = entry.platform?.takeIf { platform == null && platforms.size > 1 }?.let(::platformName),
                        actions = if (writes) ChangeActions({ model.now { setApproved(entry.id, it) } }, { editing = entry.id }, { deleting = entry })
                        else if (approves && entry.isPending) ChangeActions({ model.now { setApproved(entry.id, it) } }) else null,
                    )
                }
            }
        }
    }
    if (adding) ChangeForm(model, wiki, null, platform ?: platforms.firstOrNull() ?: "IOS") { adding = false }
    wiki.changelog.firstOrNull { it.id == editing }?.let { ChangeForm(model, wiki, it, it.platform ?: "ALL") { editing = null } }
    if (approvingAll) ConfirmDialog("Approve all ${pending.size} changes?", "The team is told you\u2019ve approved them.", "Approve all", destructive = false, onDismiss = { approvingAll = false }) {
        approvingAll = false
        model.now { approve(pending.map { it.id }) }
    }
    deleting?.let { entry ->
        ConfirmDialog("Delete this entry?", "\u201C${entry.title}\u201D goes from ${wiki.clientName}\u2019s wiki too. This can\u2019t be undone.", "Delete", onDismiss = { deleting = null }) {
            deleting = null
            model.now { deleteChange(entry.id) }
        }
    }
}

/** One group a version, newest first; null for entries with none. One for every platform shows under each. */
internal fun List<ChangelogEntry>.versions(platform: String?): List<Pair<String?, List<ChangelogEntry>>> =
    filter { platform == null || it.platform?.uppercase() == platform || it.platform?.uppercase() == "ALL" }
        .sortedByDescending { it.date ?: Instant.MIN }.groupBy { it.version?.ifBlank { null } }.toList()

internal fun platformName(platform: String): String = when (platform.uppercase()) {
    "IOS" -> "iOS"
    "ANDROID" -> "Android"
    "FIRESTICK" -> "Fire TV"
    "WEB" -> "Web"
    "ALL" -> "All platforms"
    else -> platform.lowercase().replaceFirstChar(Char::uppercase)
}

/** The version large, then the day it came out and where. */
@Composable
private fun VersionRow(version: String?, entries: List<ChangelogEntry>, position: RowPosition, modifier: Modifier) = GroupRow(
    modifier.semantics(mergeDescendants = true) { heading() }, position,
    supporting = {
        val on = entries.mapNotNull { it.platform }.distinctBy(String::uppercase).joinToString(", ", transform = ::platformName).ifEmpty { null }
        StatusLine(null, Color.Unspecified, entries.mapNotNull { it.date }.maxOrNull()?.let(::day), on)
    },
) { Text(version ?: "Unversioned", style = FoundryTheme.figure) }

/** The client can say yes; only the team edits, deletes or takes a yes back. */
private class ChangeActions(val approve: (Boolean) -> Unit, val edit: (() -> Unit)? = null, val delete: (() -> Unit)? = null)

@Composable
private fun ChangeRow(entry: ChangelogEntry, position: RowPosition, modifier: Modifier, platform: String?, actions: ChangeActions?) {
    var menu by remember { mutableStateOf(false) }
    val approve = actions?.let {
        if (entry.isPending) SwipeAction("Approve", Icons.Rounded.Check) { it.approve(true) } else SwipeAction("Mark not approved", Icons.AutoMirrored.Rounded.Undo) { it.approve(false) }
    }
    val edit = actions?.edit?.let { SwipeAction("Edit", Icons.Rounded.Edit, run = it) }
    Box(modifier) {
        SwipeRow(position, edit, approve) {
            GroupRow(
                position = position, onLongClick = if (actions == null) null else ({ menu = true }), onLongClickLabel = "More actions",
                onClick = if (actions == null) null else actions.edit ?: { menu = true },
            ) {
                Column {
                    Text(entry.title, style = MaterialTheme.typography.titleMedium)
                    if (entry.isPending || platform != null) Box(Modifier.padding(top = 2.dp)) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                            StatusLine((if (actions != null && actions.edit == null) "Ready for you to approve" else "Awaiting approval").takeIf { entry.isPending }, FoundryTheme.severity.warning, platform)
                        }
                    }
                    if (!entry.body.isNullOrBlank()) MarkdownText(entry.body.orEmpty(), Modifier.padding(top = 8.dp))
                    if (entry.isPending && actions != null) FilledTonalButton({ actions.approve(true) }, ButtonDefaults.shapes(), Modifier.padding(top = 8.dp)) {
                        Icon(Icons.Rounded.Check, null, Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                        Text("Approve")
                    }
                    val at = entry.approvedAt
                    if (entry.approvedByName != null && at != null) Text(
                        "Approved by ${entry.approvedByName}, ${day(at)}", Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (actions != null) ActionMenu(menu, { menu = false }, listOfNotNull(
            approve?.let { MenuAction(it.label, it.icon, run = it.run) },
            actions.edit?.let { MenuAction("Edit", Icons.Rounded.Edit, run = it) },
            actions.delete?.let { MenuAction("Delete", Icons.Rounded.Delete, destructive = true, group = 1, run = it) },
        ))
    }
}

/** A release note. It waits for the client's approval unless it's already agreed. */
@Composable
private fun ChangeForm(model: WikiModel, wiki: ClientWiki, editing: ChangelogEntry?, startsOn: String, onDismiss: () -> Unit) {
    val latest = wiki.changelog.sortedByDescending { it.date ?: Instant.MIN }.firstNotNullOfOrNull { it.version?.ifBlank { null } }
    val wasReleased = remember { editing?.date?.let(::localDate) ?: LocalDate.now() }
    var title by rememberSaveable { mutableStateOf(editing?.title.orEmpty()) }
    var details by rememberSaveable { mutableStateOf(editing?.body.orEmpty()) }
    var platform by rememberSaveable { mutableStateOf(startsOn) }
    var version by rememberSaveable { mutableStateOf(editing?.version.orEmpty()) }
    var released by rememberSaveable { mutableStateOf(wasReleased) }
    var approved by rememberSaveable { mutableStateOf(false) }
    FormScreen(
        if (editing == null) "New entry" else "Edit entry", if (editing == null) "Add" else "Save", onDismiss,
        edited = title != editing?.title.orEmpty() || details != editing?.body.orEmpty() || version != editing?.version.orEmpty() || released != wasReleased,
        canSave = title.isNotBlank() && version.isNotBlank(),
        onSave = {
            if (editing == null) model.addChange(
                WikiChangeDraft(platform, version.trim(), title.trim(), details.trim().ifEmpty { null }, released.toString(), if (approved) "APPROVED" else "PENDING"),
            )
            // The date only when it was changed here, so a phone in another time zone can't move it.
            else model.editChange(editing.id, WikiChangeEdit(version.trim(), title.trim(), details.trim(), released.toString().takeIf { released != wasReleased }))
        },
    ) {
        TextFieldRow("Title", title, { title = it }, singleLine = false)
        TextFieldRow("What changed", details, { details = it }, singleLine = false, minLines = 3)
        TextFieldRow("Version", version, { version = it }, placeholder = latest ?: "1.0.0", supporting = latest?.let { "The latest version is $it." })
        val rows = if (editing == null) 3 else 1
        if (editing == null) ChoiceRow("Platform", platform, listOf("IOS", "ANDROID", "WEB", "FIRESTICK", "ALL"), ::platformName, RowPosition(0, rows)) { platform = it }
        DateRow("Released", released, RowPosition(if (editing == null) 1 else 0, rows)) { released = it }
        if (editing == null) {
            SwitchRow("Already approved", approved, RowPosition(2, rows)) { approved = it }
            GroupNote(if (approved) "It shows as approved straight away." else "${wiki.clientName} is asked to approve it in their wiki.")
        }
    }
}

// Course requests

internal enum class CourseFilter(val title: String, vararg val statuses: String) {
    ACTIVE("Active", "NEW", "REJECTED"), NEW("New", "NEW"), SENT("Sent", "SENT"), REJECTED("Rejected", "REJECTED"), ADDED("Added", "ADDED");

    fun includes(request: CourseRequest) = request.status in statuses
}

/** Search covers every status, because the question is "have we got this course already?". */
internal fun List<CourseRequest>.shown(filter: CourseFilter, words: String): List<CourseRequest> = filter {
    if (words.isEmpty()) filter.includes(it)
    else it.courseName.looselyContains(words) || it.cleanCountry.orEmpty().looselyContains(words) || it.notes.orEmpty().looselyContains(words)
}

/** The courses golfers asked for, newest first, opening on the ones still to act on. */
@Composable
fun CoursesPage(model: WikiModel) {
    val scope = rememberCoroutineScope()
    val copy = rememberCopy()
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(CourseFilter.ACTIVE) }
    LaunchedEffect(model) { model.loadCourses() }
    val all = model.courses.valueOrNull?.requests.orEmpty()
    val words = search.trim()
    val rows = remember(all, filter, words) { all.shown(filter, words) }
    val counted = if (rows.size == 1) "1 request" else "%,d requests".format(rows.size)
    SearchPage("Course, country or notes", search, { search = it }, LocalNavigator.current::back, actions = {
        OverflowMenu(listOf(MenuAction("Copy $counted", Icons.Rounded.ContentCopy, enabled = rows.isNotEmpty()) { copy("Course requests", rows.map { it.copyLine }.filter { it.isNotEmpty() }.joinToString("\n")) }))
    }) { padding ->
        LoadableContent(model.courses, { scope.launch { model.loadCourses() } }, Modifier.padding(padding)) { requests ->
            WikiList(padding, { model.loadCourses() }, empty = if (requests.requests.isEmpty()) "No course requests" to "Courses golfers ask for in the app appear here." else null) {
                if (words.isEmpty()) item("filters") {
                    ChipRow(CourseFilter.entries, filter, { "${it.title} (${"%,d".format(all.count(it::includes))})" }) { filter = it }
                }
                if (rows.isEmpty()) item("none") {
                    val fill = Modifier.fillParentMaxHeight(0.6f)
                    if (words.isEmpty()) EmptyState("No ${filter.title.lowercase()} requests", modifier = fill) else EmptyState("Nothing found", "No course request matches \u201C$words\u201D.", fill)
                }
                group(rows, { it.id }) { request, position ->
                    CourseRow(request, model.courseDemand[request.id] ?: 1, position, Modifier.animateItem(), { copy("Course", request.copyLine) }) { status -> model.now { setCourse(request.id, status) } }
                }
                if (rows.isNotEmpty()) item("count") { GroupNote(if (words.isEmpty()) counted else "$counted, in every status") }
            }
        }
    }
}

private val courseStatuses = listOf("NEW", "SENT", "ADDED", "REJECTED")
private fun courseStatus(status: String) = status.lowercase().replaceFirstChar(Char::uppercase)

@Composable
private fun courseColour(status: String): Color = when (status) {
    "NEW" -> FoundryTheme.severity.warning
    "SENT" -> MaterialTheme.colorScheme.primary
    "ADDED" -> FoundryTheme.severity.success
    "REJECTED" -> FoundryTheme.severity.danger
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun CourseRow(request: CourseRequest, demand: Int, position: RowPosition, modifier: Modifier, onCopy: () -> Unit, setStatus: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    // The step that usually comes next: New goes to the provider, Sent comes back added.
    val next = when (request.status) {
        "NEW" -> SwipeAction("Mark sent", Icons.AutoMirrored.Rounded.Send) { setStatus("SENT") }
        "SENT" -> SwipeAction("Mark added", Icons.Rounded.Check) { setStatus("ADDED") }
        else -> null
    }
    val reject = if (next == null) null else SwipeAction("Reject", Icons.Rounded.Close, destructive = true) { setStatus("REJECTED") }
    Box(modifier) {
        SwipeRow(position, reject, next) {
            GroupRow(
                position = position, onLongClick = { menu = true }, onLongClickLabel = "More actions", onClick = { menu = true },
                supporting = {
                    Column {
                        StatusLine(courseStatus(request.status), courseColour(request.status), request.cleanCountry, request.createdAt?.let(::day), if (demand > 1) "Asked for $demand times" else null)
                        request.notesPreview?.let { StatusLine(null, Color.Unspecified, it) }
                    }
                },
            ) { Text(request.courseName.trim().ifEmpty { "Untitled course" }) }
        }
        ActionMenu(menu, { menu = false }, buildList {
            courseStatuses.filter { it != request.status }.forEach { status -> add(MenuAction("Mark ${status.lowercase()}") { setStatus(status) }) }
            add(MenuAction("Copy course and country", Icons.Rounded.ContentCopy, enabled = request.copyLine.isNotEmpty(), group = 1, run = onCopy))
            request.sentAt?.let { add(MenuAction("Sent ${day(it)}", enabled = false, group = 1) {}) }
        })
    }
}
