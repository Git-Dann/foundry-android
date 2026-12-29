package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.model.WikiUpdateDraft
import uk.co.gitwork.foundry.core.model.WikiUpdates
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.core.text.Markdown
import uk.co.gitwork.foundry.core.text.preview
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.linkedText
import uk.co.gitwork.foundry.ui.shareText

/** Where things stand now, then week by week: the update sent that week, and what happened. */
@Composable
fun UpdatesPage(model: WikiModel) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var writing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(model) { model.loadUpdates() }
    DetailPage("Updates", navigator::back, floatingActionButton = { if (model.rights.manages) AddButton("Write update", Icons.Rounded.Edit) { writing = true } }) { padding ->
        LoadableContent(model.updates, { scope.launch { model.loadUpdates() } }, Modifier.padding(padding)) { updates ->
            val rows = remember(updates) { updates.rows() }
            val nothing = updates.weeks.isEmpty() && updates.published.isEmpty() && updates.state.isEmpty
            WikiList(
                padding, { model.loadUpdates() }, model.rights.manages,
                empty = if (nothing) "No updates yet" to "Weekly updates and what happened each week appear here." else null,
            ) {
                standing(updates.state, if (model.isClient) "you" else model.name)
                rows.forEach { row ->
                    when (row) {
                        is UpdatesRow.Quiet -> {
                            item("quiet-gap:${row.starts.first()}") { Spacer(Modifier.size(24.dp)) }
                            item("quiet:${row.starts.first()}") {
                                GroupRow("${row.starts.size} quiet weeks", supporting = "Weeks of ${weekDay(row.starts.last())} to ${weekDay(row.starts.first())}: nothing finished, released or raised.")
                            }
                        }
                        is UpdatesRow.Week -> week(row) { navigator.open(WikiPageRoute(model.slug, WikiSectionId.UPDATES, it)) }
                    }
                }
                if (updates.failed.isNotEmpty()) item("failed") {
                    val missing = updates.failed.let { if (it.size < 2) it.joinToString("") else it.dropLast(1).joinToString(", ") + " and " + it.last() }
                    GroupNote("Couldn\u2019t read $missing just now, so this may be missing some of it.")
                }
            }
        }
    }
    if (writing) UpdateForm(model, null) { writing = false }
}

private fun LazyListScope.standing(state: WikiUpdates.State, client: String) {
    state.nextRelease?.let { release ->
        item("release") {
            TextCard(Modifier.semantics(mergeDescendants = true) {}) {
                RingRow(release.done.toFloat() / release.total.coerceAtLeast(1), size = 96.dp) {
                    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                    Text("Next release", color = quiet)
                    Text(release.label, style = MaterialTheme.typography.titleLargeEmphasized)
                    Text(listOfNotNull("${release.done} of ${release.total} done", release.endDate?.let { "due ${utcDay(it)}" }).joinToString(", "), color = quiet)
                }
            }
        }
    }
    val waiting = state.waitingOnClient.take(5)
    if (waiting.isNotEmpty()) header("Waiting on $client")
    group(waiting, { "waiting:${it.id}" }) { item, position ->
        GroupRow(
            position = position,
            supporting = { StatusLine(item.since?.let { "Waiting since ${day(it)}" }, FoundryTheme.severity.warning, item.need, lines = 4) },
        ) { Text(item.title) }
    }
    tasks("In progress", state.inProgress.take(6))
    tasks("Up next", state.upNext.take(5))
}

private fun LazyListScope.tasks(title: String, tasks: List<WikiUpdates.OpenTask>) {
    if (tasks.isEmpty()) return
    header(title)
    group(tasks, { "$title:${it.id}" }) { task, position ->
        val due = task.dueDate?.let { dueWords(it) }
        val words: (@Composable () -> Unit)? = if (due == null && task.group.isNullOrBlank()) null else {
            { StatusLine(due?.first, if (due?.second == true) FoundryTheme.severity.danger else Color.Unspecified, task.group) }
        }
        GroupRow(position = position, supporting = words) { Text(task.title) }
    }
}

private fun LazyListScope.week(row: UpdatesRow.Week, open: (String) -> Unit) {
    val items = row.week?.items.orEmpty()
    val label = row.week?.label
    item("week:${row.start}") {
        Column {
            SectionHeader(if (label.isNullOrBlank()) "Week of ${weekDay(row.start)}" else if (label.startsWith("Week of")) label else "$label, ${weekDay(row.start)}")
            if (items.isNotEmpty() && !row.week?.summary.isNullOrBlank()) Text(
                row.week.summary.orEmpty(), Modifier.padding(horizontal = PageMargin + 4.dp).padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    row.update?.let { update ->
        item("update:${update.id}") {
            GroupRow(
                update.subject, position = RowPosition(0, items.size + 1), overline = "Weekly update",
                supporting = Markdown.preview(update.body),
            ) { open(update.weekStart) }
        }
    }
    val before = if (row.update == null) 0 else 1
    if (items.isEmpty() && row.update == null) item("nothing:${row.start}") { GroupRow("A quiet week", supporting = "Nothing finished, released or raised.") }
    group(items, { "${row.start}:${it.id}" }) { item, position -> HappenedRow(item, RowPosition(position.index + before, items.size + before)) }
}

/** What kind of thing happened, what, and the day. */
@Composable
private fun HappenedRow(item: WikiUpdates.Item, position: RowPosition) {
    val kind = Kind.of(item.kind)
    val severity = FoundryTheme.severity
    // Colour only where it means something: an outage, a blocker, a release out of the door.
    val colour = when (kind) {
        Kind.INCIDENT -> severity.danger
        Kind.BLOCKED -> severity.warning
        Kind.SHIPPED -> severity.success
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val label = kind?.label ?: item.kind.replaceFirstChar(Char::uppercase)
    GroupRow(
        item.title, position = position, titleLines = 3,
        supporting = listOfNotNull(label, item.group, item.detail).filter { it.isNotBlank() }.joinToString(" \u00B7 "),
        leading = { Icon(kind?.icon ?: Icons.Rounded.CheckCircle, null, tint = colour) },
        trailing = item.at?.let { { RowValue(weekday(it)) } },
    )
}

private enum class Kind(val label: String, val icon: ImageVector) {
    DONE("Done", Icons.Rounded.CheckCircle),
    STARTED("Started", Icons.Rounded.PlayCircle),
    SHIPPED("Released", Icons.Rounded.RocketLaunch),
    REQUEST("Request", Icons.Rounded.Inbox),
    MEETING("Meeting", Icons.Rounded.Forum),
    INCIDENT("Outage", Icons.Rounded.Warning),
    DOCUMENT("Document", Icons.AutoMirrored.Rounded.Article),
    BLOCKED("Blocked", Icons.Rounded.Block);

    companion object { fun of(value: String) = entries.firstOrNull { it.name == value.uppercase() } }
}

/** "14 Dec", from the Monday the server names a week by. */
private fun weekDay(start: String): String = runCatching { Dates.short(LocalDate.parse(start.take(10))) }.getOrDefault(start)

/** A weekly update as it was sent. */
@Composable
fun UpdatePage(model: WikiModel, week: String) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(model) { if (model.updates.valueOrNull == null) model.loadUpdates() }
    DetailPage("Week of ${weekDay(week)}", navigator::back, actions = {
        val update = model.updates.valueOrNull?.published?.firstOrNull { it.weekStart == week } ?: return@DetailPage
        OverflowMenu(buildList {
            add(MenuAction("Share", Icons.Rounded.Share) { shareText(context, "${update.subject}\n\n${update.body}", update.subject) })
            if (model.rights.manages) {
                add(MenuAction("Edit", Icons.Rounded.Edit) { editing = true })
                add(MenuAction("Take off the wiki", Icons.Rounded.VisibilityOff, destructive = true) { removing = true })
            }
        })
    }) { padding ->
        LoadableContent(model.updates, { scope.launch { model.loadUpdates() } }, Modifier.padding(padding)) { updates ->
            val update = updates.published.firstOrNull { it.weekStart == week }
                ?: return@LoadableContent EmptyState("This isn\u2019t here any more.", modifier = Modifier.padding(padding))
            SelectionContainer(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) {
                Column(Modifier.padding(horizontal = PageMargin + 8.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
                    Text(update.subject, style = MaterialTheme.typography.headlineSmallEmphasized)
                    Text(
                        listOfNotNull(update.publishedAt?.let { "Sent ${Dates.weekdayDay(localDate(it))}" }, update.publishedBy).filter { it.isNotBlank() }.joinToString(" \u00B7 "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(linkedText(update.body), style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (editing) UpdateForm(model, update) { editing = false }
            if (removing) ConfirmDialog("Take this update off ${model.name}\u2019s wiki?", confirm = "Take off", onDismiss = { removing = false }) {
                removing = false
                scope.launch { failure = model.unpublish(update.id); if (failure == null) navigator.back() }
            }
        }
    }
    failure?.let { MessageDialog("Couldn\u2019t take it off", it) { failure = null } }
}

/** This week's or last week's update, from Foundry's own draft or from nothing. A week has one: publishing again replaces it. */
@Composable
private fun UpdateForm(model: WikiModel, editing: WikiUpdates.Published?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val weeks = remember { listOf(WikiUpdateDraft.week(Instant.now()), WikiUpdateDraft.week(Instant.now(), 1)) }
    var week by rememberSaveable { mutableStateOf(editing?.weekStart ?: weeks[0]) }
    var subject by rememberSaveable { mutableStateOf(editing?.subject.orEmpty()) }
    var body by rememberSaveable { mutableStateOf(editing?.body.orEmpty()) }
    var drafting by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val draft = WikiUpdateDraft(week, subject.trim(), body)
    FormScreen(
        if (editing == null) "Write update" else "Edit update", "Publish", onDismiss,
        edited = subject != editing?.subject.orEmpty() || body != editing?.body.orEmpty(),
        canSave = draft.problem == null && !drafting, onSave = { model.publish(draft) },
    ) {
        if (editing == null) {
            var replacing by remember { mutableStateOf(false) }
            val write: () -> Unit = {
                    drafting = true
                    scope.launch {
                        try {
                            val made = model.draftUpdate(lastWeek = week == weeks[1])
                            subject = made.subject
                            body = made.body
                        } catch (refused: ApiError) { failure = refused.message } finally { drafting = false }
                    }
            }
            ChoiceRow("Week", week, weeks, { if (it == weeks[0]) "This week" else "Last week" }, RowPosition(0, 2)) { week = it }
            GroupRow(
                "Draft it from what happened", position = RowPosition(1, 2), enabled = !drafting,
                trailing = if (drafting) { { LoadingIndicator(Modifier.size(24.dp)) } } else null,
            ) { if (subject.isBlank() && body.isBlank()) write() else replacing = true }
            if (replacing) ConfirmDialog("Replace what you\u2019ve written?", "The draft takes the place of your subject and update.", "Replace", onDismiss = { replacing = false }) { replacing = false; write() }
            if (model.updates.valueOrNull?.published.orEmpty().any { it.weekStart == week }) GroupNote("This week already has an update. Publishing replaces it.")
        }
        TextFieldRow("Subject", subject, { subject = it }, singleLine = false)
        TextFieldRow("Update", body, { body = it }, singleLine = false, minLines = 8)
        val problem = draft.problem.takeIf { subject.isNotEmpty() && body.isNotEmpty() }
        GroupNote(problem ?: "Publishes to ${model.name}\u2019s wiki. It isn\u2019t emailed.")
    }
    failure?.let { MessageDialog("Couldn\u2019t write a draft", it) { failure = null } }
}
