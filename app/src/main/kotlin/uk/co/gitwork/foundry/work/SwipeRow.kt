package uk.co.gitwork.foundry.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition

/** What a swipe does. The same thing is always in the row's long-press menu. */
class SwipeAction(val label: String, val icon: ImageVector, val destructive: Boolean = false, val run: () -> Unit)

/** A row of a group that can be swiped, as Gmail's are: right for [start], left for [end]. */
@Composable
fun SwipeRow(position: RowPosition, start: SwipeAction?, end: SwipeAction?, modifier: Modifier = Modifier, row: @Composable RowScope.() -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    SwipeToDismissBox(
        state,
        backgroundContent = {
            when (state.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd -> start?.let { Behind(it, position, Arrangement.Start) }
                SwipeToDismissBoxValue.EndToStart -> end?.let { Behind(it, position, Arrangement.End) }
                SwipeToDismissBoxValue.Settled -> {}
            }
        },
        modifier = modifier,
        enableDismissFromStartToEnd = start != null,
        enableDismissFromEndToStart = end != null,
        onDismiss = { direction ->
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            (if (direction == SwipeToDismissBoxValue.StartToEnd) start else end)?.run?.invoke()
            // The row may still be here afterwards (moved to Doing, or the server said no).
            scope.launch { state.reset() }
        },
        content = row,
    )
}

@Composable
private fun Behind(action: SwipeAction, position: RowPosition, side: Arrangement.Horizontal) {
    val colours = MaterialTheme.colorScheme
    val (back: Color, ink: Color) = if (action.destructive) colours.errorContainer to colours.onErrorContainer else colours.primaryContainer to colours.onPrimaryContainer
    Row(
        Modifier.fillMaxSize()
            .padding(start = PageMargin, end = PageMargin, top = if (position.index > 0) ListItemDefaults.SegmentedGap else 0.dp)
            .clip(position.shapes.shape).background(back).padding(horizontal = 20.dp),
        Arrangement.spacedBy(12.dp, if (side == Arrangement.Start) Alignment.Start else Alignment.End), Alignment.CenterVertically,
    ) {
        Icon(action.icon, null, tint = ink)
        Text(action.label, color = ink, style = MaterialTheme.typography.labelLarge)
    }
}
