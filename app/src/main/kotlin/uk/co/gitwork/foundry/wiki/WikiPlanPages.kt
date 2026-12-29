package uk.co.gitwork.foundry.wiki

import androidx.compose.material.icons.rounded.Event
import uk.co.gitwork.foundry.core.model.WikiKeyDateDraft
import uk.co.gitwork.foundry.shell.PortalBoardRoute
import uk.co.gitwork.foundry.shell.PortalCardRoute
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDate
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.WikiCardDraft
import uk.co.gitwork.foundry.core.model.WikiPlan
import uk.co.gitwork.foundry.core.model.WikiRelease
import uk.co.gitwork.foundry.core.model.WikiReleaseDraft
import uk.co.gitwork.foundry.core.model.WikiReleaseDraft.Day
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.shell.BoardRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.ui.AddChoice
import uk.co.gitwork.foundry.ui.AddMenu
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DateRow
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header

private val WikiPlan.Stage.title get() = release?.label ?: "Not in a release"

/** Each release with the cards going into it, what's left first. The board itself is one tap away. */
@Composable
fun PlanPage(model: WikiModel) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var adding by rememberSaveable { mutableStateOf(false) }
    // A release's id, "" for a new one.
    var release by rememberSaveable { mutableStateOf<String?>(null) }
    // The same for a key date.
    var date by rememberSaveable { mutableStateOf<String?>(null) }
    var showsDone by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var showsFinished by rememberSaveable { mutableStateOf(false) }
    val writes = model.rights.plans
    val dated = model.isClient
    val plan = model.plan.valueOrNull
    // Back from a card, what changed there shows here.
    LifecycleResumeEffect(model) {
        val reading = scope.launch { model.loadPlan() }
        onPauseOrDispose { reading.cancel() }
    }
    DetailPage(
        "Plan", navigator::back,
        actions = { IconButton({ navigator.open(if (model.isClient) PortalBoardRoute else BoardRoute(model.slug, model.name)) }) { Icon(Icons.Rounded.ViewKanban, "Board") } },
        floatingActionButton = {
            if (writes && plan != null) AddMenu(listOfNotNull(
                AddChoice("New card", Icons.Rounded.Add) { adding = true }.takeIf { plan.lanes.any { it.canAdd } },
                AddChoice("New release", Icons.Rounded.RocketLaunch) { release = "" },
                AddChoice("New key date", Icons.Rounded.Event) { date = "" }.takeIf { dated },
            ))
        },
    ) { padding ->
        LoadableContent(model.plan, { scope.launch { model.loadPlan() } }, Modifier.padding(padding)) { plan ->
            val (finished, ahead) = plan.stages.partition { it.isDone }
            val today = LocalDate.now()
            val dates = plan.keyDates.filter { localDate(it.date) >= today }.sortedBy { it.date }
            WikiList(padding, { model.loadPlan() }, writes, if (plan.stages.isEmpty() && dates.isEmpty()) "Nothing planned yet" to "Releases and their cards appear here." else null) {
                if (dates.isNotEmpty()) header("Key dates")
                group(dates, { "date:${it.id}" }) { on, position ->
                    GroupRow(
                        on.title, Modifier.animateItem(), position, supporting = listOfNotNull(day(on.date), on.note?.ifBlank { null }).joinToString(" \u00B7 "),
                        leading = { DayMark(localDate(on.date)) }, onClick = if (dated) ({ date = on.id }) else null,
                    )
                }
                ahead.forEach { stage ->
                    val (done, open) = stage.cards.partition { it.status == TaskStatus.DONE }
                    val folded = stage.id !in showsDone
                    val before = if (stage.release != null) 1 else 0
                    val count = before + open.size + (if (done.isEmpty()) 0 else 1) + (if (folded) 0 else done.size)
                    header(stage.title, "stage:${stage.id}")
                    stage.release?.let { item("progress:${stage.id}") { Progress(it, stage, model.isClient, RowPosition(0, count), Modifier.animateItem(), if (writes) ({ release = it.id }) else null) } }
                    group(open, { it.id }) { card, position -> CardRow(model, card, RowPosition(before + position.index, count), Modifier.animateItem()) }
                    if (done.isNotEmpty()) item("done:${stage.id}") {
                        FoldRow("${done.size} done", !folded, RowPosition(before + open.size, count), Modifier.animateItem()) { showsDone = if (folded) showsDone + stage.id else showsDone - stage.id }
                    }
                    if (!folded) group(done, { it.id }) { card, position -> CardRow(model, card, RowPosition(before + open.size + 1 + position.index, count), Modifier.animateItem()) }
                }
                if (finished.isNotEmpty()) {
                    val count = if (showsFinished) finished.size + 1 else 1
                    header("Finished")
                    item("finished") { FoldRow(if (finished.size == 1) "1 release" else "${finished.size} releases", showsFinished, RowPosition(0, count)) { showsFinished = !showsFinished } }
                    if (showsFinished) group(finished, { "finished:${it.id}" }) { stage, position ->
                        GroupRow(stage.title, Modifier.animateItem(), RowPosition(position.index + 1, count), trailing = { RowValue("${stage.total}") }) {
                            navigator.open(WikiPageRoute(model.slug, WikiSectionId.BOARD, stage.id))
                        }
                    }
                }
            }
        }
    }
    if (adding && plan != null) CardForm(model, plan) { adding = false }
    MadeRequest(model)
    date?.let { id -> KeyDateForm(model, plan?.keyDates?.firstOrNull { it.id == id }) { date = null } }
    release?.let { id -> ReleaseForm(model, plan?.releases?.firstOrNull { it.id == id }) { release = null } }
}

/** A finished release's cards. */
@Composable
fun StagePage(model: WikiModel, id: String) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(model) { model.loadPlan() }
    val stage = model.plan.valueOrNull?.stages?.firstOrNull { it.id == id }
    if (stage == null && model.plan.valueOrNull != null) return GonePage("Plan")
    DetailPage(stage?.title ?: "Plan", LocalNavigator.current::back) { padding ->
        LoadableContent(model.plan, { scope.launch { model.loadPlan() } }, Modifier.padding(padding)) {
            WikiList(padding, { model.loadPlan() }) { group(stage?.cards.orEmpty(), { it.id }) { card, position -> CardRow(model, card, position, Modifier) } }
        }
    }
}

/** How far a release has got, and when it's due. */
@Composable
private fun Progress(release: WikiPlan.Release, stage: WikiPlan.Stage, isClient: Boolean, position: RowPosition, modifier: Modifier, onEdit: (() -> Unit)?) {
    val late = release.endDate?.let { localDate(it) < LocalDate.now() } == true
    GroupRow(
        modifier, position,
        leading = if (stage.total > 0) { { Ring(stage.done.toFloat() / stage.total) } } else null,
        supporting = {
            val due = release.endDate?.let { "Due ${day(it)}" }
            val hidden = (if (isClient) "Off the Timeline" else "Hidden from the client").takeIf { release.hidden == true }
            if (due != null || hidden != null) StatusLine(due, if (late) FoundryTheme.severity.danger else Color.Unspecified, hidden)
        },
        onClick = onEdit,
    ) { Text(if (stage.total == 0) "Nothing in it yet" else "${stage.done} of ${stage.total} done", style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun CardRow(model: WikiModel, card: WikiPlan.Card, position: RowPosition, modifier: Modifier) {
    val navigator = LocalNavigator.current
    val people = card.people.orEmpty()
    GroupRow(
        modifier, position,
        supporting = {
            if (model.isClient && card.waitsOnClient) StatusLine("Ready for you to check", MaterialTheme.colorScheme.primary)
            else StatusLine(
                card.status.label, if (card.status.isActive) MaterialTheme.colorScheme.primary else Color.Unspecified,
                people.firstOrNull()?.let { if (people.size > 1) "$it +${people.size - 1}" else it },
            )
        },
        onClick = when {
            !model.isClient -> ({ navigator.open(TaskRoute(card.id, model.slug, card.title)) })
            // One of the team's own tasks is only a title here.
            card.isClients -> ({ navigator.open(PortalCardRoute(card.id)) })
            else -> null
        },
    ) { Text(card.title, maxLines = 3, overflow = TextOverflow.Ellipsis) }
}

/** A new card on the client's plan. It starts in an early column; the board moves it on. */
@Composable
internal fun CardForm(model: WikiModel, plan: WikiPlan, lane: String? = null, onDismiss: () -> Unit) {
    val lanes = plan.lanes.filter { it.canAdd }
    val first = rememberSaveable(saver = savedForm()) { WikiCardDraft(laneKey = lane?.takeIf { key -> lanes.any { it.key == key } } ?: (lanes.firstOrNull { it.stage == TaskStatus.TODO } ?: lanes.firstOrNull())?.key ?: "TODO") }
    var draft by rememberSaveable(stateSaver = savedForm()) { mutableStateOf(first) }
    FormScreen(
        "New card", "Add", onDismiss, edited = draft != first, canSave = draft.title.isNotBlank(),
        onSave = { model.addCard(draft.copy(title = draft.title.trim(), description = draft.description?.trim()?.ifEmpty { null })) },
    ) {
        TextFieldRow("Title", draft.title, { draft = draft.copy(title = it) }, singleLine = false)
        TextFieldRow("Details", draft.description.orEmpty(), { draft = draft.copy(description = it) }, singleLine = false, minLines = 3)
        val capital = { text: String -> text.lowercase().replaceFirstChar(Char::uppercase) }
        ChoiceRow("Type", draft.itemType, listOf("feature", "bug", "feedback"), capital, RowPosition(0, 4)) { draft = draft.copy(itemType = it) }
        ChoiceRow("Release", draft.releaseId, listOf(null) + plan.releases.map { it.id }, { id -> plan.releases.firstOrNull { it.id == id }?.label ?: "None" }, RowPosition(1, 4)) { draft = draft.copy(releaseId = it) }
        ChoiceRow("Column", draft.laneKey, lanes.map { it.key }, { key -> lanes.firstOrNull { it.key == key }?.label ?: key }, RowPosition(2, 4)) { draft = draft.copy(laneKey = it) }
        ChoiceRow("Priority", draft.priority, listOf("LOW", "MEDIUM", "HIGH"), capital, RowPosition(3, 4)) { draft = draft.copy(priority = it) }
        GroupNote(when {
            !model.isClient -> "${model.name} sees this in their wiki\u2019s Plan."
            draft.itemType == "feature" -> "The team is told as soon as you add it."
            else -> "Bugs and feedback go to Requests, where the team picks them up."
        })
    }
}

/** Said once a bug or feedback added to the Plan has gone to Requests instead. */
@Composable
internal fun MadeRequest(model: WikiModel) {
    model.madeRequest?.let { title ->
        MessageDialog("Added to Requests", "\u201C$title\u201D is in Requests, where the team picks up bugs and feedback.") { model.madeRequest = null }
    }
}

/** A day on the Plan that isn't a release. */
@Composable
private fun KeyDateForm(model: WikiModel, editing: WikiPlan.KeyDate?, onDismiss: () -> Unit) {
    val was = remember { editing?.date?.let(::localDate) ?: LocalDate.now() }
    var title by rememberSaveable { mutableStateOf(editing?.title.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(editing?.note.orEmpty()) }
    var on by rememberSaveable { mutableStateOf(was) }
    var deleting by remember { mutableStateOf(false) }
    val tooLong = title.length > 120
    FormScreen(
        if (editing == null) "New key date" else "Edit key date", if (editing == null) "Add" else "Save", onDismiss,
        edited = title != editing?.title.orEmpty() || note != editing?.note.orEmpty() || on != was, canSave = title.isNotBlank() && !tooLong,
        onSave = { model.saveKeyDate(editing?.id, WikiKeyDateDraft(title.trim(), on.toString(), note.trim().ifEmpty { null })) },
    ) {
        TextFieldRow("Title", title, { title = it }, placeholder = "Launch, event, content drop", isError = tooLong, supporting = if (tooLong) "Keep it under 120 characters." else null)
        TextFieldRow("Note", note, { note = it }, placeholder = "Optional", singleLine = false)
        DateRow("Date", on, RowPosition.Only) { on = it }
        if (editing != null) TextButton({ deleting = true }, Modifier.padding(16.dp)) { Text("Delete key date", color = MaterialTheme.colorScheme.error) }
    }
    if (deleting && editing != null) ConfirmDialog("Delete this key date?", "It comes off the Plan for you and the team.", "Delete", onDismiss = { deleting = false }) {
        deleting = false
        model.now { deleteKeyDate(editing.id) }
        onDismiss()
    }
}

/** What to send for a day: nothing when it's as it was, so a phone in another time zone can't move it. */
internal fun releaseDay(now: LocalDate?, was: LocalDate?): Day = when (now) {
    was -> Day.Unchanged
    null -> Day.None
    else -> Day.On(now.toString())
}

/** A new release, or changes to one: what it's called, when it runs, and whether the client sees it. */
@Composable
private fun ReleaseForm(model: WikiModel, editing: WikiPlan.Release?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    // As the server has it. The Plan only knows its label.
    var original by rememberSaveable(stateSaver = savedForm()) { mutableStateOf<WikiRelease?>(null) }
    var version by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf<LocalDate?>(today) }
    var end by rememberSaveable { mutableStateOf<LocalDate?>(today.plusDays(28)) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val wasHidden = original?.timelineHidden ?: editing?.hidden ?: false
    val wasStart = original?.startDate?.let(::localDate)
    val wasEnd = original?.endDate?.let(::localDate)
    val ready = editing == null || original != null
    val fits = start == null || end == null || end!! >= start!!
    if (editing != null) LaunchedEffect(editing.id) {
        // Already read, so the phone was turned: reading it again would undo what's been typed.
        if (original != null) return@LaunchedEffect
        try {
            val found = model.release(editing.id)
            version = found.version; name = found.name.orEmpty()
            start = found.startDate?.let(::localDate); end = found.endDate?.let(::localDate)
            hidden = found.timelineHidden ?: editing.hidden ?: false
            original = found
        } catch (error: ApiError) { failure = error.message }
    }
    FormScreen(
        if (editing == null) "New release" else "Edit release", if (editing == null) "Add" else "Save", onDismiss,
        edited = if (editing == null) version.isNotBlank() || name.isNotBlank() else ready && (version != original?.version || name != original?.name.orEmpty() || start != wasStart || end != wasEnd || hidden != wasHidden),
        canSave = ready && fits && version.isNotBlank() && version.length <= 40 && name.length <= 120,
        onSave = {
            model.saveRelease(editing?.id, WikiReleaseDraft(
                clientId = if (editing == null) model.wiki?.clientId else null, version = version.trim(), name = name.trim(),
                start = releaseDay(start, wasStart), end = releaseDay(end, wasEnd), hidden = hidden.takeIf { it != wasHidden },
            ))
        },
    ) {
        if (!ready) { LoadingState(Modifier.padding(64.dp)); return@FormScreen }
        TextFieldRow("Version", version, { version = it }, placeholder = "1.0.0", isError = version.length > 40, supporting = if (version.length > 40) "Keep it under 40 characters." else null)
        TextFieldRow("Name", name, { name = it }, placeholder = "Optional", isError = name.length > 120, supporting = if (name.length > 120) "Keep it under 120 characters." else null)
        DateRow("Starts", start, RowPosition(0, 2), onClear = { start = null }) { start = it }
        DateRow("Ends", end, RowPosition(1, 2), onClear = { end = null }) { end = it }
        if (!fits) Text("It has to end on or after the day it starts.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        else if (start == null && end == null) GroupNote("Without dates, it shows on the Plan once it has a card.")
        if (editing != null) {
            Spacer(Modifier.height(16.dp))
            SwitchRow(if (model.isClient) "Hide from the Timeline" else "Hide from ${model.name}", hidden) { hidden = it }
            if (!model.isClient) TextButton({ deleting = true }, Modifier.padding(16.dp)) { Text("Delete release", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (deleting && editing != null) ConfirmDialog("Delete this release?", "Its cards stay on the board, in no release. This can\u2019t be undone.", "Delete", onDismiss = { deleting = false }) {
        deleting = false
        scope.launch { failure = model.deleteRelease(editing.id); if (failure == null) onDismiss() }
    }
    failure?.let { MessageDialog("That didn\u2019t work", it) { failure = null; if (!ready) onDismiss() } }
}
