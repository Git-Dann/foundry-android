package uk.co.gitwork.foundry.work.tasks

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import uk.co.gitwork.foundry.core.model.TasksApi
import uk.co.gitwork.foundry.core.model.TaskPatch
import uk.co.gitwork.foundry.core.api.ApiError
import androidx.lifecycle.viewModelScope
import uk.co.gitwork.foundry.ui.offersUndo
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.TimestampSerializer
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskAttachment
import uk.co.gitwork.foundry.core.model.TaskDetail
import uk.co.gitwork.foundry.core.model.TaskFeedback
import uk.co.gitwork.foundry.core.model.TaskLabel
import uk.co.gitwork.foundry.core.model.TaskPriority
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.dispatch.askDispatch
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.Navigator
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.AvatarStack
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.Face
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.PictureMenu
import uk.co.gitwork.foundry.ui.PictureSource
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.inlineMarkdown
import uk.co.gitwork.foundry.ui.pageBarColours
import uk.co.gitwork.foundry.ui.rememberPictureSource
import uk.co.gitwork.foundry.ui.shareText
import uk.co.gitwork.foundry.work.kept

/** What's open over a task's page. Kept with the page, so turning the phone doesn't close what's being written. */
@Serializable
private sealed interface Over {
    @Serializable data class Form(val task: ClientTask) : Over
    @Serializable data object Block : Over
    @Serializable data object Flag : Over
    @Serializable data object Reply : Over
    @Serializable data object Delete : Over
    @Serializable data class DeleteSubtask(val task: ClientTask) : Over
    @Serializable data class Picture(val picture: TaskAttachment) : Over
}

/** One client task: where it's got to, what it is, and what's been said about it. In its client's colours. */
@Composable
fun TaskPage(route: TaskRoute) {
    val app = LocalApp.current
    val model = viewModel(key = route.id) { TaskModel(app, route.id) }
    val client = app.clientBook.find(route.clientSlug)
    ClientTheme(client?.name ?: model.task?.client?.name.orEmpty(), app.api.absoluteUrl(client?.logoUrl), client?.brandColour) { TaskContent(route, model) }
}

@Composable
private fun TaskContent(route: TaskRoute, model: TaskModel) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var over by rememberSaveable(stateSaver = kept<Over?>()) { mutableStateOf(null) }
    val task = model.task

    LifecycleResumeEffect(model) {
        val loading = scope.launch {
            // Opened from a notification, nothing has asked for the clients yet, and their logo colours the page.
            if (app.clientBook.find(route.clientSlug) == null) launch { app.clientBook.refresh() }
            model.load()
        }
        onPauseOrDispose { loading.cancel() }
    }
    LaunchedEffect(model.failure) { model.failure?.let { model.failure = null; scope.launch { snackbar.showSnackbar(it) } } }
    LaunchedEffect(model.isGone) { if (model.isGone) navigator.back() }

    val pictures = rememberPictureSource(model::attach)

    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    val list = rememberLazyListState()
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { ClientLine(route, model) }, navigationIcon = { BackButton(navigator::back) }, colors = pageBarColours(), scrollBehavior = scroll,
                actions = {
                    if (task != null) {
                        IconButton({ over = Over.Form(task) }) { Icon(Icons.Rounded.Edit, "Edit task") }
                        OverflowMenu(menu(task, model, app, navigator, context) { over = it })
                    }
                },
            )
        },
        bottomBar = { if (task != null) CommentBar(model) { scope.launch { list.animateScrollToItem(Int.MAX_VALUE / 2) } } },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = FoundryTheme.page,
    ) { padding ->
        val detail = model.detail
        val error = model.loadFailure
        when {
            detail != null -> Refreshable(model::load, Modifier.padding(top = padding.calculateTopPadding())) {
                LazyColumn(state = list, contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp)) { task(detail, model, pictures) { over = it } }
            }
            error != null -> EmptyState("Couldn\u2019t load this task", error.message, Modifier.padding(padding), action = "Try again") { scope.launch { model.load() } }
            else -> LoadingState(Modifier.padding(padding))
        }
    }

    if (task != null) Overlay(over, task, model) { over = null }
}

@Composable
private fun ClientLine(route: TaskRoute, model: TaskModel) {
    val app = LocalApp.current
    val client = app.clientBook.find(route.clientSlug)
    val name = client?.name ?: model.task?.client?.name ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ClientMark(name, app.api.absoluteUrl(client?.logoUrl), client?.brandColour, size = 28.dp)
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The page closes behind an archived task, so the way back is the app's to offer. */
private fun AppModel.offerUnarchive(task: ClientTask) = viewModelScope.launch {
    if (!snackbar.offersUndo("Archived")) return@launch
    try { TaskNews.changed(api.send(TasksApi.update(task.id, TaskPatch(archived = false))), from = this@offerUnarchive) }
    catch (failure: ApiError) { snackbar.showSnackbar(failure.message) }
}

private fun menu(task: ClientTask, model: TaskModel, app: AppModel, navigator: Navigator, context: Context, open: (Over) -> Unit): List<MenuAction> = buildList {
    if (app.me?.canUseDispatch == true) add(MenuAction("Ask Dispatch") { app.askDispatch(navigator, task.client.slug, task.client.name, task.id) })
    add(if (task.flag == null) MenuAction("Flag for follow-up") { open(Over.Flag) } else MenuAction("Clear flag") { model.unflag() })
    add(if (!task.isBlocked) MenuAction("Mark blocked") { open(Over.Block) } else MenuAction("Clear block") { model.unblock() })
    val address = "/app/portal/${task.client.slug}/tasks?task=${task.id}"
    add(MenuAction("Share", group = 1) { shareText(context, app.api.absoluteUrl(address).orEmpty(), task.title) })
    add(MenuAction("Open on the web", group = 1) { openWeb(context, address) })
    // A subtask lives on its parent's page, so it isn't archived on its own.
    if (task.parentId == null) add(MenuAction(if (task.archivedAt == null) "Archive" else "Restore to board", group = 2) { model.archive(); if (task.archivedAt == null) app.offerUnarchive(task) })
    add(MenuAction("Delete", destructive = true, group = 2) { open(Over.Delete) })
}

private fun LazyListScope.task(detail: TaskDetail, model: TaskModel, source: PictureSource, open: (Over) -> Unit) {
    val task = detail.task
    item(key = "title") { Heading(task, model) }
    if (task.isBlocked) item(key = "blocked") { BlockedCard(task, model) { open(Over.Block) } }
    task.flag?.let { flag ->
        item(key = "flag") {
            Notice("Flagged" + flag.by?.let { " by ${it.name}" }.orEmpty(), flag.note, FoundryTheme.severity.warning) {
                TextButton(model::unflag) { Text("Clear flag") }
            }
        }
    }
    item(key = "facts") { TaskFacts(task) { open(Over.Form(task)) } }
    if (!task.description.isNullOrBlank()) {
        header("Description")
        item(key = "description") { Prose(task.description.orEmpty()) }
    }
    if (!task.acceptanceCriteria.isNullOrBlank()) {
        header("Acceptance criteria")
        item(key = "criteria") { Prose(task.acceptanceCriteria.orEmpty()) }
    }
    if (model.feedback.isNotEmpty() || task.itemType != null) {
        val thread = model.feedback
        header("Client feedback")
        group(thread, key = { "feedback:${it.id}" }) { entry, position -> FeedbackRow(entry, RowPosition(position.index, thread.size + 1)) }
        item(key = "reply") {
            GroupRow(
                if (thread.isEmpty()) "Write to client" else "Reply to client", position = RowPosition(thread.size, thread.size + 1),
                supporting = if (thread.isEmpty()) "Nothing from the client yet." else null,
            ) { open(Over.Reply) }
        }
    }
    if (task.parentId == null) {
        val subtasks = detail.subtasks
        header(if (subtasks.isEmpty()) "Subtasks" else "Subtasks \u00B7 ${subtasks.count { it.status == TaskStatus.DONE }} of ${subtasks.size}", key = "header:subtasks")
        group(subtasks, key = { "subtask:${it.id}" }) { subtask, position ->
            SubtaskRow(subtask, RowPosition(position.index, subtasks.size + 1), model, open)
        }
        item(key = "add-subtask") { AddSubtask(RowPosition(subtasks.size, subtasks.size + 1), model) }
    }
    header("Pictures")
    item(key = "pictures") { Pictures(detail.attachments, model, source) { open(Over.Picture(it)) } }
    header(if (detail.comments.isEmpty()) "Comments" else "Comments \u00B7 ${detail.comments.size}", key = "header:comments")
    if (detail.comments.isEmpty()) item(key = "no-comments") { GroupNote("No comments yet. They\u2019re for the team; the client doesn\u2019t see them.") }
    group(detail.comments, key = { "comment:${it.id}" }) { comment, position ->
        val api = LocalApp.current.api
        val name = comment.author?.name ?: "Foundry"
        Said(name, listOfNotNull(name, said(comment.createdAt)).joinToString(" \u00B7 "), comment.displayBody, position) {
            Avatar(name, api.absoluteUrl(comment.author?.avatarUrl), size = 36.dp)
        }
    }
}

private fun said(at: String): String? = TimestampSerializer.parse(at)?.let { Dates.ago(it) }

@Composable
private fun Heading(task: ClientTask, model: TaskModel) {
    var choosing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin + 4.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
        Text(task.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Box {
                val lane = model.lanes.firstOrNull { it.id == model.laneId }
                FilledTonalButton({ choosing = true }, contentPadding = PaddingValues(start = 20.dp, end = 12.dp)) {
                    Text(lane?.label ?: task.status.label)
                    Icon(Icons.Rounded.ArrowDropDown, "Change column", Modifier.padding(start = 4.dp))
                }
                ChoiceMenu(choosing, { choosing = false }, lane, model.lanes, { it.label }, model::move)
            }
            if (task.itemType != null) PublicMark()
            if (task.archivedAt != null) Text("Archived", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Something that wants attention before the rest of the page. */
@Composable
private fun Notice(title: String, text: String?, colour: Color, actions: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 6.dp).clip(MaterialTheme.shapes.large).background(FoundryTheme.card)
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = colour)
        if (!text.isNullOrBlank()) Text(text, style = MaterialTheme.typography.bodyLarge)
        // Moved out by the buttons' own padding, so their words line up with the text above.
        FlowRow(Modifier.offset(x = (-12).dp)) { actions() }
    }
}

@Composable
private fun BlockedCard(task: ClientTask, model: TaskModel, onEdit: () -> Unit) {
    val answered = !task.blockedResponse.isNullOrBlank()
    Notice(
        if (answered) "The client replied" else "Waiting on the client",
        if (answered) "${task.blockedResponse}\n\nYou asked: ${task.blockedReason}" else task.blockedReason,
        if (answered) FoundryTheme.severity.success else FoundryTheme.severity.danger,
    ) {
        TextButton(model::unblock) { Text("Clear block") }
        TextButton(onEdit) { Text("Edit request") }
    }
}

private class TaskFact(val label: String, val value: String, val isLate: Boolean = false, val opensForm: Boolean = true)

private fun facts(task: ClientTask): List<TaskFact> = buildList {
    val due = task.dueOn
    add(TaskFact("Due", due?.let { Dates.day(it) } ?: "No date", isLate = task.isOverdue(LocalDate.now())))
    TaskPriority.entries.firstOrNull { it.name == task.priority }?.let { add(TaskFact("Priority", it.label)) }
    task.release?.let { add(TaskFact("Release", listOfNotNull(it.number.ifEmpty { null }, it.name).joinToString(" \u00B7 "))) }
    val signOff = when (task.clientSignOff) {
        "approved" -> "Approved"
        "go_ahead" -> "Go ahead given"
        "changes_requested" -> "Changes requested"
        else -> null
    }
    signOff?.let { add(TaskFact("Client sign-off", it, opensForm = false)) }
    task.featureBlock?.let { add(TaskFact("Category", it.name)) }
    task.productCard?.let { add(TaskFact("Delivers", it.title, opensForm = false)) }
    task.estimateHours?.let { add(TaskFact("Estimate", if (it == 1.0) "1 hour" else "${hours(it)} hours")) }
    TaskLabel.entries.firstOrNull { it.name == task.label }?.let { add(TaskFact("Label", it.label)) }
}

/** The short facts. Tapping one you can change opens the form. */
@Composable
private fun TaskFacts(task: ClientTask, onEdit: () -> Unit) {
    val api = LocalApp.current.api
    val facts = facts(task)
    val isLarge = LocalDensity.current.fontScale >= 1.5f
    Column(Modifier.padding(top = 8.dp)) {
        GroupRow(
            "Assigned", position = RowPosition(0, facts.size + 1), supporting = task.assignees.joinToString { it.name }.ifEmpty { "No one" },
            trailing = { AvatarStack(task.assignees.map { Face(it.name, api.absoluteUrl(it.avatarUrl)) }, size = 36.dp) }, onClick = onEdit,
        )
        facts.forEachIndexed { index, fact ->
            val value = @Composable {
                Text(
                    fact.value, style = MaterialTheme.typography.bodyMedium,
                    color = if (fact.isLate) FoundryTheme.severity.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Beside each other while both fit; large text puts the value underneath.
            GroupRow(
                position = RowPosition(index + 1, facts.size + 1), onClick = if (fact.opensForm) onEdit else null,
                supporting = value.takeIf { isLarge }, trailing = value.takeIf { !isLarge }?.let { { Box(Modifier.widthIn(max = 220.dp)) { it() } } },
            ) { Text(fact.label) }
        }
    }
}

@Composable
private fun Prose(markdown: String) {
    Box(Modifier.fillMaxWidth().padding(horizontal = PageMargin).clip(MaterialTheme.shapes.large).background(FoundryTheme.card).padding(16.dp)) { MarkdownText(markdown) }
}

/** Something a person said: their face, who and when, and the words. */
@Composable
private fun Said(name: String, line: String, body: String?, position: RowPosition, verdict: (@Composable () -> Unit)? = null, face: @Composable () -> Unit) {
    GroupRow(position = position, leading = face, overline = { Text(line) }, supporting = if (body.isNullOrBlank()) null else verdict) {
        if (body.isNullOrBlank()) verdict?.invoke() ?: Text(name) else Text(inlineMarkdown(body))
    }
}

@Composable
private fun FeedbackRow(entry: TaskFeedback, position: RowPosition) {
    val severity = FoundryTheme.severity
    val verdict = when (entry.kind) {
        "approved" -> "Approved" to severity.success
        "go_ahead" -> "Go ahead given" to severity.success
        "changes_requested" -> "Changes requested" to severity.warning
        else -> null
    }
    Said(
        entry.authorName, listOfNotNull(entry.authorName, if (entry.isFromClient) "Client" else "Team", said(entry.createdAt)).joinToString(" \u00B7 "), entry.body, position,
        verdict?.let { (words, colour) -> { Text(words, color = colour, style = MaterialTheme.typography.labelLarge) } },
    ) { Avatar(entry.authorName, null, size = 36.dp) }
}

@Composable
private fun SubtaskRow(subtask: ClientTask, position: RowPosition, model: TaskModel, open: (Over) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val isDone = subtask.status == TaskStatus.DONE
    Box {
        GroupRow(
            position = position, leading = { Checkbox(isDone, { model.tick(subtask) }, Modifier.semantics { contentDescription = "Done: ${subtask.title}" }) },
            onLongClick = { menu = true }, onLongClickLabel = "More options", onClick = { open(Over.Form(subtask)) },
        ) {
            Text(
                subtask.title, textDecoration = if (isDone) TextDecoration.LineThrough else null,
                color = if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
            )
        }
        ActionMenu(menu, { menu = false }, listOf(
            MenuAction("Edit") { open(Over.Form(subtask)) },
            MenuAction("Delete", destructive = true, group = 1) { open(Over.DeleteSubtask(subtask)) },
        ))
    }
}

/** Typed straight into the list. It stays ready for the next one. */
@Composable
private fun AddSubtask(position: RowPosition, model: TaskModel) {
    val text = rememberTextFieldState()
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val add = {
        val title = text.text.trim().toString()
        if (title.length > 200) model.failure = "Keep a subtask under 200 characters."
        else if (title.isNotEmpty() && !adding) {
            adding = true
            scope.launch {
                if (model.addSubtask(title)) text.clearText()
                adding = false
            }
        }
    }
    GroupRow(position = position, leading = {
        if (adding) LoadingIndicator(Modifier.size(24.dp)) else Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary)
    }) {
        BasicTextField(
            text, Modifier.fillMaxWidth(), textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), onKeyboardAction = { add() },
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
            decorator = { field ->
                if (text.text.isEmpty()) Text("Add a subtask", color = MaterialTheme.colorScheme.onSurfaceVariant)
                field()
            },
        )
    }
}

@Composable
private fun Pictures(pictures: List<TaskAttachment>, model: TaskModel, source: PictureSource, onOpen: (TaskAttachment) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(pictures, key = { it.id }) { picture ->
            AsyncImage(
                model.pictureUrl(picture, small = true), picture.filename ?: "Picture",
                Modifier.animateItem().size(104.dp).clip(shape).background(FoundryTheme.card).clickable { onOpen(picture) }, contentScale = ContentScale.Crop,
            )
        }
        item(key = "add") {
            Box(Modifier.animateItem().size(104.dp).clip(shape).background(FoundryTheme.card).clickable(!model.isUploading, onClick = source::open), Alignment.Center) {
                if (model.isUploading) LoadingIndicator(Modifier.size(40.dp))
                else Icon(Icons.Rounded.AddPhotoAlternate, "Add a picture", tint = MaterialTheme.colorScheme.primary)
                PictureMenu(source)
            }
        }
    }
}

@Composable
private fun Overlay(over: Over?, task: ClientTask, model: TaskModel, close: () -> Unit) {
    when (over) {
        null -> {}
        is Over.Form -> TaskForm(TaskFormMode.Edit(over.task), close) { if (it.id == task.id) model.keep(it) else model.keepSubtask(it) }
        Over.Block -> WordsForm(
            if (task.isBlocked) "Edit request" else "Mark blocked", "Save", "What do we need from ${task.client.name}?", task.blockedReason.orEmpty(), 2_000,
            "The client sees this in their wiki, under Requests, and can reply there.", close, onSave = model::block,
        )
        Over.Flag -> WordsForm("Flag for follow-up", "Flag", "Note", "", 500, "The whole team sees the flag and your note.", close, isOptional = true, onSave = model::flag)
        Over.Reply -> WordsForm("Write to client", "Send", "Message", "", 4_000, "${task.client.name} sees this on their board.", close, onSave = model::replyToClient)
        Over.Delete -> ConfirmDialog(
            "Delete this task?", "Its subtasks, comments and pictures go too, for everyone. This can\u2019t be undone; archiving can.", "Delete", onDismiss = close,
        ) { close(); model.delete() }
        is Over.DeleteSubtask -> ConfirmDialog("Delete this subtask?", over.task.title, "Delete", onDismiss = close) { close(); model.deleteSubtask(over.task) }
        is Over.Picture -> TaskPictureViewer(over.picture, model, close)
    }
}

/** One box of words and who will read them. */
@Composable
private fun WordsForm(
    title: String, saveLabel: String, label: String, start: String, limit: Int, note: String,
    onDismiss: () -> Unit, isOptional: Boolean = false, onSave: suspend (String) -> String?,
) {
    var text by rememberSaveable { mutableStateOf(start) }
    val clean = text.trim()
    val isLong = clean.length > limit
    FormScreen(title, saveLabel, onDismiss, edited = clean != start, canSave = (isOptional || clean.isNotEmpty()) && !isLong, onSave = { onSave(clean) }) {
        TextFieldRow(
            label, text, { text = it }, singleLine = false, minLines = 5, isError = isLong,
            supporting = if (isLong) "Keep it under ${"%,d".format(limit)} characters." else note,
        )
    }
}
