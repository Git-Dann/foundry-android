package uk.co.gitwork.foundry.work.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.BoardFilter
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskPriority
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.FullScreenDialog
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.pageBarColours

/** What the board is narrowed to, edge to edge. Only what this board has is offered. */
@Composable
fun BoardFilters(model: BoardModel) {
    val filter = model.filter
    val me = model.me
    val row = rememberLazyListState()
    // "Clear" comes in before the first chip, where a row keeps its place and leaves it off screen.
    LaunchedEffect(filter.isNarrowed) { if (filter.isNarrowed && row.firstVisibleItemIndex <= 1) row.animateScrollToItem(0) }
    LazyRow(Modifier.fillMaxWidth(), row, contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (filter.isNarrowed) item(key = "clear") {
            FilterChip(
                false, { model.narrow(BoardFilter(text = filter.text)) }, { Text("Clear") }, Modifier.animateItem(),
                leadingIcon = { Icon(Icons.Rounded.Close, null, Modifier.size(FilterChipDefaults.IconSize)) },
            )
        }
        item(key = "person") {
            val people = listOfNotNull(me?.id) + model.people.map { it.id }.filter { it != me?.id }
            MenuChip("Person", filter.personId, people, "Everyone", { id -> if (id == me?.id) "Me" else model.people.firstOrNull { it.id == id }?.name.orEmpty() }) {
                model.narrow(filter.copy(personId = it))
            }
        }
        item(key = "overdue") { ToggleChip("Overdue", filter.overdue) { model.narrow(filter.copy(overdue = it)) } }
        item(key = "priority") {
            MenuChip("Priority", filter.priority, TaskPriority.entries, "Any priority", { "${it.label} priority" }) { model.narrow(filter.copy(priority = it)) }
        }
        if (model.releases.isNotEmpty()) item(key = "release") {
            MenuChip("Release", filter.releaseId, model.releases.map { it.id }, "Any release", { id -> model.releases.firstOrNull { it.id == id }?.number.orEmpty() }) {
                model.narrow(filter.copy(releaseId = it))
            }
        }
        if (model.categories.isNotEmpty()) item(key = "category") {
            MenuChip("Category", filter.categoryId, model.categories.map { it.id }, "Any category", { id -> model.categories.firstOrNull { it.id == id }?.name.orEmpty() }) {
                model.narrow(filter.copy(categoryId = it))
            }
        }
        item(key = "flagged") { ToggleChip("Flagged", filter.flagged) { model.narrow(filter.copy(flagged = it)) } }
        item(key = "stuck") { ToggleChip("Stuck in progress", filter.stuck) { model.narrow(filter.copy(stuck = it)) } }
    }
}

@Composable
private fun ToggleChip(label: String, on: Boolean, onChange: (Boolean) -> Unit) = FilterChip(on, { onChange(!on) }, { Text(label) })

/** A chip that opens a menu, and then says what was chosen. */
@Composable
private fun <T : Any> MenuChip(name: String, chosen: T?, options: List<T>, any: String, label: (T) -> String, onChoose: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            chosen != null, { open = true }, { Text(chosen?.let(label) ?: name) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(FilterChipDefaults.IconSize)) },
        )
        ChoiceMenu(open, { open = false }, chosen, listOf<T?>(null) + options, { it?.let(label) ?: any }, onChoose)
    }
}

/** Off the board but not gone. */
@Composable
fun ArchivedTasks(model: BoardModel, onDismiss: () -> Unit) {
    // The task on its way back. The page waits for it, so a refusal is always said.
    var restoring by remember { mutableStateOf<String?>(null) }
    val close = { if (restoring == null) onDismiss() }
    FullScreenDialog(close) { Archive(model, restoring, { restoring = it }, close) }
}

@Composable
private fun Archive(model: BoardModel, restoring: String?, onRestoring: (String?) -> Unit, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var failure by remember { mutableStateOf<String?>(null) }
    var state by remember { mutableStateOf<Loadable<List<ClientTask>>>(Loadable.Loading) }
    var tries by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(tries) {
        state = Loadable.Loading
        state = try { Loadable.Ready(model.archived()) } catch (error: ApiError) { Loadable.Failed(error) }
    }
    Scaffold(
        topBar = {
            TopAppBar({ Text("Archived tasks") }, navigationIcon = { IconButton(close) { Icon(Icons.Rounded.Close, "Close") } }, colors = pageBarColours())
        },
        containerColor = FoundryTheme.page,
    ) { padding ->
        LoadableContent(state, { tries++ }, Modifier.padding(padding)) { tasks ->
            val shown = tasks.filter { BoardFilter(text = text).matches(it, today = "") }
            if (tasks.isEmpty()) EmptyState("Nothing archived", "Tasks you archive wait here, and can come back.", Modifier.padding(padding)) else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                    item { TextFieldRow("Search archived tasks", text, { text = it }, Modifier.padding(bottom = 8.dp)) }
                    group(shown, key = { it.id }) { task, position ->
                        GroupRow(task.title, Modifier.animateItem(), position, supporting = task.status.label, trailing = {
                            TextButton({
                                onRestoring(task.id)
                                scope.launch {
                                    failure = try { model.restore(task) } finally { onRestoring(null) }
                                    if (failure == null) state = Loadable.Ready(tasks.filter { it.id != task.id })
                                }
                            }, enabled = restoring == null) { if (restoring == task.id) LoadingIndicator(Modifier.size(24.dp)) else Text("Restore") }
                        })
                    }
                    if (shown.isEmpty()) item { EmptyState("No matching tasks", modifier = Modifier.fillParentMaxSize()) }
                }
            }
        }
    }
    failure?.let { MessageDialog("Couldn\u2019t restore it", it) { failure = null } }
}
