package uk.co.gitwork.foundry.work.tasks

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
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
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.BoardRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.pageBarColours

/** Side by side once at least two columns fit comfortably. */
private val WideBoard = 720.dp
private val WideColumn = 300.dp

/** A client's task board, in their colours: a column at a time on a phone, all of them on a tablet. */
@Composable
fun BoardPage(route: BoardRoute) {
    val app = LocalApp.current
    val client = app.clientBook.find(route.slug)
    ClientTheme(client?.name ?: route.name, app.api.absoluteUrl(client?.logoUrl), client?.brandColour) {
        Board(route, viewModel(key = route.slug) { BoardModel(app, route.slug) })
    }
}

@Composable
private fun Board(route: BoardRoute, model: BoardModel) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var showsArchive by remember { mutableStateOf(false) }
    var addingTo by remember { mutableStateOf<String?>(null) }
    val name = model.client?.name ?: route.name
    val opening = model.lanes.openingPage()
    val pager = rememberPagerState { model.lanes.size }
    var opened by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(model) {
        val loading = scope.launch { model.load() }
        onPauseOrDispose { loading.cancel() }
    }
    LaunchedEffect(model.failure) { model.failure?.let { model.failure = null; scope.launch { snackbar.showSnackbar(it) } } }
    // Opens on the first column with cards; and when a filter empties the one on show, turns to one that has some.
    LaunchedEffect(opening, model.filter) {
        if (model.isLoading || opening == null) return@LaunchedEffect
        if (!opened) {
            opened = true
            pager.scrollToPage(opening)
        } else if ((model.filter.isNarrowed || model.filter.text.isNotBlank()) && model.lanes.getOrNull(pager.currentPage)?.tasks.isNullOrEmpty()) {
            pager.animateScrollToPage(opening)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) SearchField(model.filter.text) { model.narrow(model.filter.copy(text = it)) } else BoardTitle(route)
                },
                navigationIcon = { BackButton(navigator::back) },
                actions = {
                    if (searching) IconButton({ searching = false; model.narrow(model.filter.copy(text = "")) }) { Icon(Icons.Rounded.Close, "Close search") }
                    else IconButton({ searching = true }) { Icon(Icons.Rounded.Search, "Search this board") }
                    OverflowMenu(listOf(
                        MenuAction("Archived tasks") { showsArchive = true },
                        MenuAction("Open in Foundry") { openWeb(context, "/app/portal/${route.slug}/tasks") },
                    ))
                },
                colors = pageBarColours(),
            )
        },
        floatingActionButton = {
            // The empty board has its own button.
            if (model.client != null && model.tasks.isNotEmpty()) {
                val lane = model.lanes.getOrNull(pager.currentPage)?.lane
                FloatingActionButton({ addingTo = lane?.id ?: TaskStatus.BACKLOG.name }) { Icon(Icons.Rounded.Add, "New task") }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = FoundryTheme.page,
    ) { padding ->
        val sides = LocalLayoutDirection.current
        Column(Modifier.fillMaxSize().padding(padding.calculateStartPadding(sides), padding.calculateTopPadding(), padding.calculateEndPadding(sides))) {
            when {
                model.isLoading -> LoadingState()
                model.loadFailure != null -> EmptyState("Couldn\u2019t load the board", model.loadFailure, action = "Try again") { scope.launch { model.load() } }
                model.tasks.isEmpty() -> EmptyState(
                    "No tasks yet", "Tasks for $name show here.", action = "New task",
                ) { addingTo = TaskStatus.BACKLOG.name }
                else -> {
                    BoardFilters(model)
                    if (opening == null) EmptyState("No matching tasks", action = "Show all tasks", onAction = model::showEverything)
                    else Columns(model, pager, padding.calculateBottomPadding()) { navigator.open(TaskRoute(it.id, route.slug, it.title)) }
                }
            }
        }
    }
    val client = model.client
    addingTo?.let { lane -> if (client != null) TaskForm(TaskFormMode.New(client, lane), { addingTo = null }) { model.changed(it) } }
    if (showsArchive) ArchivedTasks(model) { showsArchive = false }
}

/** The first column with cards that isn't the backlog, else the first with any, else none. */
private fun List<Lane>.openingPage(): Int? =
    indexOfFirst { it.lane.stage != TaskStatus.BACKLOG && it.tasks.isNotEmpty() }.takeIf { it >= 0 } ?: indexOfFirst { it.tasks.isNotEmpty() }.takeIf { it >= 0 }

@Composable
private fun BoardTitle(route: BoardRoute) {
    val app = LocalApp.current
    val client = app.clientBook.find(route.slug)
    val name = client?.name ?: route.name
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ClientMark(name, app.api.absoluteUrl(client?.logoUrl), client?.brandColour, size = 32.dp)
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SearchField(text: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        text, onChange, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
        placeholder = { Text("Search this board", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** The columns, and the card being carried over them. */
@Composable
private fun Columns(model: BoardModel, pager: PagerState, bottom: Dp, onOpen: (ClientTask) -> Unit) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val drag = remember(model) { BoardDrag({ id -> model.tasks.firstOrNull { it.id == id } }, { lane -> model.lanes.firstOrNull { it.lane.id == lane }?.tasks.orEmpty().map { it.id } }) }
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
                    val task = drag.task
                    val moved = drag.hasMoved
                    scope.launch {
                        val to = drag.letGo(settle)
                        drag.clear()
                        if (task == null) return@launch
                        if (!moved) menuFor = task.id else if (to != null) {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            model.move(task.id, to.lane, to.beforeId)
                        }
                    }
                },
                onCancel = drag::clear,
            )
        },
    ) {
        val isWide = maxWidth >= WideBoard
        SideEffect { drag.onShow = { if (isWide) null else model.lanes.getOrNull(pager.currentPage)?.lane?.id } }
        val card: @Composable (ClientTask, Modifier) -> Unit = { task, modifier ->
            BoardCard(task, model, menuFor == task.id, { menuFor = if (it) task.id else null }, modifier) { onOpen(task) }
        }
        if (isWide) {
            // They share the width when they all fit, and scroll sideways when they don't.
            val width = maxOf(WideColumn, (maxWidth - PageMargin * 2 - 12.dp * (model.lanes.size - 1)) / model.lanes.size.coerceAtLeast(1))
            Row(Modifier.fillMaxSize().horizontalScroll(row).padding(horizontal = PageMargin), Arrangement.spacedBy(12.dp)) {
                model.lanes.forEach { lane ->
                    Column(Modifier.width(width).fillMaxHeight()) {
                        Text(
                            lane.lane.label + if (lane.tasks.isEmpty()) "" else "  ${lane.tasks.size}",
                            Modifier.padding(horizontal = 4.dp, vertical = 12.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        BoardColumn(lane, drag, bottom, card)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                PrimaryScrollableTabRow(
                    pager.currentPage.coerceIn(model.lanes.indices), containerColor = FoundryTheme.page, edgePadding = 4.dp, minTabWidth = 48.dp,
                    divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
                ) {
                    model.lanes.forEachIndexed { index, lane ->
                        Tab(
                            pager.currentPage == index, { scope.launch { pager.animateScrollToPage(index) } },
                            text = { CountedLabel(lane.lane.label, lane.tasks.size) },
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Refreshable({ model.load(asked = true) }) {
                    HorizontalPager(
                        pager, Modifier.fillMaxSize(),
                        // The next column's edge shows, so it's plain there is one.
                        contentPadding = PaddingValues(start = PageMargin, end = 28.dp), pageSpacing = 8.dp,
                        beyondViewportPageCount = 1, key = { model.lanes.getOrNull(it)?.lane?.id ?: it },
                    ) { page -> model.lanes.getOrNull(page)?.let { BoardColumn(it, drag, bottom, card) } }
                }
            }
        }

        drag.task?.let { task ->
            val width = with(density) { drag.size.width.toDp() }
            BoardCardFace(
                task,
                Modifier.zIndex(1f).width(width).graphicsLayer {
                    translationX = drag.corner.x
                    translationY = drag.corner.y
                    val lift = if (drag.isCarrying) 1.03f else 1f
                    scaleX = lift
                    scaleY = lift
                },
                lifted = true,
            )
        }

        val margin = with(density) { 40.dp.toPx() }
        val step = with(density) { 10.dp.toPx() }
        LaunchedEffect(drag.task != null) { if (drag.task != null) drag.scrollColumns(margin * 2, step) }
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
                    if (next !in model.lanes.indices) return@LaunchedEffect
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    pager.animateScrollToPage(next)
                }
                drag.retarget()
            }
        }
    }
}

@Composable
private fun BoardColumn(lane: Lane, drag: BoardDrag, bottom: Dp, card: @Composable (ClientTask, Modifier) -> Unit) {
    val list = rememberLazyListState()
    DisposableEffect(lane.lane.id, list) { onDispose { drag.forget(lane.lane.id, list) } }
    val held = drag.task
    val gap = drag.target?.takeIf { held != null && it.lane == lane.lane.id }
    val cards = if (held == null) lane.tasks else lane.tasks.filter { it.id != held.id }
    // The gap opens where the card would land; null stands for it in the list.
    val shown: List<ClientTask?> = if (gap == null) cards else {
        val at = cards.indexOfFirst { it.id == gap.beforeId }.takeIf { it >= 0 } ?: cards.size
        cards.take(at) + null + cards.drop(at)
    }
    LazyColumn(
        Modifier.fillMaxSize().onGloballyPositioned { drag.place(lane.lane.id, list, it) }, list,
        contentPadding = PaddingValues(top = 12.dp, bottom = bottom + 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (shown.isEmpty()) item(key = "none") {
            Text(
                "No cards", Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
        items(shown, key = { it?.id ?: BoardDrag.GAP }, contentType = { if (it == null) "gap" else "card" }) { task ->
            // A dropped card takes the gap's place at once: it was already there, under the finger.
            val moving = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
            if (task == null) Box(moving.fillMaxWidth().height(with(LocalDensity.current) { drag.size.height.toDp() })) else card(task, moving)
        }
    }
}
