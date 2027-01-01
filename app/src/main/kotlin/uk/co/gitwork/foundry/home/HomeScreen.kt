package uk.co.gitwork.foundry.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import java.time.Instant
import java.time.ZoneId
import uk.co.gitwork.foundry.atlas.AtlasCard
import uk.co.gitwork.foundry.core.model.groups
import uk.co.gitwork.foundry.shell.YourTasksRoute
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.PageMargin
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.agenda.AgendaEventSheet
import uk.co.gitwork.foundry.agenda.AgendaModel
import uk.co.gitwork.foundry.agenda.rememberNow
import uk.co.gitwork.foundry.atlas.AtlasModel
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.core.model.HomeBlock
import uk.co.gitwork.foundry.core.model.HomeTask
import uk.co.gitwork.foundry.core.model.MyDay
import uk.co.gitwork.foundry.core.model.TaskAttention
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.AtlasRoute
import uk.co.gitwork.foundry.shell.CalendarRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.NeedsYouRoute
import uk.co.gitwork.foundry.shell.PulseRoute
import uk.co.gitwork.foundry.shell.StandupsRoute
import uk.co.gitwork.foundry.shell.TabPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition

/** Your day, in the order you or your role arranged it on the web. */
@Composable
fun HomeScreen() {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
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
        model.refresh({ agenda.keptAt }, if (HomePartKind.TODAY in homeParts(blocks, false)) ({ agenda.show(LocalDate.now()); agenda.failure }) else null)
    }
    // On every return, when what they may see changes, and every two minutes while it's in front of them.
    LifecycleResumeEffect(blocks) {
        val reading = scope.launch { while (true) { refresh(); delay(120_000) } }
        onPauseOrDispose { reading.cancel() }
    }
    LaunchedEffect(navigator.reselected) { if (navigator.reselected > 0) list.animateScrollToItem(0) }
    ErrorSnackbar(model.error) { model.error = null }

    val parts = homeParts(blocks, app.canUseAtlas && !atlas.isRefused)
    TabPage { padding ->
        if (blocks.isEmpty() && app.me != null) {
            EmptyState("Nothing on Home", "Your Home is arranged on the web, in Settings.", Modifier.padding(padding))
            return@TabPage
        }
        Refreshable({ refresh() }) {
            LazyColumn(Modifier.fillMaxSize(), list, padding) {
                item("date") { HomeOpening(model, now) { scope.launch { refresh() } } }
                parts.forEach { part ->
                    item(part) {
                        val space = Modifier.animateItem()
                        when (part) {
                            HomePartKind.TODAY -> Today(model, agenda, now, space, { event = it }) { opened = HomeSheet.Standup }
                            HomePartKind.NEEDS_YOU -> NeedsYouPart(model, space) { opened = it }
                            HomePartKind.APPROVALS -> Approvals(model, space) { opened = it }
                            HomePartKind.TASKS -> Tasks(model, space)
                            HomePartKind.TEAM -> Loaded("Team", model.roster, model, space, { navigator.open(StandupsRoute) }) { roster ->
                                if (roster.devs.isEmpty()) return@Loaded null
                                { TeamCard(roster, Modifier.padding(horizontal = PageMargin)) { navigator.open(StandupsRoute) } }
                            }
                            HomePartKind.PULSE -> Loaded("Launch readiness", model.pulse, model, space, { navigator.open(PulseRoute) }) { stats ->
                                if (stats.healthTiers.total == 0) return@Loaded null
                                { PulseCard(stats, Modifier.padding(horizontal = PageMargin)) { navigator.open(PulseRoute) } }
                            }
                            HomePartKind.ATLAS -> AtlasCard(atlas, space.padding(horizontal = PageMargin).padding(top = 24.dp)) { navigator.open(AtlasRoute) }
                        }
                    }
                }
                item("foot") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
    opened?.let { HomeSheetContent(it, model) { opened = null } }
    event?.let { AgendaEventSheet(it) { event = null } }
}

/** What Home is made of. [HomeBlock]s that say the same thing are one: the day and the calendar, the desk and "my day", leave and expenses. */
internal enum class HomePartKind { TODAY, NEEDS_YOU, APPROVALS, TASKS, TEAM, PULSE, ATLAS }

/** In the person's own order from the web. What Home only linked to is in the menu. */
internal fun homeParts(blocks: List<HomeBlock>, atlas: Boolean): List<HomePartKind> = buildList<HomePartKind> {
    blocks.forEach { block ->
        when (block) {
            HomeBlock.TODAY -> { add(HomePartKind.TODAY); if (HomeBlock.NEEDS_YOU !in blocks) add(HomePartKind.NEEDS_YOU) }
            HomeBlock.CALENDAR -> add(HomePartKind.TODAY)
            HomeBlock.NEEDS_YOU -> add(HomePartKind.NEEDS_YOU)
            HomeBlock.DESK -> add(HomePartKind.TASKS)
            HomeBlock.MY_DAY -> { add(HomePartKind.TODAY); add(HomePartKind.TASKS) }
            HomeBlock.STANDUPS -> add(HomePartKind.TEAM)
            HomeBlock.TEAM_LEAVE, HomeBlock.EXPENSES -> add(HomePartKind.APPROVALS)
            HomeBlock.PULSE -> add(HomePartKind.PULSE)
            else -> {}
        }
    }
    // The first block can bring leave and expenses with it, and its tasks, without their own.
    if (HomeBlock.TODAY in blocks) { add(HomePartKind.APPROVALS); add(HomePartKind.TASKS) }
    if (atlas) add(HomePartKind.ATLAS)
}.distinct()

/** A part once it's read: nothing when it has nothing to say, that it's loading, or what went wrong. */
@Composable
private fun <T> Loaded(title: String, state: Loadable<T>, model: HomeModel, modifier: Modifier, onOpen: (() -> Unit)?, content: (T) -> (@Composable () -> Unit)?) = when (state) {
    is Loadable.Ready -> content(state.value)?.let { HomePart(title, modifier, onOpen) { it() } } ?: Unit
    is Loadable.Failed -> HomePart(title, modifier) { GroupRow("Couldn\u2019t load this", supporting = state.error.message, trailing = { TextButton(model::reload) { Text("Try again") } }) }
    Loadable.Loading -> HomePart(title, modifier) { HomeCard(Modifier.padding(horizontal = PageMargin).fillMaxWidth()) { Waiting("Loading\u2026") } }
}

@Composable
private fun Today(model: HomeModel, agenda: AgendaModel, now: Instant, modifier: Modifier, onEvent: (AgendaEvent) -> Unit, onStandup: () -> Unit) {
    val navigator = LocalNavigator.current
    val today = now.atZone(ZoneId.systemDefault()).toLocalDate()
    val calendar = agenda.state
    val update = model.myDay.valueOrNull?.update
    // With no calendar to show, the notice at the top says so: a card with nothing in it is no use.
    if (calendar is Loadable.Failed && update == null) return
    TodayCard(
        timed = agenda.days.firstOrNull { it.first == today }?.second.orEmpty().filter { !it.allDay },
        next = agenda.upNext(now).firstOrNull { !it.allDay },
        later = agenda.days.firstOrNull { it.first > today }?.let { it.first to it.second.first() },
        unavailable = when (calendar) {
            is Loadable.Ready -> if (calendar.value.connected) null else calendar.value.reason ?: "Google Calendar isn\u2019t connected."
            is Loadable.Failed -> "Couldn\u2019t load your calendar."
            Loadable.Loading -> null
        },
        reading = calendar is Loadable.Loading, update = update, now = now,
        onCalendar = { navigator.open(CalendarRoute) }, onEvent = onEvent, onStandup = onStandup, modifier = modifier.padding(horizontal = PageMargin),
    )
}

@Composable
private fun NeedsYouPart(model: HomeModel, modifier: Modifier, open: (HomeSheet) -> Unit) {
    val navigator = LocalNavigator.current
    Loaded("Needs you", model.needsYou, model, modifier, { navigator.open(NeedsYouRoute) }) { inbox ->
        val groups = inbox.groups
        {
            if (groups.isEmpty()) HomeCard(Modifier.padding(horizontal = PageMargin).fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = FoundryTheme.severity.success)
                    Text(if (inbox.isAllClear) "You\u2019re all caught up" else "Nothing open from what could be checked")
                }
            }
            // The rest are behind the title; a shelf nobody reaches the end of helps no one.
            else HomeShelf(groups.take(8), { it.key }) { group, size -> NeedsYouCard(group, model, size) { open(HomeSheet.Item(group.first)) } }
            if (inbox.failed.isNotEmpty()) GroupNote("Couldn\u2019t check ${inbox.failed.joinToString()}.")
        }
    }
}

@Composable
private fun Approvals(model: HomeModel, modifier: Modifier, open: (HomeSheet) -> Unit) {
    val asks = model.leave.valueOrNull.orEmpty().map(Ask::Leave) + model.expenses.valueOrNull.orEmpty().map(Ask::Expense)
    if (asks.isNotEmpty()) HomePart("To approve", modifier) {
        HomeShelf(asks, { it.key }) { ask, size ->
            AskCard(ask, model, size) { open(when (ask) { is Ask.Leave -> HomeSheet.Leave(ask.request); is Ask.Expense -> HomeSheet.Expense(ask.claim) }) }
        }
    }
}

@Composable
private fun Tasks(model: HomeModel, modifier: Modifier) {
    val navigator = LocalNavigator.current
    val tasks = yourTasks(model.attention.valueOrNull, model.myDay.valueOrNull)
    val all = { navigator.open(YourTasksRoute) }.takeIf { model.attention is Loadable.Ready }
    if (tasks.isNotEmpty()) HomePart("Your tasks", modifier, all) { HomeShelf(tasks.take(10), { it.id }, 0.56f) { task, size -> TaskCard(task, model, size) } }
    else if (model.attention is Loadable.Failed) Loaded("Your tasks", model.attention, model, modifier, null) { null }
}

/** Late first, then what's under way, then what's coming, each once. */
internal fun yourTasks(attention: TaskAttention?, day: MyDay?): List<HomeTask> =
    (attention?.overdue.orEmpty() + attention?.doing.orEmpty() + day?.doing.orEmpty() + day?.upcoming.orEmpty()).distinctBy { it.id }
