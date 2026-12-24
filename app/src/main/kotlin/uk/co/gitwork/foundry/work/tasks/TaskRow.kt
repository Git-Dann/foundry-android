package uk.co.gitwork.foundry.work.tasks

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.work.SwipeAction
import uk.co.gitwork.foundry.work.SwipeRow
import java.time.LocalDate

val ClientTask.dueOn: LocalDate? get() = dueDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

fun ClientTask.isOverdue(today: LocalDate = LocalDate.now()): Boolean = status != TaskStatus.DONE && dueOn?.isBefore(today) == true

/** The one thing about a card that wants attention, or null. Blocked comes first: nothing else can move until it's cleared. */
data class TaskConcern(val text: String, val isSerious: Boolean) {
    val colour: Color @Composable get() = if (isSerious) FoundryTheme.severity.danger else FoundryTheme.severity.warning
}

val ClientTask.concern: TaskConcern?
    get() = when {
        isBlocked -> TaskConcern("Blocked", isSerious = true)
        flag != null -> TaskConcern("Flagged for follow-up", isSerious = false)
        isStuck() -> TaskConcern("${daysInProgress()} days in progress", isSerious = false)
        else -> null
    }

/**
 * One client task in a list. With [showsClient] it carries the client's logo, which is what tells it
 * from a to-do; under a client's own heading it doesn't need to.
 */
@Composable
fun TaskRow(
    task: ClientTask,
    position: RowPosition,
    showsClient: Boolean,
    onOpen: () -> Unit,
    onStatus: (TaskStatus) -> Unit,
    modifier: Modifier = Modifier,
    /** Said already by the heading above. */
    hidesDay: Boolean = false,
) {
    val app = LocalApp.current
    var menu by remember { mutableStateOf(false) }
    SwipeRow(
        position,
        start = SwipeAction("Done", Icons.Rounded.Check) { onStatus(TaskStatus.DONE) },
        end = if (task.status == TaskStatus.DOING) null else SwipeAction("Doing", Icons.Rounded.PlayArrow) { onStatus(TaskStatus.DOING) },
        modifier = modifier,
    ) {
        Box {
            GroupRow(
                position = position,
                supporting = { Text(taskLine(task, showsClient, hidesDay), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                leading = if (!showsClient) null else {
                    {
                        val client = app.clientBook.find(task.client.slug)
                        // As wide as a to-do's checkbox, so the titles of both line up.
                        ClientMark(task.client.name, app.api.absoluteUrl(client?.logoUrl), client?.brandColour, size = 24.dp)
                    }
                },
                onLongClick = { menu = true }, onLongClickLabel = "Change status",
                onClick = onOpen,
            ) { Text(task.title, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            ActionMenu(menu, { menu = false }, buildList {
                add(MenuAction("Open", run = onOpen))
                TaskStatus.entries.filter { it != task.status }.forEach { status -> add(MenuAction("Move to ${status.label}", group = 1) { onStatus(status) }) }
            })
        }
    }
}

@Composable
private fun taskLine(task: ClientTask, showsClient: Boolean, hidesDay: Boolean): AnnotatedString {
    val danger = FoundryTheme.severity.danger
    return buildAnnotatedString {
        append(if (showsClient) task.client.name else task.status.label)
        if (task.isBlocked) {
            append(" \u00B7 ")
            withStyle(SpanStyle(danger)) { append("Blocked") }
        }
        task.dueOn?.takeUnless { hidesDay }?.let { due ->
            append(" \u00B7 ")
            if (task.isOverdue()) withStyle(SpanStyle(danger)) { append(Dates.day(due)) } else append(Dates.day(due))
        }
    }
}

/** A tab's name with how many are in it. */
@Composable
fun CountedLabel(text: String, count: Int) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        buildAnnotatedString {
            append(text)
            if (count > 0) withStyle(SpanStyle(quiet, fontWeight = FontWeight.Normal)) { append("  $count") }
        },
        maxLines = 1, softWrap = false,
    )
}
