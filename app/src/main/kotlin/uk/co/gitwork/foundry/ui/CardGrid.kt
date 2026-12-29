package uk.co.gitwork.foundry.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** The reader has made text large enough that things side by side have to stack. */
val isLargeText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.3f

/**
 * Cards two to a row, or four on a wide screen, a row's cards the same height; one to a row in large
 * text. A short last row stretches, so there's never a hole. A cell can't hold anything
 * that measures itself late (a lazy list, `BoxWithConstraints`).
 */
@Composable
fun CardGrid(count: Int, modifier: Modifier = Modifier, cell: @Composable (index: Int, modifier: Modifier) -> Unit) {
    val large = isLargeText
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = PageMargin)) {
        val perRow = (if (maxWidth >= 600.dp) 4 else 2) / if (large) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var start = 0
            tileRows(count, perRow).forEach { inRow ->
                val first = start
                start += inRow
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    repeat(inRow) { cell(first + it, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

/** Spread evenly: five in fours is three and two, not four and one. */
fun tileRows(count: Int, perRow: Int): List<Int> {
    if (count == 0) return emptyList()
    val rows = (count + perRow - 1) / perRow
    return List(rows) { count / rows + if (it < count % rows) 1 else 0 }
}
