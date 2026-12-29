package uk.co.gitwork.foundry.work.todos

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearWavyProgressIndicator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.TaskUserRef
import uk.co.gitwork.foundry.mywork.CalendarDay
import uk.co.gitwork.foundry.mywork.MyWorkDraft
import uk.co.gitwork.foundry.mywork.MyWorkItem
import uk.co.gitwork.foundry.mywork.MyWorkList
import uk.co.gitwork.foundry.mywork.MyWorkPatch
import uk.co.gitwork.foundry.mywork.MyWorkRepeat
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ClientPickerSheet
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DateRow
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.TimeRow
import uk.co.gitwork.foundry.work.kept

/** A to-do, new or to change. Give [item] to change one, [start] to begin a new one with something filled in. */
@Composable
fun ToDoForm(item: MyWorkItem?, start: MyWorkDraft?, lists: List<MyWorkList>, work: WorkModel, onDismiss: () -> Unit) {
    val snackbar = LocalSnackbar.current
    val before = remember(item?.id) { item?.let { MyWorkDraft(it.title, it.note, it.listId, it.dueDate, it.dueTime, it.repeats) } ?: start ?: MyWorkDraft("") }
    var now by rememberSaveable(item?.id, stateSaver = kept<MyWorkDraft>()) { mutableStateOf(before) }
    var moving by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val title = now.title.trim()
    LaunchedEffect(Unit) { if (item == null) focus.requestFocus() }

    val titleFits = title.isNotEmpty() && title.length <= 500
    // Begun in quick add, a new one already has words in it.
    val isBegun = item == null && (title.isNotEmpty() || !now.note.isNullOrBlank())
    fun clean(draft: MyWorkDraft) = draft.copy(title = draft.title.trim(), note = draft.note?.trim()?.ifEmpty { null })
    FormScreen(
        title = if (item == null) "New to-do" else "Edit to-do", saveLabel = "Save", onDismiss = onDismiss,
        edited = isBegun || clean(now) != clean(before), canSave = titleFits,
        onSave = {
            val saved = clean(now)
            if (item == null) work.save { it.create(saved) } else changes(clean(before), saved)?.let { patch -> work.save { it.save(item, patch) } }
        },
        actions = {
            if (item != null) OverflowMenu(listOf(MenuAction("Delete to-do", destructive = true) { onDismiss(); delete(item, work, snackbar) }))
        },
    ) {
        TextFieldRow(
            "Title", now.title, { now = now.copy(title = it) }, Modifier.focusRequester(focus), singleLine = false,
            isError = title.length > 500, supporting = if (title.length > 500) "Keep the title under 500 characters." else null,
        )
        TextFieldRow("Notes", now.note.orEmpty(), { now = now.copy(note = it) }, singleLine = false, minLines = 3)
        Column(Modifier.padding(top = 12.dp)) {
            val day = now.dueDate?.let(CalendarDay::parse)
            // A time and a repeat mean nothing without a day.
            val rows = if (day == null) 1 else 3
            DateRow("Date", day, RowPosition(0, rows), "No date", onClear = { now = now.copy(dueDate = null, dueTime = null, repeats = null) }) { now = now.copy(dueDate = it.toString()) }
            if (day != null) {
                val time = now.dueTime?.let(CalendarDay::parseTime)
                TimeRow("Time", time, RowPosition(1, rows), "Any time", onClear = { now = now.copy(dueTime = null) }) {
                    now = now.copy(dueTime = "%02d:%02d".format(java.util.Locale.ROOT, it.hour, it.minute))
                }
                ChoiceRow("Repeat", now.repeats, listOf<MyWorkRepeat?>(null) + MyWorkRepeat.entries, { it?.label ?: "Never" }, RowPosition(2, rows)) { now = now.copy(repeats = it) }
            }
        }
        Column(Modifier.padding(top = 16.dp)) {
            ChoiceRow("List", now.listId, listOf<String?>(null) + lists.map { it.id }, { id -> lists.firstOrNull { it.id == id }?.name ?: "Unsorted" }) { now = now.copy(listId = it) }
        }
        if (item != null && LocalApp.current.clientBook.menu.isNotEmpty()) {
            Column(Modifier.padding(top = 16.dp)) { GroupRow("Make it a client task", enabled = titleFits) { moving = true } }
            GroupNote("Moves it to that client\u2019s board, assigned to you, where the team can see it.")
        }
    }
    // With the words as they read now: what was just typed goes with it.
    if (moving && item != null) clean(now).let { MoveToClient(item.copy(title = it.title, note = it.note, dueDate = it.dueDate), work, { moving = false }, onDismiss) }
}

/** Only what changed is sent. */
private fun changes(before: MyWorkDraft, now: MyWorkDraft): MyWorkPatch? {
    if (before == now) return null
    fun <T : Any> change(was: T?, new: T?) = if (was == new) null else FieldChange(new)
    return MyWorkPatch(
        title = now.title.takeIf { it != before.title }, note = change(before.note, now.note), listId = change(before.listId, now.listId),
        dueDate = change(before.dueDate, now.dueDate), dueTime = change(before.dueTime, now.dueTime), repeats = change(before.repeats, now.repeats),
    )
}

/** Picks the client, then asks: the team will see it from here on. */
@Composable
private fun MoveToClient(item: MyWorkItem, work: WorkModel, onDismiss: () -> Unit, onMoved: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf<TaskClientRef?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(true) }
    if (picking) {
        ClientPickerSheet("Whose board?", selected = null, onDismiss = { picking = false; if (chosen == null) onDismiss() }) {
            chosen = TaskClientRef(it.id, it.name, it.slug)
        }
    }
    // Gone as soon as it's confirmed: a second tap would make a second task. Nothing else can be pressed until it's done, either.
    var isMoving by remember { mutableStateOf(false) }
    chosen?.takeUnless { isMoving }?.let { client ->
        ConfirmDialog(
            "Move this to ${client.name}\u2019s board?", "The team will see it, with its notes. It leaves your own list.", "Move", destructive = false, onDismiss = onDismiss,
        ) {
            val me = app.user?.let { TaskUserRef(it.id, app.name, app.me?.avatarUrl) } ?: return@ConfirmDialog
            isMoving = true
            scope.launch { failure = work.save { it.makeClientTask(item, client, me) }; if (failure == null) onMoved() }
        }
    }
    if (isMoving && failure == null) AlertDialog({}, confirmButton = {}, title = { Text("Moving it") }, text = { LinearWavyProgressIndicator(Modifier.fillMaxWidth()) })
    failure?.let { MessageDialog("Couldn\u2019t move it", it, onDismiss) }
}
