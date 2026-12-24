package uk.co.gitwork.foundry.work.tasks

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable

/** Side by side once at least two columns fit comfortably. */
private val WideBoard = 720.dp
private val WideColumn = 300.dp

/** One column of a board. */
class CardColumn<T>(val id: String, val label: String, val cards: List<T>)

/**
 * A board's columns, and the card being carried over them: one at a time on a phone, side by side on
 * a tablet. [tabs] puts the columns' names across the top; without, each stands over its own. A card
 * [canCarry] refuses stays where it is.
 */
@Composable
fun <T : Any> CardColumns(
    columns: List<CardColumn<T>>, idOf: (T) -> String, pager: PagerState, bottom: Dp,
    onMove: (card: T, column: String, beforeId: String?) -> Unit,
    onRefresh: (suspend () -> Unit)? = null, tabs: Boolean = true, canCarry: (T) -> Boolean = { true },
    face: @Composable (T, Modifier) -> Unit,
    card: @Composable (T, menuOpen: Boolean, onMenu: (Boolean) -> Unit, Modifier) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val shown by rememberUpdatedState(columns)
    val move by rememberUpdatedState(onMove)
    val drag = remember {
        BoardDrag({ id -> shown.firstNotNullOfOrNull { column -> column.cards.firstOrNull { idOf(it) == id && canCarry(it) } } }, { id -> shown.firstOrNull { it.id == id }?.cards.orEmpty().map(idOf) }, idOf)
    }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val row = rememberScrollState()
    val settle = MaterialTheme.motionScheme.fastSpatialSpec<Offset>()
    val density = LocalDensity.current

    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds().onGloballyPositioned(drag::placeBoard).pointerInput(drag) {
            carryCards(
                onPickUp = { at -> drag.pickUp(at).also { if (it) haptics.performHapticFeedback(HapticFeedbackType.LongPress) } },
                onCarry = { if (drag.carry(it, viewConfiguration.touchSlop)) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) },
                onLetGo = {
                    val held = drag.card
                    val moved = drag.hasMoved
                    scope.launch {
                        val to = drag.letGo(settle)
                        if (held != null && moved && to != null) {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            move(held, to.lane, to.beforeId)
                            // The carried card stays until the column has its own, or it would blink out between.
                            repeat(2) { withFrameNanos {} }
                        }
                        drag.clear()
                        if (held != null && !moved) menuFor = idOf(held)
                    }
                },
                onCancel = drag::clear,
            )
        },
    ) {
        val isWide = maxWidth >= WideBoard
        SideEffect { drag.onShow = { if (isWide) null else shown.getOrNull(pager.currentPage)?.id } }
        val draw: @Composable (T, Modifier) -> Unit = { one, modifier ->
            val id = idOf(one)
            card(one, menuFor == id, { open -> menuFor = if (open) id else null }, modifier)
        }
        if (isWide) {
            // They share the width when they all fit, and scroll sideways when they don't.
            val width = maxOf(WideColumn, (maxWidth - PageMargin * 2 - 12.dp * (columns.size - 1)) / columns.size.coerceAtLeast(1))
            Row(Modifier.fillMaxSize().horizontalScroll(row).padding(horizontal = PageMargin), Arrangement.spacedBy(12.dp)) {
                columns.forEach { column ->
                    Column(Modifier.width(width).fillMaxHeight()) {
                        ColumnHeading(column)
                        BoardColumn(column, idOf, drag, bottom, draw)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                if (tabs) PrimaryScrollableTabRow(
                    pager.currentPage.coerceIn(columns.indices), containerColor = FoundryTheme.page, edgePadding = 4.dp, minTabWidth = 48.dp,
                    divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
                ) {
                    columns.forEachIndexed { index, column ->
                        Tab(
                            pager.currentPage == index, { scope.launch { pager.animateScrollToPage(index) } },
                            text = { CountedLabel(column.label, column.cards.size) },
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val pages = @Composable {
                    HorizontalPager(
                        pager, Modifier.fillMaxSize(),
                        // The next column's edge shows, so it's plain there is one.
                        contentPadding = PaddingValues(start = PageMargin, end = 28.dp), pageSpacing = 8.dp,
                        beyondViewportPageCount = 1, key = { columns.getOrNull(it)?.id ?: it },
                    ) { page ->
                        columns.getOrNull(page)?.let { column ->
                            Column {
                                if (!tabs) ColumnHeading(column)
                                BoardColumn(column, idOf, drag, bottom, draw)
                            }
                        }
                    }
                }
                if (onRefresh == null) pages() else Refreshable(onRefresh) { pages() }
            }
        }

        drag.card?.let { held ->
            val width = with(density) { drag.size.width.toDp() }
            face(
                held,
                Modifier.zIndex(1f).width(width).graphicsLayer {
                    translationX = drag.corner.x
                    translationY = drag.corner.y
                    val lift = if (drag.isCarrying) 1.03f else 1f
                    scaleX = lift
                    scaleY = lift
                },
            )
        }

        val margin = with(density) { 40.dp.toPx() }
        val step = with(density) { 10.dp.toPx() }
        LaunchedEffect(drag.card != null) { if (drag.card != null) drag.scrollColumns(margin * 2, step) }
        // As soon as a column arrives, so a card let go while it's still sliding in lands there.
        LaunchedEffect(pager.currentPage) { drag.retarget() }
        val edge = drag.edge(margin)
        val wide by rememberUpdatedState(isWide)
        // Held at the edge, the board turns to the next column, and keeps turning while it stays there.
        LaunchedEffect(edge) {
            var wait = 450L
            while (edge != 0) {
                delay(wait)
                // Longer after the first, to look at the column that came.
                wait = 800
                if (wide) row.animateScrollBy(edge * with(density) { WideColumn.toPx() }) else {
                    val next = pager.currentPage + edge
                    if (next !in shown.indices) return@LaunchedEffect
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    pager.animateScrollToPage(next)
                }
                drag.retarget()
            }
        }
    }
}

@Composable
private fun ColumnHeading(column: CardColumn<*>) = Text(
    column.label + if (column.cards.isEmpty()) "" else "  ${column.cards.size}",
    Modifier.padding(horizontal = 4.dp, vertical = 12.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

@Composable
private fun <T : Any> BoardColumn(column: CardColumn<T>, idOf: (T) -> String, drag: BoardDrag<T>, bottom: Dp, card: @Composable (T, Modifier) -> Unit) {
    val list = rememberLazyListState()
    DisposableEffect(column.id, list) { onDispose { drag.forget(column.id, list) } }
    val held = drag.card?.let(idOf)
    val gap = drag.target?.takeIf { held != null && it.lane == column.id }
    val cards = if (held == null) column.cards else column.cards.filter { idOf(it) != held }
    // The gap opens where the card would land; null stands for it in the list.
    val shown: List<T?> = if (gap == null) cards else {
        val at = cards.indexOfFirst { idOf(it) == gap.beforeId }.takeIf { it >= 0 } ?: cards.size
        cards.take(at) + null + cards.drop(at)
    }
    LazyColumn(
        Modifier.fillMaxSize().onGloballyPositioned { drag.place(column.id, list, it) }, list,
        contentPadding = PaddingValues(top = 12.dp, bottom = bottom + 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (shown.isEmpty()) item(key = "none") {
            Text(
                "No cards", Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
        items(shown, key = { it?.let(idOf) ?: GAP }, contentType = { if (it == null) "gap" else "card" }) { one ->
            // A dropped card takes the gap's place at once: it was already there, under the finger.
            val moving = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
            if (one == null) Box(moving.fillMaxWidth().height(with(LocalDensity.current) { drag.size.height.toDp() })) else card(one, moving)
        }
    }
}
