package uk.co.gitwork.foundry.work.tasks

import uk.co.gitwork.foundry.ui.LocalSnackbar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskBoard
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.AvatarStack
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.Face
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.MenuAction

/** A card on the board, with the menu a long press opens. */
@Composable
fun BoardCard(task: ClientTask, model: BoardModel, menuOpen: Boolean, onMenu: (Boolean) -> Unit, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    var moving by remember { mutableStateOf(false) }
    val snackbar = LocalSnackbar.current
    Box(modifier.fillMaxWidth()) {
        // The board follows the finger itself; a screen reader's long press comes here.
        BoardCardFace(task, Modifier.fillMaxWidth().semantics { onLongClick("More options") { onMenu(true); true } }, onClick = onOpen)
        val me = model.me
        val mine = task.assignees.any { it.id == me?.id }
        ActionMenu(menuOpen, { onMenu(false) }, listOfNotNull(
            MenuAction("Open", run = onOpen),
            MenuAction("Move to\u2026") { moving = true },
            me?.let { MenuAction(if (mine) "Unassign me" else "Assign to me", group = 1) { model.toggle(it, task) } },
            MenuAction("Archive", group = 1) { model.archive(task, snackbar) },
        ))
        val lanes = TaskBoard.lanes(model.columns)
        ChoiceMenu(moving, { moving = false }, lanes.firstOrNull { it.id == model.laneId(task) }, lanes, { it.label }) {
            if (it.id != model.laneId(task)) model.move(task.id, it.id, beforeId = null)
        }
    }
}

/** The card itself: what it is, who has it, when it's due, whether the client can see it. */
@Composable
fun BoardCardFace(task: ClientTask, modifier: Modifier = Modifier, lifted: Boolean = false, onClick: () -> Unit = {}) {
    val app = LocalApp.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Card(
        onClick, modifier, shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = FoundryTheme.card, contentColor = MaterialTheme.colorScheme.onSurface),
        elevation = CardDefaults.cardElevation(if (lifted) 8.dp else 0.dp),
    ) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
                // A late date is already in red, so what's merely slow stays quiet beside it.
                task.concern?.let {
                    Text(it.text, style = MaterialTheme.typography.labelLarge, color = if (task.isOverdue() && !it.isSerious) quiet else it.colour)
                }
            }
            val due = task.dueOn
            val isPublic = task.itemType != null
            if (due != null || isPublic || task.assignees.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    // With large text the two don't always fit side by side.
                    FlowRow(Modifier.weight(1f), Arrangement.spacedBy(12.dp), Arrangement.spacedBy(4.dp)) {
                        if (due != null) {
                            Text(
                                Dates.day(due), Modifier.semantics { contentDescription = "Due ${Dates.day(due)}" },
                                style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                color = if (task.isOverdue()) FoundryTheme.severity.danger else quiet,
                            )
                        }
                        if (isPublic) PublicMark()
                    }
                    AvatarStack(
                        task.assignees.map { Face(it.name, app.api.absoluteUrl(it.avatarUrl)) },
                        Modifier.semantics { contentDescription = "Assigned to ${task.assignees.joinToString { it.name }}" }, size = 28.dp, max = 3,
                    )
                }
            }
        }
    }
}

/** The client sees this one on their own board. */
@Composable
fun PublicMark(modifier: Modifier = Modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Icon(Icons.Rounded.Visibility, null, Modifier.size(16.dp), tint = quiet)
        Text("Public", style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1)
    }
}
