package uk.co.gitwork.foundry.work.tasks

import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.BoardRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.pageBarColours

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
    var addingTo by rememberSaveable { mutableStateOf<String?>(null) }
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

    // Back leaves the search first, then the board.
    val endSearch = { searching = false; model.narrow(model.filter.copy(text = "")) }
    BackHandler(searching, endSearch)
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    if (searching) SearchField(model.filter.text) { model.narrow(model.filter.copy(text = it)) } else BoardTitle(route)
                },
                navigationIcon = { BackButton(if (searching) endSearch else navigator::back) },
                actions = {
                    if (searching) { if (model.filter.text.isNotEmpty()) IconButton({ model.narrow(model.filter.copy(text = "")) }) { Icon(Icons.Rounded.Close, "Clear") } }
                    else IconButton({ searching = true }) { Icon(Icons.Rounded.Search, "Search this board") }
                    OverflowMenu(listOf(
                        MenuAction("Archived tasks") { showsArchive = true },
                        MenuAction("Open on the web") { openWeb(context, "/app/portal/${route.slug}/tasks") },
                    ))
                },
                colors = pageBarColours(), scrollBehavior = scroll,
            )
        },
        floatingActionButton = {
            // The empty board has its own button.
            if (model.client != null && model.tasks.isNotEmpty()) {
                val lane = model.lanes.getOrNull(pager.currentPage)?.lane
                AddButton("New task") { addingTo = lane?.id ?: TaskStatus.BACKLOG.name }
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
                    else CardColumns(
                        model.lanes.map { CardColumn(it.lane.id, it.lane.label, it.tasks) }, { it.id }, pager, padding.calculateBottomPadding(),
                        onMove = { task, lane, before -> model.move(task.id, lane, before) }, onRefresh = { model.load(asked = true) },
                        face = { task, modifier -> BoardCardFace(task, modifier, lifted = true) },
                    ) { task, menuOpen, onMenu, modifier ->
                        BoardCard(task, model, menuOpen, onMenu, modifier) { navigator.open(TaskRoute(task.id, route.slug, task.title)) }
                    }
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
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        text, onChange, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { keyboard?.hide() },
        placeholder = { Text("Search this board", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}
