package uk.co.gitwork.foundry.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
            if (isEmpty(value)) EmptyState(empty, modifier = Modifier.padding(padding))
            else Refreshable({ model.refresh() }) { LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) { rows(model, value) } }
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

@Composable
fun OverdueScreen() = HomeList("Overdue", { it.attention }, { it.overdue.isEmpty() }, "Nothing\u2019s overdue") { model, attention ->
    tasks(model, attention.overdue, attention.overdueCount)
}

@Composable
fun InProgressScreen() = HomeList("In progress", { it.attention }, { it.doing.isEmpty() }, "Nothing\u2019s in progress") { model, attention ->
    tasks(model, attention.doing, attention.doingCount)
}

private fun LazyListScope.tasks(model: HomeModel, tasks: List<HomeTask>, total: Int) {
    group(tasks, { it.id }) { task, position -> TaskRow(task, model, position, Modifier.animateItem()) }
    if (total > tasks.size) item { GroupNote("Showing ${tasks.size} of $total. The rest are on your board in Work.") }
}

/** Who has sent today's updates. */
@Composable
fun StandupsScreen() = HomeList("Stand-ups", { it.roster }, { it.devs.isEmpty() }, "Nobody sends stand-ups yet") { _, roster ->
    group(roster.devs, { it.user.id }) { person, position ->
        val app = LocalApp.current
        GroupRow(
            person.user.name, position = position,
            supporting = if (person.pmPushedAt != null) "Evening sent" else if (person.amPushedAt != null) "Morning sent" else "Not yet",
            leading = { Avatar(person.user.name, app.api.absoluteUrl(person.user.avatarUrl)) },
        )
    }
}
