package uk.co.gitwork.foundry.home

import androidx.compose.runtime.saveable.rememberSaveable
import java.time.Instant
import java.time.LocalTime
import uk.co.gitwork.foundry.core.model.StandupRoster
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.ui.EitherButtons
import uk.co.gitwork.foundry.ui.RowPosition
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.HomeTask
import uk.co.gitwork.foundry.core.model.NeedsYou
import uk.co.gitwork.foundry.core.model.NeedsYouGroup
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header

/** One of Home's blocks in full. They share Home's model, so ticking something here ticks it there. */
@Composable
private fun <T> HomeList(title: String, state: (HomeModel) -> Loadable<T>, isEmpty: (T) -> Boolean, empty: String, rows: LazyListScope.(HomeModel, T) -> Unit) {
    val model = sessionModel { HomeModel(it) }
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(model) {
        val reading = scope.launch { model.refresh() }
        onPauseOrDispose { reading.cancel() }
    }
    ErrorSnackbar(model.error) { model.error = null }
    DetailPage(title, navigator::back) { padding ->
        LoadableContent(state(model), model::reload, Modifier.padding(padding)) { value ->
            Refreshable({ model.refresh() }) {
                if (isEmpty(value)) EmptyState(empty, modifier = Modifier.padding(padding))
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) { rows(model, value) }
            }
        }
    }
}

@Composable
fun NeedsYouScreen() {
    var opened by remember { mutableStateOf<HomeSheet?>(null) }
    val model = sessionModel { HomeModel(it) }
    HomeList("Needs you", { it.needsYou }, { it.open.isEmpty() && it.snoozed.isEmpty() }, "Nothing needs you right now") { home, inbox ->
        group(inbox.open, { it.id }) { item, position -> NeedsYouRow(item, home, position, Modifier.animateItem()) { opened = HomeSheet.Item(item) } }
        if (inbox.snoozed.isNotEmpty()) header("Snoozed")
        group(inbox.snoozed, { it.id }) { item, position -> NeedsYouRow(item, home, position, Modifier.animateItem()) { opened = HomeSheet.Item(item) } }
    }
    opened?.let { HomeSheetContent(it, model) { opened = null } }
}

/** What one client needs, from its card on Home. */
@Composable
fun NeedsYouAboutScreen(key: String, name: String) {
    var opened by remember { mutableStateOf<HomeSheet?>(null) }
    val model = sessionModel { HomeModel(it) }
    fun about(inbox: NeedsYou) = inbox.open.filter { NeedsYouGroup.key(it.clientName) == key }
    HomeList(name, { it.needsYou }, { about(it).isEmpty() }, "All dealt with") { home, inbox ->
        group(about(inbox), { it.id }) { item, position -> NeedsYouRow(item, home, position, Modifier.animateItem()) { opened = HomeSheet.Item(item) } }
    }
    opened?.let { HomeSheetContent(it, model) { opened = null } }
}

@Composable
fun YourTasksScreen() = HomeList("Your tasks", { it.attention }, { it.overdue.isEmpty() && it.doing.isEmpty() }, "Nothing overdue or in progress") { model, attention ->
    if (attention.overdue.isNotEmpty()) header("Overdue")
    tasks(model, attention.overdue, attention.overdueCount)
    // Late work that's under way is listed once, under Overdue.
    val doing = attention.doing.filter { task -> attention.overdue.none { it.id == task.id } }
    if (doing.isNotEmpty()) header("In progress")
    tasks(model, doing, attention.doingCount - (attention.doing.size - doing.size))
}

private fun LazyListScope.tasks(model: HomeModel, tasks: List<HomeTask>, total: Int) {
    group(tasks, { it.id }) { task, position -> TaskRow(task, model, position, Modifier.animateItem()) }
    if (total > tasks.size) item("note:${tasks.firstOrNull()?.id}") { GroupNote("Showing ${tasks.size} of $total. The rest are on your board in Work.") }
}

/** Today's updates: who they're still coming from, then who has sent one and when. */
@Composable
fun StandupsScreen() {
    var evening by rememberSaveable { mutableStateOf(LocalTime.now().hour >= 13) }
    HomeList("Daily updates", { it.roster }, { it.devs.isEmpty() }, "Nobody sends updates yet") { _, roster ->
        fun sent(person: StandupRoster.Person) = if (evening) person.pmPushedAt else person.amPushedAt
        item("part") { EitherButtons("Morning", "Evening", evening, { evening = it }) }
        val (done, waiting) = roster.devs.partition { sent(it) != null }
        if (waiting.isNotEmpty()) header("Waiting on ${waiting.size}")
        group(waiting, { it.user.id }) { person, position -> StandupRow(person, null, position, Modifier.animateItem()) }
        if (done.isNotEmpty()) header("Sent by ${done.size}")
        group(done, { it.user.id }) { person, position -> StandupRow(person, sent(person), position, Modifier.animateItem()) }
    }
}

@Composable
private fun StandupRow(person: StandupRoster.Person, sentAt: Instant?, position: RowPosition, modifier: Modifier) {
    val app = LocalApp.current
    GroupRow(
        person.user.name, modifier, position,
        leading = { Avatar(person.user.name, app.api.absoluteUrl(person.user.avatarUrl)) },
        trailing = sentAt?.let { { Text(Dates.time(it)) } },
    )
}
