package uk.co.gitwork.foundry.work.todos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import uk.co.gitwork.foundry.mywork.MyWorkItem
import uk.co.gitwork.foundry.mywork.MyWorkState
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.ToDoRoute
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.work.kept

/** A to-do opened from outside the Work tab: a widget or a shortcut. */
@Composable
fun ToDoPage(route: ToDoRoute) {
    val navigator = LocalNavigator.current
    val work = rememberWork()
    val store = work.store ?: return
    val state by store.state.collectAsState()
    var item by rememberSaveable(stateSaver = kept<MyWorkItem?>()) { mutableStateOf(null) }
    val clients = LocalApp.current.clientBook
    LaunchedEffect(clients) { if (clients.clients == null) clients.refresh() }
    LaunchedEffect(store) { if (state.item(route.id) == null) store.load() }
    LaunchedEffect(state) { if (item == null) item = state.item(route.id) }

    DetailPage("To-do", navigator::back) {
        when {
            item != null -> {}
            state.phase == MyWorkState.Phase.Loading -> LoadingState()
            else -> EmptyState("This to-do has gone", "It was finished a while ago, or deleted.")
        }
    }
    item?.let { ToDoForm(it, null, state.lists, work, navigator::back) }
}
