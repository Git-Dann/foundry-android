package uk.co.gitwork.foundry.dispatch

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.DispatchActionEdits
import uk.co.gitwork.foundry.core.model.DispatchActionPreview
import uk.co.gitwork.foundry.core.model.DispatchActionPreview.Assignee
import uk.co.gitwork.foundry.core.model.DispatchActionPreview.Style
import uk.co.gitwork.foundry.core.model.DispatchActionPreview.Warning
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.DateRow
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import java.time.LocalDate

/**
 * Everything the card leaves out, filled in and yours to change before it happens. Closing only
 * closes the form: the proposal stays on its card.
 */
@Composable
internal fun ReviewForm(preview: DispatchActionPreview, onDismiss: () -> Unit, onConfirm: suspend (DispatchActionEdits?) -> String?) {
    // Kept when Android puts the app away and brings it back.
    val tasks = rememberSaveable(saver = listSaver(
        save = { list -> list.flatMap { listOf(it.title, it.isMine.toString(), it.due?.toString()) } },
        restore = { kept ->
            preview.items.map(::TaskDraft).onEachIndexed { i, task ->
                task.title = kept[i * 3].orEmpty(); task.isMine = kept[i * 3 + 1].toBoolean(); task.due = kept[i * 3 + 2]?.let(LocalDate::parse)
            }
        },
    )) { preview.items.map(::TaskDraft) }
    val update = rememberSaveable(saver = listSaver(
        save = { listOf(it.title, it.status, it.due?.toString()) },
        restore = { (title, status, due) -> UpdateDraft(preview.fields).also { it.title = title; it.status = status; it.due = due?.let(LocalDate::parse) } },
    )) { UpdateDraft(preview.fields) }
    val edits = if (preview.style == Style.CREATE) edits(tasks) else update.edits()
    FormScreen(
        preview.kind, preview.confirmTitle, onDismiss, edited = edits != null,
        canSave = if (preview.style == Style.CREATE) tasks.all { isTitle(it.title) } else update.title?.let(::isTitle) != false,
        onSave = { onConfirm(edits) },
    ) {
        if (Warning.CLIENT_VISIBLE in preview.warnings) {
            Text(
                "Public: your client will see this", Modifier.padding(horizontal = PageMargin + 4.dp, vertical = 8.dp),
                FoundryTheme.severity.warning, style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (preview.style == Style.CREATE) {
            tasks.forEachIndexed { index, task ->
                if (tasks.size > 1) SectionHeader("Task ${index + 1}")
                TaskFields(task)
            }
        } else UpdateFields(update)
    }
}

@Composable
private fun TaskFields(task: TaskDraft) {
    TitleField(task.title) { task.title = it }
    SwitchRow("Assign to me", task.isMine, RowPosition(0, 2)) { task.isMine = it }
    DateRow("Due date", task.due, RowPosition(1, 2), onClear = { task.due = null }) { task.due = it }
    task.item.suggested?.let { GroupNote("Dispatch suggested $it.") }
    task.item.estimate?.let { GroupNote("Estimated at $it.") }
}

/** Foundry takes 200 characters. */
private fun isTitle(text: String) = text.isNotBlank() && text.trim().length <= 200

@Composable
private fun TitleField(title: String, onChange: (String) -> Unit) {
    val isLong = title.trim().length > 200
    TextFieldRow("Title", title, onChange, supporting = if (isLong) "A title can be up to 200 characters." else null, isError = isLong, singleLine = false)
}

@Composable
private fun UpdateFields(update: UpdateDraft) {
    update.title?.let { title -> TitleField(title) { update.title = it } }
    val rows = listOfNotNull(update.status, update.due).size + update.others.size
    var at = 0
    update.status?.let { status ->
        ChoiceRow("Status", status, (TaskStatus.entries.map { it.name } + status).distinct(), TaskStatus::label, RowPosition(at++, rows)) { update.status = it }
    }
    update.due?.let { due -> DateRow("Due date", due, RowPosition(at++, rows)) { update.due = it } }
    update.others.forEach { GroupRow(it.label.ifEmpty { "Change" }, position = RowPosition(at++, rows), supporting = it.value) }
    if (update.isCut) GroupNote("Only the start of long text is shown. All of it is saved unless you change it here.")
}

/** One of the new tasks, as it stands in the form. */
internal class TaskDraft(val item: DispatchActionPreview.Item) {
    var title by mutableStateOf(item.title)
    var isMine by mutableStateOf(item.assignee == Assignee.YOU)
    var due by mutableStateOf(item.dueDate)

    fun edit() = DispatchActionEdits.TaskEdit(
        title = title.trim().takeIf { it != item.title },
        dueDate = change(from = item.dueDate, to = due),
        assignToMe = isMine.takeIf { it != (item.assignee == Assignee.YOU) },
    )
}

/** One entry per task, in the order they came, or null when nothing was changed. */
internal fun edits(tasks: List<TaskDraft>): DispatchActionEdits? {
    val changes = tasks.map { it.edit() }
    return if (changes.all { it == DispatchActionEdits.TaskEdit() }) null else DispatchActionEdits(tasks = changes)
}

/** The fields of a task Dispatch would change. The ones that can't be edited here are only shown. */
internal class UpdateDraft(fields: List<DispatchActionPreview.Field>) {
    private val wasTitle = fields.firstOrNull { it.key == "title" }?.raw
    // The board has no column of its own for UI Done here.
    private val wasStatus = fields.firstOrNull { it.key == "status" }?.raw?.let { TaskStatus.of(it)?.name ?: it }
    private val wasDue = fields.firstOrNull { it.key == "dueDate" }?.date
    val others = fields.filterNot { it.key == "title" || it.key == "status" || (it.key == "dueDate" && it.date != null) }
    val isCut = fields.any { it.isCut }
    var title by mutableStateOf(wasTitle)
    var status by mutableStateOf(wasStatus)
    var due by mutableStateOf(wasDue)

    fun edits(): DispatchActionEdits? = DispatchActionEdits(
        title = title?.trim().takeIf { it != wasTitle }, status = status.takeIf { it != wasStatus }, dueDate = change(from = wasDue, to = due),
    ).takeUnless { it.isEmpty }
}

private fun change(from: LocalDate?, to: LocalDate?): FieldChange<String>? = if (from == to) null else FieldChange(to?.toString())
