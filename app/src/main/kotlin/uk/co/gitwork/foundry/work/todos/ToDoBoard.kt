package uk.co.gitwork.foundry.work.todos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskBoard
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.mywork.CalendarDay
import uk.co.gitwork.foundry.mywork.MyWorkItem
import uk.co.gitwork.foundry.mywork.MyWorkPlace
import uk.co.gitwork.foundry.mywork.MyWorkRow
import uk.co.gitwork.foundry.mywork.MyWorkState
import uk.co.gitwork.foundry.mywork.MyWorkStatus
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.work.tasks.CardColumn
import uk.co.gitwork.foundry.work.tasks.CardColumns
import uk.co.gitwork.foundry.work.tasks.isOverdue

/**
 * A place in three columns: To do, Doing and Done. The client tasks the list shows are here too, after
 * the person's own, but only to open: they're moved on their client's board.
 */
@Composable
internal fun ToDoBoard(place: MyWorkPlace, state: MyWorkState, work: WorkModel, bottom: Dp, onEdit: (MyWorkItem) -> Unit, onTask: (ClientTask) -> Unit) {
    val rows = state.rows(place)
    val byColumn = (rows.open + rows.done).groupBy { it.column }
    val columns = MyWorkStatus.entries.map { status ->
        CardColumn(status.name, status.label, byColumn[status].orEmpty().sortedWith(compareBy({ it is MyWorkRow.Task }, { it.orderKey })))
    }
    // It opens on the first with something still to do.
    val pager = rememberPagerState(if (byColumn[MyWorkStatus.TODO] == null && byColumn[MyWorkStatus.DOING] != null) 1 else 0) { columns.size }
    fun move(item: MyWorkItem, column: String, beforeId: String?) {
        val others = columns.first { it.id == column }.cards.filterIsInstance<MyWorkRow.Item>().filter { it.item.id != item.id }
        // Dropped among the client tasks is the end of the person's own.
        val at = others.indexOfFirst { it.id == beforeId }.takeIf { it >= 0 } ?: others.size
        val key = TaskBoard.orderKey(others.getOrNull(at - 1)?.orderKey, others.getOrNull(at)?.orderKey)
        work.run { it.move(item, MyWorkStatus.valueOf(column), key) }
    }
    CardColumns(
        columns, { it.id }, pager, bottom, { row, column, before -> if (row is MyWorkRow.Item) move(row.item, column, before) },
        tabs = false, canCarry = { it is MyWorkRow.Item },
        face = { row, modifier -> if (row is MyWorkRow.Item) ToDoCardFace(row.item, state, place, work, modifier, lifted = true) },
    ) { row, menuOpen, onMenu, modifier ->
        when (row) {
            is MyWorkRow.Task -> TaskCard(row.task, place, modifier.fillMaxWidth()) { onTask(row.task) }
            is MyWorkRow.Item -> Box(modifier.fillMaxWidth()) {
                val item = row.item
                // The board follows the finger itself; a screen reader's long press comes here.
                ToDoCardFace(item, state, place, work, Modifier.fillMaxWidth().semantics { onLongClick("More options") { onMenu(true); true } }) { onEdit(item) }
                ToDoMenu(item, state.lists, work, menuOpen, { onMenu(false) }, onColumn = { move(item, it.name, beforeId = null) }) { onEdit(item) }
            }
        }
    }
}

/** A client task that's been started, whatever its own board calls it, is Doing here. */
private val MyWorkRow.column: MyWorkStatus get() = when (this) {
    is MyWorkRow.Item -> item.status
    is MyWorkRow.Task -> if (task.status == TaskStatus.BACKLOG || task.status == TaskStatus.TODO) MyWorkStatus.TODO else MyWorkStatus.DOING
}

@Composable
private fun PlainCard(modifier: Modifier, lifted: Boolean = false, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) = Card(
    onClick, modifier, shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = FoundryTheme.card, contentColor = MaterialTheme.colorScheme.onSurface),
    elevation = CardDefaults.cardElevation(if (lifted) 8.dp else 0.dp),
) { Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp), content = content) }

/** Marked with its client, as in the list, so it isn't taken for one of the person's own. */
@Composable
private fun TaskCard(task: ClientTask, place: MyWorkPlace, modifier: Modifier, onClick: () -> Unit) {
    val app = LocalApp.current
    val client = app.clientBook.find(task.client.slug)
    val day = task.dueDay.takeUnless { place == MyWorkPlace.Today && it == CalendarDay.today() }
    PlainCard(modifier, onClick = onClick) {
        Box(Modifier.size(48.dp), Alignment.Center) {
            ClientMark(task.client.name, app.api.absoluteUrl(client?.logoUrl), client?.brandColour, size = 24.dp)
        }
        Column(Modifier.weight(1f).padding(vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
            Text(task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Text(buildAnnotatedString {
                append(task.client.name)
                if (day != null) {
                    append(" \u00B7 ")
                    if (task.isOverdue()) withStyle(SpanStyle(FoundryTheme.severity.danger)) { append(CalendarDay.label(day)) } else append(CalendarDay.label(day))
                }
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ToDoCardFace(
    item: MyWorkItem, state: MyWorkState, place: MyWorkPlace, work: WorkModel, modifier: Modifier = Modifier, lifted: Boolean = false, onClick: () -> Unit = {},
) {
    val snackbar = LocalSnackbar.current
    val haptics = LocalHapticFeedback.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val today = CalendarDay.today()
    val day = item.dueDate
    val isLate = !item.isDone && day != null && day < today
    val list = state.list(item.listId)?.name?.takeIf { place !is MyWorkPlace.InList }
    // "Today" under Today says nothing.
    val said = whenAndWhere(day.takeUnless { place == MyWorkPlace.Today && it == today }, item.dueTime, item.repeats, list)
    PlainCard(modifier, lifted, onClick) {
        Checkbox(item.isDone, {
            haptics.performHapticFeedback(if (item.isDone) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
            tick(item, work, snackbar)
        }, Modifier.semantics { contentDescription = item.title })
        Column(Modifier.weight(1f).padding(vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
            Text(
                item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis,
                textDecoration = if (item.isDone) TextDecoration.LineThrough else null, color = if (item.isDone) quiet else Color.Unspecified,
            )
            if (said.isNotEmpty()) Text(said, style = MaterialTheme.typography.bodyMedium, color = if (isLate) FoundryTheme.severity.danger else quiet)
        }
    }
}
