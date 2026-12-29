package uk.co.gitwork.foundry.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** What a swipe across a row does. The same thing is always in the row's long-press menu too. */
class SwipeAction(val label: String, val icon: ImageVector, val destructive: Boolean = false, val run: () -> Unit)

/**
 * A row you can swipe, as Gmail's are: [start] by swiping right, [end] by swiping left. The row comes
 * back to where it was; if the action takes it off the list, the list closes up behind it.
 */
@Composable
fun SwipeRow(position: RowPosition, start: SwipeAction? = null, end: SwipeAction? = null, modifier: Modifier = Modifier, row: @Composable () -> Unit) {
    if (start == null && end == null) return row()
    // Not `rememberSwipeToDismissBoxState`: that one is saved, so a row put back in its list (Undo, or
    // Foundry refusing) would come back already swiped and do it again, for ever.
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, threshold) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    // One and the same for the row's whole life: the box calls a new `onDismiss` again for a swipe it has
    // already reported, so a page redrawing as the row slid back sent the same thing more than once.
    val actions by rememberUpdatedState(start to end)
    val onDismiss = remember(state) {
        { side: SwipeToDismissBoxValue ->
            (if (side == SwipeToDismissBoxValue.StartToEnd) actions.first else actions.second)?.run?.invoke()
            scope.launch { state.reset() }
            Unit
        }
    }
    val armed = state.targetValue != SwipeToDismissBoxValue.Settled
    LaunchedEffect(armed) { if (armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    SwipeToDismissBox(
        state,
        modifier = modifier,
        enableDismissFromStartToEnd = start != null,
        enableDismissFromEndToStart = end != null,
        onDismiss = onDismiss,
        backgroundContent = {
            val fromStart = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val action = if (fromStart) start else end
            if (action != null && state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                val colours = MaterialTheme.colorScheme
                val (fill, ink) = when {
                    !armed -> colours.surfaceContainerHighest to colours.onSurfaceVariant
                    action.destructive -> colours.error to colours.onError
                    else -> colours.primary to colours.onPrimary
                }
                Row(
                    Modifier.fillMaxSize()
                        .padding(start = PageMargin, end = PageMargin, top = if (position.index > 0) ListItemDefaults.SegmentedGap else 0.dp)
                        .clip(position.shapes.shape)
                        .background(fill)
                        .padding(horizontal = 24.dp),
                    if (fromStart) Arrangement.Start else Arrangement.End, Alignment.CenterVertically,
                ) { Icon(action.icon, action.label, tint = ink) }
            }
        },
    ) { Row(Modifier.fillMaxWidth()) { row() } }
}

/** A row whose swipes are all it can do: the same actions, in words, in its long-press menu. */
@Composable
fun ActionRow(position: RowPosition, modifier: Modifier = Modifier, start: SwipeAction? = null, end: SwipeAction? = null, row: @Composable (onLongClick: (() -> Unit)?) -> Unit) {
    val actions = listOfNotNull(start, end)
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        SwipeRow(position, start, end) { row(if (actions.isEmpty()) null else ({ menu = true })) }
        ActionMenu(menu, { menu = false }, actions.map { MenuAction(it.label, it.icon, it.destructive, run = it.run) })
    }
}
