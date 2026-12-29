package uk.co.gitwork.foundry.share

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.ClientPickerSheet
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.wiki.RequestStart
import uk.co.gitwork.foundry.wiki.SharedRequest
import uk.co.gitwork.foundry.work.tasks.TaskForm
import uk.co.gitwork.foundry.work.tasks.TaskFormMode
import uk.co.gitwork.foundry.work.tasks.TaskNews

private sealed interface Step {
    data object Choose : Step
    data class Task(val client: ClientSummary?) : Step
    data object WhoseRequest : Step
    data class Request(val slug: String) : Step
}

/** Something shared from another app: what to make of it, then that form with it already filled in. */
@Composable
fun ShareSheet(shared: Shared, onToDo: () -> Unit, onDone: () -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.Choose) }
    val pages by produceState<Shared.Pages?>(if (shared.files.isEmpty()) Shared.Pages(emptyList(), null) else null) { if (value == null) value = shared.read(context) }
    val pictures = pages?.pictures.orEmpty()
    // Shared from outside, nothing in the app may have read the clients yet.
    LaunchedEffect(Unit) { if (app.clientBook.clients == null) app.clientBook.refresh() }
    val isKnown = shared.clientSlug == null || app.clientBook.clients != null || app.clientBook.failure != null
    val client = shared.clientSlug?.let { app.clientBook.find(it) }
    val words = shared.words

    when (val now = step) {
        Step.Choose -> FoundrySheet(onDone, client?.let { "Share to ${it.name}" } ?: "Share to Foundry") { close ->
            if (words.title.isNotEmpty()) Text(words.title, Modifier.padding(horizontal = PageMargin + 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (words.details.isNotEmpty()) Text(
                words.details, Modifier.padding(horizontal = PageMargin + 8.dp).padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            PictureStrip(pictures)
            Column(Modifier.padding(top = 16.dp)) {
                val isReady = pages != null && isKnown
                val canAddTasks = app.canOpenClients
                val offersToDo = app.isInternal && client == null
                val rows = (if (canAddTasks) 2 else 0) + (if (offersToDo) 1 else 0)
                if (canAddTasks) {
                    GroupRow("Task for a client".takeIf { client == null } ?: "New task", position = RowPosition(0, rows), supporting = "On their board, for the team", leading = { Icon(Icons.Rounded.ViewKanban, null) }, enabled = isReady) { step = Step.Task(client) }
                    GroupRow("Client request".takeIf { client == null } ?: "New request", position = RowPosition(1, rows), supporting = "In their wiki, where they see it too", leading = { Icon(Icons.Rounded.Inbox, null) }, enabled = isReady) {
                        step = if (client != null) Step.Request(client.slug) else Step.WhoseRequest
                    }
                }
                if (offersToDo) GroupRow(
                    "My to-do", position = RowPosition(rows - 1, rows), leading = { Icon(Icons.Rounded.CheckCircle, null) }, enabled = !words.isEmpty,
                    supporting = if (words.isEmpty) "A to-do can\u2019t hold files" else if (shared.files.isNotEmpty()) "Only you see it. The files are left out" else "Only you see it",
                ) { onToDo(); close() }
                if (rows == 0) GroupNote("Your role doesn\u2019t add tasks or requests.")
            }
            pages?.note?.takeIf { app.canOpenClients }?.let { GroupNote(it) }
        }
        is Step.Task -> TaskForm(
            TaskFormMode.New(now.client?.let { TaskClientRef(it.id, it.name, it.slug) }, start = TaskFormMode.Start(words.title, words.details)), onDone, pictures,
        ) { task, lost ->
            TaskNews.changed(task, from = Unit)
            app.clientBook.find(task.client.slug)?.let { used -> scope.launch { ClientShortcuts.used(context.applicationContext, used) } }
            scope.launch {
                val said = if (lost == 0) "Added to ${task.client.name}" else if (lost == 1) "Added, but one picture wasn\u2019t" else "Added, but $lost pictures weren\u2019t"
                if (snackbar.showSnackbar(said, "Open") == SnackbarResult.ActionPerformed) navigator.open(TaskRoute(task.id, task.client.slug, task.title), Tab.WORK)
            }
        }
        Step.WhoseRequest -> ClientPickerSheet("Whose request?", null, { if (step == Step.WhoseRequest) onDone() }) { step = Step.Request(it.slug) }
        is Step.Request -> SharedRequest(now.slug, RequestStart(words.title, words.details, pictures.firstOrNull(), pictures.size), onDone) { said -> scope.launch { snackbar.showSnackbar(said) } }
    }
}

/** What's going with it, side by side. */
@Composable
internal fun PictureStrip(pictures: List<ByteArray>, inset: Dp = PageMargin + 8.dp) {
    if (pictures.isEmpty()) return
    Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = inset), Arrangement.spacedBy(8.dp)) {
        pictures.forEachIndexed { index, picture ->
            AsyncImage(picture, "Picture ${index + 1}", Modifier.size(104.dp).clip(MaterialTheme.shapes.large), contentScale = ContentScale.Crop)
        }
    }
}
