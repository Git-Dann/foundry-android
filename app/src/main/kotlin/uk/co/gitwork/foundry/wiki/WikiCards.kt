package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GolfCourse
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Support
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material.icons.rounded.ViewTimeline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.CardGrid
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.PageMargin
import kotlin.math.roundToInt

// What the wiki's pages are made of: Material's cards, in a grid or across the page. A page starts
// from what it has to show; a plain list is for many like things (course requests, endpoints).

/** One thing on a card. Read out as one, and long-pressed for the rest of what it can do. */
@Composable
fun WikiCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, more: List<MenuAction> = emptyList(), content: @Composable ColumnScope.() -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.large
    val press = when {
        onClick != null -> Modifier.combinedClickable(onLongClickLabel = "More actions".takeIf { more.isNotEmpty() }, onLongClick = if (more.isEmpty()) null else ({ menu = true }), onClick = onClick)
        else -> Modifier.semantics(mergeDescendants = true) {}
    }
    Box(modifier) {
        Card(Modifier.fillMaxSize().clip(shape).then(press), shape, CardDefaults.cardColors(containerColor = FoundryTheme.card)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), content = content)
        }
        if (more.isNotEmpty()) ActionMenu(menu, { menu = false }, more)
    }
}

/** The same card across the page. */
fun Modifier.acrossPage() = padding(horizontal = PageMargin).fillMaxWidth()

/** Cards side by side, as one item of a page. */
fun <T> LazyListScope.cards(items: List<T>, key: Any, card: @Composable (item: T, modifier: Modifier) -> Unit) {
    if (items.isNotEmpty()) item(key) { CardGrid(items.size, Modifier.animateItem()) { index, cell -> card(items[index], cell) } }
}

/** A card's title and the quieter line under it. */
@Composable
fun CardWords(title: String, under: String?, modifier: Modifier = Modifier, lines: Int = 2) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    if (!under.isNullOrBlank()) Text(under, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** How much of something is done: Material's ring, with the figure in it. Both grow with the reader's text. */
@Composable
fun Ring(share: Float, modifier: Modifier = Modifier, size: Dp = 64.dp, colour: Color = MaterialTheme.colorScheme.primary) {
    val density = LocalDensity.current
    val side = size * density.fontScale.coerceIn(1f, 1.4f)
    val stroke = with(density) { Stroke((side / 12).toPx(), cap = StrokeCap.Round) }
    Box(modifier.size(side).clearAndSetSemantics {}, Alignment.Center) {
        // Its wave stands still: this is how far something has got, not something happening now.
        // Its length grows with the ring, in Material's own proportion (15 to 48), or a big ring looks like rope.
        CircularWavyProgressIndicator({ share.coerceIn(0f, 1f) }, Modifier.fillMaxSize(), colour, stroke = stroke, trackStroke = stroke, wavelength = side * 15 / 48, waveSpeed = 0.dp)
        Text(
            "${(share * 100).roundToInt()}%", maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = with(density) { (side * 0.22f).toSp() }, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        )
    }
}

/** A ring, and beside it what it's about. */
@Composable
fun RingRow(share: Float, modifier: Modifier = Modifier, size: Dp = 64.dp, colour: Color = MaterialTheme.colorScheme.primary, words: @Composable ColumnScope.() -> Unit) =
    Row(modifier, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Ring(share, size = size, colour = colour)
        Column(Modifier.weight(1f), content = words)
    }

/** One part of a whole. */
class Share(val title: String, val count: Int, val colour: Color)

/** How something divides up: one bar in colours, and its key. Material has no bar in parts. */
@Composable
fun Shares(shares: List<Share>, modifier: Modifier = Modifier) {
    val shown = shares.filter { it.count > 0 }
    Column(modifier, Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(16.dp).clip(CircleShape).clearAndSetSemantics {}, Arrangement.spacedBy(2.dp)) {
            shown.forEach { Box(Modifier.weight(it.count.toFloat()).fillMaxHeight().background(it.colour)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            shown.forEach { Status("${it.count} ${it.title}", it.colour) }
        }
    }
}

/** A dot in the colour of how it's going, and the word for it. */
@Composable
fun Status(text: String, colour: Color, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Box(Modifier.size(8.dp).background(colour, CircleShape))
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A figure and what it counts. */
@Composable
fun FigureCard(figure: String, label: String, modifier: Modifier, colour: Color = Color.Unspecified, onClick: (() -> Unit)? = null) = WikiCard(modifier, onClick) {
    Text(figure, style = FoundryTheme.figure, color = colour)
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The line at the head of a card: a picture of what it is, then whatever sits across from it. */
@Composable
fun CardHead(modifier: Modifier = Modifier, start: @Composable () -> Unit, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.SpaceBetween, Alignment.Top) { start(); end() }

/** What tells one section from the next. */
val WikiSectionId.icon: ImageVector get() = when (this) {
    WikiSectionId.TIMELINE -> Icons.Rounded.ViewTimeline
    WikiSectionId.DELIVERY -> Icons.Rounded.LocalShipping
    WikiSectionId.ROUNDUP -> Icons.Rounded.Campaign
    WikiSectionId.UPDATES -> Icons.Rounded.Update
    WikiSectionId.MEETINGS -> Icons.Rounded.Forum
    WikiSectionId.TEAM -> Icons.Rounded.Group
    WikiSectionId.BOARD -> Icons.Rounded.ViewKanban
    WikiSectionId.INTAKE -> Icons.Rounded.Inbox
    WikiSectionId.LAUNCHPAD -> Icons.Rounded.RocketLaunch
    WikiSectionId.SUPPORT -> Icons.Rounded.Support
    WikiSectionId.COURSE_REQUESTS -> Icons.Rounded.GolfCourse
    WikiSectionId.METRICS -> Icons.Rounded.Insights
    WikiSectionId.INSIGHTS -> Icons.Rounded.PieChart
    WikiSectionId.GOLF_DATA -> Icons.Rounded.TableChart
    WikiSectionId.COMPARISONS -> Icons.AutoMirrored.Rounded.CompareArrows
    WikiSectionId.ESTIMATES -> Icons.Rounded.Straighten
    WikiSectionId.COSTS -> Icons.Rounded.Payments
    WikiSectionId.INVOICES -> Icons.AutoMirrored.Rounded.ReceiptLong
    WikiSectionId.PLATFORMS -> Icons.Rounded.Devices
    WikiSectionId.MONITORS -> Icons.Rounded.MonitorHeart
    WikiSectionId.CHANGELOG -> Icons.Rounded.Bolt
    WikiSectionId.DOCUMENTS -> Icons.Rounded.AttachFile
    WikiSectionId.DESIGN_SYSTEM -> Icons.Rounded.Palette
    WikiSectionId.PAGES -> Icons.AutoMirrored.Rounded.Article
    WikiSectionId.CODE_HANDOVER -> Icons.Rounded.Code
    WikiSectionId.DOCS -> Icons.AutoMirrored.Rounded.MenuBook
}
