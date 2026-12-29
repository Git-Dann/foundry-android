package uk.co.gitwork.foundry.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.agenda.AgendaEventSheet
import uk.co.gitwork.foundry.agenda.AgendaModel
import uk.co.gitwork.foundry.agenda.AgendaRow
import uk.co.gitwork.foundry.agenda.rememberNow
import uk.co.gitwork.foundry.atlas.AtlasModel
import uk.co.gitwork.foundry.atlas.AtlasRow
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.core.model.HomeBlock
import uk.co.gitwork.foundry.core.model.HomeBrief
import uk.co.gitwork.foundry.core.model.HomeTask
import uk.co.gitwork.foundry.core.model.MyDay
import uk.co.gitwork.foundry.core.model.NeedsYouItem
import uk.co.gitwork.foundry.core.model.TaskAttention
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.AtlasRoute
import uk.co.gitwork.foundry.shell.BackstageRoute
import uk.co.gitwork.foundry.shell.CalendarRoute
import uk.co.gitwork.foundry.shell.DocumentsRoute
import uk.co.gitwork.foundry.shell.InProgressRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.NeedsYouRoute
import uk.co.gitwork.foundry.shell.OverdueRoute
import uk.co.gitwork.foundry.shell.PeopleRoute
import uk.co.gitwork.foundry.shell.PulseRoute
import uk.co.gitwork.foundry.shell.StandupsRoute
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.shell.TabPage
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.Tile
import uk.co.gitwork.foundry.ui.Tiles
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header

/** Your day, in the order you or your role arranged it on the web. */
@Composable
fun HomeScreen() {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val model = sessionModel { HomeModel(it) }
    val agenda = sessionModel { AgendaModel(it.api) }
    val atlas = sessionModel { AtlasModel(it.api) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val now by rememberNow()
    var opened by remember { mutableStateOf<HomeSheet?>(null) }
    var event by remember { mutableStateOf<AgendaEvent?>(null) }

    val blocks = model.blocks
    suspend fun refresh() {
        if (app.canUseAtlas) scope.launch { atlas.loadDirectory() }
        model.refresh(if (HomeBlock.CALENDAR in blocks) ({ agenda.show(LocalDate.now()); agenda.failure }) else null)
    }
    // On every return, when what they may see changes, and every two minutes while it's in front of them.
    LifecycleResumeEffect(blocks) {
        val reading = scope.launch { while (true) { refresh(); delay(120_000) } }
        onPauseOrDispose { reading.cancel() }
    }
    LaunchedEffect(navigator.reselected) { if (navigator.reselected > 0) list.animateScrollToItem(0) }
    ErrorSnackbar(model.error) { model.error = null }

    TabPage { padding ->
        if (blocks.isEmpty() && app.me != null) {
            EmptyState("Nothing on Home", "Your Home is arranged on the web, in Settings.", Modifier.padding(padding))
            return@TabPage
        }
        Refreshable({ refresh() }) {
            LazyColumn(Modifier.fillMaxSize(), list, padding) {
                item("date") {
                    val meetings = agenda.upNext(now).filter { !it.allDay }.map { HomeBrief.Meeting(it.title, it.start, it.end) }
                    HomeOpening(model, if (HomeBlock.CALENDAR in blocks) meetings else emptyList(), now) { scope.launch { refresh() } }
                }
                val atlasFollows = if (HomeBlock.TODAY in blocks) HomeBlock.TODAY else blocks.firstOrNull()
                blocks.forEach { block ->
                    when (block) {
                        HomeBlock.TODAY -> item("today") { Tiles(todayTiles(model, navigator::open), Modifier.animateItem()) }
                        HomeBlock.NEEDS_YOU -> needsYou(model, { navigator.open(NeedsYouRoute) }) { opened = it }
                        HomeBlock.DESK -> desk(model, { navigator.open(OverdueRoute) }, { navigator.open(InProgressRoute) })
                        HomeBlock.MY_DAY -> myDay(model) { opened = HomeSheet.Standup }
                        HomeBlock.CALENDAR -> {
                            header("Calendar", action = "Show all") { navigator.open(CalendarRoute) }
                            block("calendar", agenda.state, { scope.launch { agenda.refresh() } }) { calendar ->
                                val next = agenda.upNext(now)
                                if (!calendar.connected) note("calendar", calendar.reason ?: "Google Calendar isn\u2019t connected.")
                                else if (next.isEmpty()) note("calendar", "Nothing else today.")
                                else group(next.take(3), { "event:${it.id}" }) { item, position -> AgendaRow(item, now, position, Modifier.animateItem()) { event = item } }
                            }
                        }
                        HomeBlock.STANDUPS -> {
                            header("Stand-ups")
                            block("standups", model.roster, { scope.launch { model.refresh() } }) { roster ->
                                val total = roster.devs.size
                                fun part(count: Int) = if (total == 0) 0f else count.toFloat() / total
                                item("standups:tiles") {
                                    Tiles(listOf(
                                        Tile("Morning", "${roster.morningCount}/$total", progress = part(roster.morningCount)) { navigator.open(StandupsRoute) },
                                        Tile("Evening", "${roster.eveningCount}/$total", progress = part(roster.eveningCount)) { navigator.open(StandupsRoute) },
                                    ), Modifier.animateItem())
                                }
                            }
                        }
                        HomeBlock.PULSE -> {
                            header("Pulse")
                            block("pulse", model.pulse, { scope.launch { model.refresh() } }) { stats ->
                                item("pulse:tiles") {
                                    val open = { navigator.open(PulseRoute) }
                                    val score = stats.avgHealthScore
                                    Tiles(listOf(
                                        Tile("Average score", score?.roundToInt()?.toString() ?: "\u2013", progress = score?.let { (it / 100).toFloat() }, onClick = open),
                                        Tile("Critical gaps", "${stats.totalCriticalGaps}", urgent = stats.totalCriticalGaps > 0, onClick = open),
                                        Tile("To follow up", "${stats.awaitingFollowUp}", onClick = open),
                                        Tile("Scans", "${stats.completedScans}", onClick = open),
                                    ), Modifier.animateItem())
                                }
                            }
                        }
                        HomeBlock.TEAM_LEAVE -> {
                            val approvals = { navigator.open(BackstageRoute()) }
                            header("Leave to approve", action = "Show all".takeIf { (model.leave.valueOrNull?.size ?: 0) > 3 }, onAction = approvals)
                            block("leave", model.leave, { scope.launch { model.refresh() } }) { requests ->
                                if (requests.isEmpty()) note("leave", "No leave waiting.")
                                else group(requests.take(3), { "leave:${it.id}" }) { request, position -> LeaveRow(request, model, position, Modifier.animateItem()) { opened = HomeSheet.Leave(request) } }
                            }
                        }
                        HomeBlock.EXPENSES -> {
                            val approvals = { navigator.open(BackstageRoute()) }
                            header("Expenses to review", action = "Show all".takeIf { (model.expenses.valueOrNull?.size ?: 0) > 3 }, onAction = approvals)
                            block("expenses", model.expenses, { scope.launch { model.refresh() } }) { claims ->
                                if (claims.isEmpty()) note("expenses", "No expenses waiting.")
                                else group(claims.take(3), { "expense:${it.id}" }) { claim, position -> ExpenseRow(claim, model, position, Modifier.animateItem()) { opened = HomeSheet.Expense(claim) } }
                            }
                        }
                        HomeBlock.AGENTIC, HomeBlock.CLIENTS, HomeBlock.MAIL, HomeBlock.CARE, HomeBlock.DOCS, HomeBlock.LAUNCHPAD, HomeBlock.HR -> {}
                    }
                    // Under the figures, or first when Home has none.
                    if (block == atlasFollows && app.canUseAtlas && !atlas.isRefused) item("atlas") { AtlasRow(atlas, Modifier.animateItem().padding(top = 16.dp)) { navigator.open(AtlasRoute) } }
                }
                // What has a page of its own, or only the web has.
                val more = blocks.filter { !it.isNative || it == HomeBlock.CLIENTS || (it == HomeBlock.HR && app.sees("codeclear")) }
                if (more.isNotEmpty()) {
                    header("More")
                    group(more, { "more:${it.key}" }) { block, position ->
                        when (block) {
                            HomeBlock.CLIENTS -> GroupRow("Clients", position = position) { navigator.select(Tab.CLIENTS) }
                            HomeBlock.HR -> GroupRow("People", position = position) { navigator.open(PeopleRoute) }
                            HomeBlock.DOCS -> GroupRow("Documents", position = position) { navigator.open(DocumentsRoute) }
                            else -> GroupRow(block.title, position = position, supporting = "Opens on the web") { openWeb(context, block.webPath) }
                        }
                    }
                }
                item("foot") { androidx.compose.foundation.layout.Spacer(Modifier.padding(12.dp)) }
            }
        }
    }
    opened?.let { HomeSheetContent(it, model) { opened = null } }
    event?.let { AgendaEventSheet(it) { event = null } }
}

private val HomeBlock.title: String get() = when (this) {
    HomeBlock.AGENTIC -> "Client work"
    HomeBlock.MAIL -> "Mail"
    HomeBlock.LAUNCHPAD -> "Launchpad"
    else -> key.replaceFirstChar(Char::uppercase)
}

private fun todayTiles(model: HomeModel, open: (uk.co.gitwork.foundry.shell.Route) -> Unit): List<Tile> = buildList {
    fun count(state: Loadable<*>, value: Int?) = if (state == Loadable.Loading) null else value?.toString() ?: "\u2013"
    // Needs you has its own section when it's on Home; one count of it is enough.
    if (HomeBlock.NEEDS_YOU !in model.blocks) {
        val items = model.needsYou.valueOrNull?.open
        add(Tile("Needs you", count(model.needsYou, items?.size), urgent = items.orEmpty().any { it.severity == NeedsYouItem.Severity.CRITICAL }) { open(NeedsYouRoute) })
    }
    val tasks = model.attention.valueOrNull
    add(Tile("Overdue", count(model.attention, tasks?.overdueCount), urgent = (tasks?.overdueCount ?: 0) > 0) { open(OverdueRoute) })
    add(Tile("In progress", count(model.attention, tasks?.doingCount)) { open(InProgressRoute) })
    if (model.showsLeave) add(Tile("Leave to approve", count(model.leave, model.leave.valueOrNull?.size)) { open(BackstageRoute()) })
    if (model.showsExpenses) add(Tile("Expenses to review", count(model.expenses, model.expenses.valueOrNull?.size)) { open(BackstageRoute()) })
}

private fun LazyListScope.needsYou(model: HomeModel, showAll: () -> Unit, open: (HomeSheet) -> Unit) {
    val items = model.needsYou.valueOrNull?.open.orEmpty()
    header("Needs you", action = "Show all ${items.size}".takeIf { items.size > 3 }, onAction = showAll)
    block("needs-you", model.needsYou, model::reload) { inbox ->
        if (items.isEmpty()) note("needs-you", if (inbox.isAllClear) "Nothing needs you right now." else "Nothing open from what could be checked.")
        group(items.take(3), { "needs:${it.id}" }) { item, position -> NeedsYouRow(item, model, position, Modifier.animateItem()) { open(HomeSheet.Item(item)) } }
        if (inbox.failed.isNotEmpty()) note("needs-you:failed", "Couldn\u2019t check ${inbox.failed.joinToString(", ")}.")
    }
}

private fun LazyListScope.desk(model: HomeModel, showOverdue: () -> Unit, showDoing: () -> Unit) {
    header("Desk")
    block("desk", model.attention, model::reload) { attention ->
        val tasks = deskTasks(attention)
        val rows = buildList {
            tasks.forEach { add(DeskRow.Task(it)) }
            if (attention.overdueCount > 3) add(DeskRow.More("All overdue", attention.overdueCount, showOverdue))
            if (attention.doingCount + minOf(attention.overdueCount, 3) > tasks.size) add(DeskRow.More("All in progress", attention.doingCount, showDoing))
        }
        if (tasks.isEmpty()) note("desk", "Nothing overdue or in progress.")
        group(rows, { it.key }) { row, position ->
            when (row) {
                is DeskRow.Task -> TaskRow(row.task, model, position, Modifier.animateItem())
                is DeskRow.More -> GroupRow(row.title, Modifier.animateItem(), position, trailing = { Text("${row.count}") }, onClick = row.open)
            }
        }
    }
}

private sealed interface DeskRow {
    val key: String
    class Task(val task: HomeTask) : DeskRow { override val key = "desk:${task.id}" }
    class More(val title: String, val count: Int, val open: () -> Unit) : DeskRow { override val key = "desk:$title" }
}

/** Up to three overdue, then work in progress to make four. */
internal fun deskTasks(attention: TaskAttention): List<HomeTask> {
    val overdue = attention.overdue.take(3)
    val ids = overdue.map { it.id }.toSet()
    return overdue + attention.doing.filter { it.id !in ids }.take(4 - overdue.size)
}

private fun LazyListScope.myDay(model: HomeModel, openStandup: () -> Unit) {
    header("My day")
    block("my-day", model.myDay, model::reload) { day ->
        val tasks = day.doing.take(3) + day.upcoming.take(maxOf(0, 3 - day.doing.size))
        item("my-day:standup") { GroupRow("Stand-up", position = RowPosition(0, tasks.size + 1), trailing = { Text(day.update.state) }, onClick = openStandup) }
        items(tasks.size, { "day:${tasks[it].id}" }) { TaskRow(tasks[it], model, RowPosition(it + 1, tasks.size + 1), Modifier.animateItem()) }
        val planned = day.fromPlanTotal
        if (planned > 0) note("my-day", "$planned planned ${if (planned == 1) "task is" else "tasks are"} free to pick up.")
    }
}

private val MyDay.Update.state: String get() = if (pmPushedAt != null) "Evening sent" else if (amPushedAt != null) "Morning sent" else "Send"

private fun LazyListScope.note(key: String, text: String) = item("note:$key") { GroupNote(text, Modifier.animateItem()) }

/** One block's rows, two quiet placeholders while it loads, or what went wrong with Try again. */
private fun <T> LazyListScope.block(key: String, state: Loadable<T>, onRetry: () -> Unit, rows: LazyListScope.(T) -> Unit) {
    when (state) {
        Loadable.Loading -> items(2, { "$key:loading$it" }) { PlaceholderRow(RowPosition(it, 2)) }
        is Loadable.Failed -> item("$key:failed") {
            GroupRow("Couldn\u2019t load this", supporting = state.error.message, trailing = { androidx.compose.material3.TextButton(onRetry) { Text("Try again") } })
        }
        is Loadable.Ready -> rows(state.value)
    }
}
