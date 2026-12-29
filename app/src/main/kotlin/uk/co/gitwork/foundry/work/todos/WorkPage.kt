package uk.co.gitwork.foundry.work.todos

import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.mywork.CalendarDay
import uk.co.gitwork.foundry.mywork.MyWorkDraft
import uk.co.gitwork.foundry.mywork.MyWorkItem
import uk.co.gitwork.foundry.mywork.MyWorkList
import uk.co.gitwork.foundry.mywork.MyWorkPlace
import uk.co.gitwork.foundry.mywork.MyWorkRow
import uk.co.gitwork.foundry.mywork.MyWorkRules
import uk.co.gitwork.foundry.mywork.MyWorkState
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.shell.BoardRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.TabPage
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.work.kept
import uk.co.gitwork.foundry.work.tasks.CountedLabel
import uk.co.gitwork.foundry.work.tasks.TaskForm
import uk.co.gitwork.foundry.work.tasks.TaskFormMode
import uk.co.gitwork.foundry.work.tasks.TaskNews
import uk.co.gitwork.foundry.work.tasks.TaskRow

/** The tabs across the top. A place is one of the person's own; the last two are the clients' work. */
private sealed interface WorkTab {
    val id: String

    data class Place(val place: MyWorkPlace, override val id: String) : WorkTab
    data object Calendar : WorkTab { override val id = "calendar" }
    data object Assigned : WorkTab { override val id = "assigned" }
    data object Boards : WorkTab { override val id = "boards" }
}

private fun tabs(isInternal: Boolean, hasBoards: Boolean, lists: List<MyWorkList>): List<WorkTab> = buildList {
    if (isInternal) {
        add(WorkTab.Place(MyWorkPlace.Today, "today"))
        add(WorkTab.Place(MyWorkPlace.Upcoming, "upcoming"))
        add(WorkTab.Calendar)
    }
    add(WorkTab.Assigned)
    if (hasBoards) add(WorkTab.Boards)
    if (isInternal) {
        add(WorkTab.Place(MyWorkPlace.Unsorted, "unsorted"))
        lists.forEach { add(WorkTab.Place(MyWorkPlace.InList(it.id), "list:${it.id}")) }
    }
}

/**
 * The Work tab, laid out as Google Tasks lays out its lists: a tab each, and one button that adds to
 * the one you're on.
 */
@Composable
fun WorkPage() {
    val app = LocalApp.current
    val work = rememberWork()
    val store = work.store
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val state by remember(store) { store?.state ?: MutableStateFlow(MyWorkState()) }.collectAsState()
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var day by rememberSaveable { mutableStateOf(CalendarDay.today()) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var starting by rememberSaveable(stateSaver = kept<MyWorkDraft?>()) { mutableStateOf(null) }
    var editing by rememberSaveable(stateSaver = kept<MyWorkItem?>()) { mutableStateOf(null) }
    var namingList by rememberSaveable { mutableStateOf(false) }
    var newTask by rememberSaveable { mutableStateOf(false) }

    val asBoard by remember { app.prefs.flow(Prefs.WORK_AS_BOARD, false) }.collectAsState(false)

    val tabs = tabs(app.isInternal, app.canOpenClients, state.lists)
    val tab = tabs.firstOrNull { it.id == chosen } ?: tabs.first()
    val isPersonal = tab !is WorkTab.Assigned && tab !is WorkTab.Boards

    LifecycleResumeEffect(store) {
        val loading = scope.launch { store?.load() }
        val clients = scope.launch { app.clientBook.refresh() }
        onPauseOrDispose { loading.cancel(); clients.cancel() }
    }
    LaunchedEffect(state.failure) { state.failure?.let { store?.clearFailure(); scope.launch { snackbar.showSnackbar(it) } } }
    LaunchedEffect(app.wantsNewToDo) {
        if (!app.wantsNewToDo) return@LaunchedEffect
        app.wantsNewToDo = false
        if (app.isInternal) adding = true
    }
    LaunchedEffect(app.toDoWords) {
        val words = app.toDoWords ?: return@LaunchedEffect
        app.toDoWords = null
        if (app.isInternal) starting = MyWorkDraft(words.title.ifEmpty { words.details.take(500) }, words.details.takeIf { words.title.isNotEmpty() || it.length > 500 }?.ifEmpty { null })
    }
    LaunchedEffect(app.wantsNewTask) {
        if (!app.wantsNewTask) return@LaunchedEffect
        app.wantsNewTask = false
        newTask = true
    }

    TabPage(floatingActionButton = {
        val canAdd = if (isPersonal) app.isInternal else app.clientBook.menu.isNotEmpty()
        if (canAdd) AddButton(if (isPersonal) "New to-do" else "New client task") { if (isPersonal) adding = true else newTask = true }
    }) { padding ->
        // The search bar scrolls away; the tabs stop under the clock.
        val top = maxOf(padding.calculateTopPadding(), WindowInsets.statusBars.asPaddingValues().calculateTopPadding())
        val bottom = padding.calculateBottomPadding() + 88.dp
        val sides = LocalLayoutDirection.current
        Column(Modifier.fillMaxSize().padding(top = top, start = padding.calculateStartPadding(sides), end = padding.calculateEndPadding(sides))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tabs(tabs, tab, state, app.isInternal, Modifier.weight(1f), onNewList = { namingList = true }) { chosen = it.id }
                if (tab is WorkTab.Place) IconButton({ scope.launch { app.prefs.set(Prefs.WORK_AS_BOARD, !asBoard) } }) {
                    if (asBoard) Icon(Icons.AutoMirrored.Rounded.ViewList, "Show as a list") else Icon(Icons.Rounded.ViewKanban, "Show as a board")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val holder = rememberSaveableStateHolder()
            val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            Refreshable({ store?.load(); app.clientBook.refresh() }) {
                AnimatedContent(tab, transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) }, contentKey = { it.id }, label = "tab") { tab ->
                    holder.SaveableStateProvider(tab.id) {
                        TabContent(tab, state, work, asBoard, bottom, day, { day = it }, retry = { scope.launch { store?.load() } }) { editing = it }
                    }
                }
            }
        }
    }

    if (adding) {
        QuickAddSheet(
            (tab as? WorkTab.Place)?.place, day.takeIf { tab is WorkTab.Calendar }, state.lists,
            onDismiss = { adding = false }, onDetails = { starting = it }, onAdd = { draft -> work.save { it.create(draft) } },
        )
    }
    starting?.let { ToDoForm(null, it, state.lists, work) { starting = null } }
    editing?.let { ToDoForm(it, null, state.lists, work) { editing = null } }
    if (namingList) NameList("New list", "", { namingList = false }) { name ->
        work.save { store -> store.createList(name).fold({ chosen = "list:${it.id}"; null }, { it.message }) }
    }
    if (newTask) TaskForm(TaskFormMode.New(null), { newTask = false }) { TaskNews.changed(it, from = Unit) }
}

@Composable
private fun Tabs(tabs: List<WorkTab>, selected: WorkTab, state: MyWorkState, isInternal: Boolean, modifier: Modifier, onNewList: () -> Unit, onSelect: (WorkTab) -> Unit) {
    val index = tabs.indexOfFirst { it.id == selected.id }.coerceAtLeast(0)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    PrimaryScrollableTabRow(
        index, modifier, containerColor = FoundryTheme.page, edgePadding = 4.dp, minTabWidth = 48.dp, divider = {},
    ) {
        tabs.forEach { tab ->
            val (name, count) = when (tab) {
                is WorkTab.Place -> when (val place = tab.place) {
                    MyWorkPlace.Today -> "Today"
                    MyWorkPlace.Upcoming -> "Upcoming"
                    MyWorkPlace.Unsorted -> "Unsorted"
                    is MyWorkPlace.InList -> state.list(place.id)?.name.orEmpty()
                } to state.count(tab.place)
                WorkTab.Calendar -> "Calendar" to 0
                WorkTab.Assigned -> "Assigned" to state.openTasks.size
                WorkTab.Boards -> "Boards" to 0
            }
            Tab(tab.id == selected.id, { onSelect(tab) }, text = { CountedLabel(name, count) }, unselectedContentColor = quiet)
        }
        if (isInternal) Tab(false, onNewList, text = { Text("+ New list", maxLines = 1) }, unselectedContentColor = quiet)
    }
}

@Composable
private fun TabContent(tab: WorkTab, state: MyWorkState, work: WorkModel, asBoard: Boolean, bottom: Dp, day: String, onDay: (String) -> Unit, retry: () -> Unit, onEdit: (MyWorkItem) -> Unit) {
    val navigator = LocalNavigator.current
    val snackbar = LocalSnackbar.current
    val list = rememberLazyListState()
    LaunchedEffect(navigator.reselected) { if (navigator.reselected > 0) list.animateScrollToItem(0) }
    val openTask = { task: ClientTask -> navigator.open(TaskRoute(task.id, task.client.slug, task.title)) }
    val padding = PaddingValues(top = 8.dp, bottom = bottom)

    when (val phase = state.phase) {
        MyWorkState.Phase.Loading -> if (tab != WorkTab.Boards) return LoadingState()
        is MyWorkState.Phase.Failed -> if (tab != WorkTab.Boards) {
            return EmptyState("Couldn\u2019t load your work", phase.message, action = "Try again", onAction = retry)
        }
        MyWorkState.Phase.Loaded -> {}
    }
    when (tab) {
        is WorkTab.Place -> PlaceList(tab.place, state, work, asBoard, list, padding, retry, onEdit, openTask)
        WorkTab.Calendar -> WorkCalendar(state, day, onDay, bottom) { row, position, modifier ->
            WorkRow(row, state, work, position, modifier, hidesDay = true, place = null, onEdit, openTask)
        }
        WorkTab.Assigned -> {
            val byClient = state.openTasks.groupBy { it.client }.toList().sortedBy { it.first.name.lowercase() }
            val failure = state.tasksFailure
            if (byClient.isEmpty()) {
                return if (failure == null) EmptyState("Nothing assigned", "Client tasks assigned to you show here.")
                else EmptyState("Couldn\u2019t load your client tasks", failure, action = "Try again", onAction = retry)
            }
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = bottom)) {
                if (failure != null) item(key = "failure") { TasksFailure(failure, retry) }
                byClient.forEach { (client, tasks) ->
                    header(client.name, key = "client:${client.id}", action = "Board") { navigator.open(BoardRoute(client.slug, client.name)) }
                    group(tasks.sortedWith(compareBy({ it.dueDay ?: "9999" }, { it.orderKey })), key = { it.id }) { task, position ->
                        TaskRow(task, position, showsClient = false, { openTask(task) }, { work.setStatus(task, it, snackbar) }, Modifier.animateItem())
                    }
                }
            }
        }
        WorkTab.Boards -> Boards(state, list, padding)
    }
}

/** One of the person's own places: what's open, then what's done if they ask. */
@Composable
private fun PlaceList(
    place: MyWorkPlace, state: MyWorkState, work: WorkModel, asBoard: Boolean, list: LazyListState, padding: PaddingValues, retry: () -> Unit,
    onEdit: (MyWorkItem) -> Unit, onTask: (ClientTask) -> Unit,
) {
    var showsDone by rememberSaveable { mutableStateOf(false) }
    val rows = state.rows(place)
    val today = CalendarDay.today()
    val own = (place as? MyWorkPlace.InList)?.let { state.list(it.id) }
    // Without the client tasks, "Nothing for today" may not be so.
    val failure = state.tasksFailure.takeIf { place.includesTasks }
    if (rows.open.isEmpty() && rows.done.isEmpty() && own == null && failure == null) {
        return EmptyState(when (place) {
            MyWorkPlace.Today -> "Nothing for today"
            MyWorkPlace.Upcoming -> "Nothing coming up"
            else -> "No to-dos"
        })
    }
    if (asBoard) return Column(Modifier.fillMaxSize()) {
        if (own != null) ListHeading(own, work)
        if (failure != null) TasksFailure(failure, retry)
        ToDoBoard(place, state, work, padding.calculateBottomPadding() - 88.dp, onEdit, onTask)
    }
    fun LazyListScope.rows(rows: List<MyWorkRow>, hidesDay: Boolean) = group(rows, key = { it.id }) { row, position ->
        WorkRow(row, state, work, position, Modifier.animateItem(), hidesDay, place, onEdit, onTask)
    }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = padding) {
        if (own != null) item(key = "list") { ListHeading(own, work) }
        if (failure != null) item(key = "failure") { TasksFailure(failure, retry) }
        when (place) {
            MyWorkPlace.Upcoming -> MyWorkRules.groupedByDay(rows.open).forEach { day ->
                header(CalendarDay.label(day.day), key = "day:${day.day}")
                rows(day.rows, hidesDay = true)
            }
            MyWorkPlace.Today -> {
                val (late, now) = rows.open.partition { row -> row.day.let { it != null && it < today } }
                if (late.isNotEmpty()) {
                    header("Overdue")
                    rows(late, hidesDay = false)
                    if (now.isNotEmpty()) header("Today")
                }
                rows(now, hidesDay = false)
            }
            else -> rows(rows.open, hidesDay = false)
        }
        if (rows.open.isEmpty()) item(key = "clear") {
            EmptyState(if (place == MyWorkPlace.Today && failure == null) "All done for today" else "No to-dos", modifier = Modifier.fillParentMaxHeight(0.4f))
        }
        if (rows.done.isNotEmpty()) {
            header("Completed \u00B7 ${rows.done.size}", key = "header:done", action = if (showsDone) "Hide" else "Show") { showsDone = !showsDone }
            if (showsDone) rows(rows.done, hidesDay = false)
        }
    }
}

/** Said above the to-dos, which show without them. */
@Composable
private fun TasksFailure(message: String, retry: () -> Unit) =
    GroupRow("Couldn\u2019t load your client tasks", Modifier.padding(bottom = 8.dp), supporting = message, trailing = { TextButton(retry) { Text("Try again") } })

@Composable
private fun WorkRow(
    row: MyWorkRow, state: MyWorkState, work: WorkModel, position: RowPosition, modifier: Modifier, hidesDay: Boolean, place: MyWorkPlace?,
    onEdit: (MyWorkItem) -> Unit, onTask: (ClientTask) -> Unit,
) = when (row) {
    is MyWorkRow.Item -> ToDoRow(row.item, state.lists, position, work, modifier, hidesDay || row.saysToday(place), place) { onEdit(row.item) }
    is MyWorkRow.Task -> {
        val snackbar = LocalSnackbar.current
        TaskRow(row.task, position, showsClient = true, { onTask(row.task) }, { work.setStatus(row.task, it, snackbar) }, modifier, hidesDay || row.saysToday(place))
    }
}

/** "Today" under Today says nothing. */
private fun MyWorkRow.saysToday(place: MyWorkPlace?) = place == MyWorkPlace.Today && day == CalendarDay.today()

@Composable
private fun ListHeading(list: MyWorkList, work: WorkModel) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = PageMargin + 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(list.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
        OverflowMenu(listOf(
            MenuAction("Rename list") { renaming = true },
            MenuAction("Delete list", destructive = true) { deleting = true },
        ), description = "List options")
    }
    if (renaming) NameList("Rename list", list.name, { renaming = false }) { name -> work.save { it.renameList(list, name) } }
    if (deleting) ConfirmDialog("Delete ${list.name}?", "Its to-dos stay, in Unsorted.", "Delete list", onDismiss = { deleting = false }) {
        deleting = false
        work.run { it.deleteList(list) }
    }
}

@Composable
private fun NameList(title: String, start: String, onDismiss: () -> Unit, onSave: suspend (String) -> String?) {
    var name by rememberSaveable { mutableStateOf(start) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    FormScreen(title, "Save", onDismiss, edited = name.trim() != start, canSave = name.isNotBlank(), onSave = { onSave(name.trim()) }) {
        TextFieldRow("Name", name, { name = it.take(60) }, Modifier.focusRequester(focus))
    }
}

/** Every client's board, the ones you have work on first. */
@Composable
private fun Boards(state: MyWorkState, list: LazyListState, padding: PaddingValues) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val open = state.openTasks.groupingBy { it.client.id }.eachCount()
    val clients = app.clientBook.menu.sortedWith(compareBy({ if (state.tasks.any { task -> task.client.id == it.id }) 0 else 1 }, { it.name.lowercase() }))
    if (clients.isEmpty()) {
        if (app.clientBook.clients == null && app.clientBook.failure == null) return LoadingState()
        return EmptyState("No client boards", app.clientBook.failure?.message ?: "Clients you work with show here.")
    }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = padding) {
        group(clients, key = { it.id }) { client, position ->
            GroupRow(
                client.name, Modifier.animateItem(), position,
                supporting = when (val count = open[client.id] ?: 0) { 0 -> null; 1 -> "1 task for you"; else -> "$count tasks for you" },
                leading = { ClientMark(client.name, app.api.absoluteUrl(client.logoUrl), client.brandColour) },
            ) { navigator.open(BoardRoute(client.slug, client.name)) }
        }
    }
}
