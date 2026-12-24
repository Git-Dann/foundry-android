package uk.co.gitwork.foundry.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * One figure and the way to what's behind it. [value] is null while it loads; [urgent] turns the
 * number red; [progress] (0 to 1) adds a ring for a figure that's part of a whole.
 */
class Tile(val title: String, val value: String?, val urgent: Boolean = false, val progress: Float? = null, val onClick: () -> Unit)

/** Tiles two to a row, or four on a wide screen. */
@Composable
fun Tiles(tiles: List<Tile>, modifier: Modifier = Modifier) = CardGrid(tiles.size, modifier, stacks = false) { index, cell -> TileCard(tiles[index], cell) }

/** The reader has made text large enough that things side by side have to stack. */
val isLargeText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.3f

/**
 * Cards two to a row, or four on a wide screen, a row's cards the same height; one to a row in large
 * text if it [stacks]. A short last row stretches, so there's never a hole. A cell can't hold anything
 * that measures itself late (a lazy list, `BoxWithConstraints`).
 */
@Composable
fun CardGrid(count: Int, modifier: Modifier = Modifier, stacks: Boolean = true, cell: @Composable (index: Int, modifier: Modifier) -> Unit) {
    val large = stacks && isLargeText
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

@Composable
private fun TileCard(tile: Tile, modifier: Modifier) {
    Card(
        tile.onClick, modifier.semantics(mergeDescendants = true) { contentDescription = "${tile.title}, ${tile.value ?: "loading"}" },
        shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = FoundryTheme.card),
    ) {
        Row(Modifier.padding(16.dp).clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                AnimatedContent(tile.value) { value ->
                    if (value == null) LoadingIndicator(Modifier.size(44.dp))
                    else Text(value, style = FoundryTheme.figure, color = if (tile.urgent) FoundryTheme.severity.danger else MaterialTheme.colorScheme.onSurface, maxLines = 1)
                }
                Text(tile.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (tile.progress != null) CircularWavyProgressIndicator({ tile.progress }, Modifier.size(44.dp))
        }
    }
}
