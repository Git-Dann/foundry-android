package uk.co.gitwork.foundry.work.todos

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.mywork.CalendarDay
import uk.co.gitwork.foundry.mywork.MyWorkDraft
import uk.co.gitwork.foundry.mywork.MyWorkItem
import uk.co.gitwork.foundry.mywork.MyWorkList
import uk.co.gitwork.foundry.mywork.MyWorkPatch
import uk.co.gitwork.foundry.mywork.MyWorkPlace
import uk.co.gitwork.foundry.mywork.MyWorkRepeatRule
import uk.co.gitwork.foundry.mywork.MyWorkStatus
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.SwipeRow

/** One of the person's own to-dos: tick it, swipe it, hold it, or tap to change it. */
@Composable
fun ToDoRow(
    item: MyWorkItem,
    lists: List<MyWorkList>,
    position: RowPosition,
    work: WorkModel,
    modifier: Modifier = Modifier,
    /** Said already by the heading above, so not again here. */
    hidesDay: Boolean = false,
    place: MyWorkPlace? = null,
    onOpen: () -> Unit,
) {
    val snackbar = LocalSnackbar.current
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    val today = CalendarDay.today()
    val day = item.dueDate
    val isLate = !item.isDone && day != null && day < today
    val toggle = {
        haptics.performHapticFeedback(if (item.isDone) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
        tick(item, work, snackbar)
    }

    SwipeRow(
        position,
        start = SwipeAction(if (item.isDone) "Not done" else "Done", if (item.isDone) Icons.AutoMirrored.Rounded.Undo else Icons.Rounded.Check, run = toggle),
        end = SwipeAction("Delete", Icons.Rounded.Delete, destructive = true) { delete(item, work, snackbar) },
        modifier = modifier,
    ) {
        Box {
            val list = lists.firstOrNull { it.id == item.listId }?.name?.takeIf { place !is MyWorkPlace.InList }
            val late = if (isLate) CalendarDay.label(day) else null
            val rest = whenAndWhere(if (hidesDay || isLate) null else day, item.dueTime, item.repeats, list)
            GroupRow(
                position = position,
                supporting = if (late == null && rest.isEmpty()) null else {
                    {
                        val danger = FoundryTheme.severity.danger
                        Text(buildAnnotatedString {
                            if (late != null) withStyle(SpanStyle(danger)) { append(late) }
                            if (late != null && rest.isNotEmpty()) append(" \u00B7 ")
                            append(rest)
                        })
                    }
                },
                leading = { Checkbox(item.isDone, { toggle() }, Modifier.semantics { contentDescription = item.title }) },
                onLongClick = { menu = true }, onLongClickLabel = "More options", onClick = onOpen,
            ) {
                Text(
                    item.title, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (item.isDone) TextDecoration.LineThrough else null,
                    color = if (item.isDone) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                )
            }
            ToDoMenu(item, lists, work, menu, { menu = false }, onOpen = onOpen)
        }
    }
}

/** What holding a to-do offers. On a board, [onColumn] also moves it between the columns. */
@Composable
internal fun ToDoMenu(
    item: MyWorkItem, lists: List<MyWorkList>, work: WorkModel, open: Boolean, onDismiss: () -> Unit,
    onColumn: ((MyWorkStatus) -> Unit)? = null, onOpen: () -> Unit,
) {
    val snackbar = LocalSnackbar.current
    var choosingList by remember { mutableStateOf(false) }
    var choosingColumn by remember { mutableStateOf(false) }
    val today = CalendarDay.today()
    fun due(on: String?) = work.run { it.update(item, MyWorkPatch(dueDate = FieldChange(on))) }
    ActionMenu(open, onDismiss, buildList {
        if (onColumn != null) add(MenuAction("Move to\u2026") { choosingColumn = true })
        if (!item.isDone) {
            if (item.dueDate != today) add(MenuAction("Today", group = 1) { due(today) })
            add(MenuAction("Tomorrow", group = 1) { due(CalendarDay.adding(1, today)) })
            add(MenuAction("Next week", group = 1) { due(CalendarDay.adding(7, CalendarDay.weekStart(today))) })
            if (item.dueDate != null) add(MenuAction("No date", group = 1) { due(null) })
        }
        add(MenuAction("Edit", group = 2, run = onOpen))
        if (lists.isNotEmpty()) add(MenuAction(if (onColumn == null) "Move to\u2026" else "Change list\u2026", group = 2) { choosingList = true })
        add(MenuAction("Delete", destructive = true, group = 3) { delete(item, work, snackbar) })
    })
    ChoiceMenu(choosingList, { choosingList = false }, item.listId, listOf<String?>(null) + lists.map { it.id }, { id -> lists.firstOrNull { it.id == id }?.name ?: "Unsorted" }) { id ->
        if (id != item.listId) work.run { it.update(item, MyWorkPatch(listId = FieldChange(id))) }
    }
    if (onColumn != null) ChoiceMenu(choosingColumn, { choosingColumn = false }, item.status, MyWorkStatus.entries, { it.label }) { if (it != item.status) onColumn(it) }
}

/** Ticks it off, or back on, with a way to undo. A repeating one says when it comes back instead: its next one is already made. */
internal fun tick(item: MyWorkItem, work: WorkModel, snackbar: SnackbarHostState) = work.run { store ->
    val repeats = item.repeats
    val day = item.dueDate
    val comesBack = if (item.isDone || repeats == null || day == null) null else MyWorkRepeatRule.nextOccurrence(day, repeats, CalendarDay.today())
    work.run { it.toggle(item) }
    if (item.isDone) return@run
    snackbar.currentSnackbarData?.dismiss()
    if (comesBack != null) {
        snackbar.showSnackbar("Done. Back ${CalendarDay.label(comesBack).let { if (it == "Tomorrow") "tomorrow" else "on $it" }}")
    } else if (snackbar.showSnackbar("Done", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
        store.state.value.item(item.id)?.takeIf { it.isDone }?.let { store.toggle(it) }
    }
}

/** Deletes it, and puts the same one back if they change their mind. */
internal fun delete(item: MyWorkItem, work: WorkModel, snackbar: SnackbarHostState) = work.run { store ->
    work.run { it.delete(item) }
    snackbar.currentSnackbarData?.dismiss()
    if (snackbar.showSnackbar("Deleted", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
        // A finished one goes back without its repeat, or finishing it again would make the next one twice.
        val back = store.add(MyWorkDraft(item.title, item.note, item.listId, item.dueDate, item.dueTime, item.repeats.takeIf { !item.isDone })) ?: return@run
        // Where it was in its list, and how far it had got.
        store.update(back, MyWorkPatch(status = item.status, orderKey = item.orderKey))
    }
}
