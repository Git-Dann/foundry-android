package uk.co.gitwork.foundry.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import uk.co.gitwork.foundry.core.model.NoteFilter
import uk.co.gitwork.foundry.core.model.Notes
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.recorder.CaptureMode
import uk.co.gitwork.foundry.core.recorder.CaptureStatus
import uk.co.gitwork.foundry.core.recorder.SpeechPack
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.AccountButton
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.MenuButton
import uk.co.gitwork.foundry.shell.NoteRoute
import uk.co.gitwork.foundry.shell.RecorderRoute
import uk.co.gitwork.foundry.ui.ActionRow
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ClientPickerSheet
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SearchPage
import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header

@Composable
internal fun notesModel(): NotesModel = sessionModel { NotesModel(it) }

/** Notes: what you've recorded, newest first, and the button that records more. */
@Composable
internal fun NotesScreen() {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val model = notesModel()
    val starter = rememberRecordStarter()
    val installed by app.recordings.packs.installed.collectAsStateWithLifecycle()
    val sending by app.recordings.sending.collectAsStateWithLifecycle()
    val hasSpeech = SpeechPack.TRANSCRIPTION in installed
    val items = model.items(hasSpeech, sending)
    val list = rememberLazyListState()
    val lifecycle = LocalLifecycleOwner.current
    var deleting by remember { mutableStateOf<NoteItem?>(null) }
    var filing by remember { mutableStateOf<NoteItem?>(null) }
    var settingUp by remember { mutableStateOf(false) }

    LifecycleResumeEffect(model) {
        val work = scope.launch { model.refresh() }
        onPauseOrDispose { work.cancel() }
    }
    LaunchedEffect(model.isWaiting) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (model.isWaiting) { delay(8_000); model.refresh() } }
    }
    LaunchedEffect(app.clientBook) { if (app.clientBook.clients == null) app.clientBook.refresh() }
    LaunchedEffect(app.wantsRecording) { if (app.wantsRecording) { app.wantsRecording = false; starter.start() } }
    LaunchedEffect(navigator.reselected) { if (navigator.reselected > 0) list.animateScrollToItem(0) }
    ErrorSnackbar(model.error) { model.error = null }
    // On a wide screen the recorder is beside this, and it goes on to the note itself.
    if (navigator.current != RecorderRoute) WhenStopped()

    SearchPage(
        "Search notes", model.query, { model.query = it }, navigator::back,
        navigationIcon = { MenuButton() }, actions = { AccountButton() },
        floatingActionButton = { RecordButton(starter) },
    ) { padding ->
        val state = model.state
        val nothingYet = items.isEmpty() && model.query.isBlank() && model.filter == NoteFilter.ALL
        Refreshable({ model.refresh() }, Modifier.padding(top = padding.calculateTopPadding())) {
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 8.dp, bottom = padding.calculateBottomPadding() + 96.dp)) {
                if (!hasSpeech && model.query.isBlank()) item("speech") { SpeechRow { settingUp = true } }
                if (!nothingYet) {
                    item("filters") {
                        LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(NoteFilter.entries) { FilterChip(it == model.filter, { model.filter = it }, { Text(it.label) }) }
                        }
                    }
                }
                when {
                    items.isNotEmpty() -> items.groupBy { Notes.day(it.at) }.forEach { (day, notes) ->
                        header(Dates.day(day), key = "day:$day")
                        group(notes, { it.id }) { item, position ->
                            Row(item, position, onDelete = { deleting = item }, onFile = { filing = item }.takeIf { item.local?.isRecording != true }) {
                                navigator.open(if (item.local?.isRecording == true) RecorderRoute else NoteRoute(item.id))
                            }
                        }
                    }
                    state is Loadable.Loading -> item("loading") { LoadingState(Modifier.fillParentMaxHeight(0.6f)) }
                    state is Loadable.Failed -> item("failed") {
                        EmptyState("Couldn\u2019t load your notes", state.error.message, Modifier.fillParentMaxHeight(0.6f), action = "Try again") { scope.launch { model.refresh() } }
                    }
                    nothingYet -> item("empty") {
                        EmptyState(
                            "No notes yet", "Record a meeting or a thought. Foundry writes it up, with the decisions and what to do next.",
                            Modifier.fillParentMaxHeight(0.6f), icon = Icons.Rounded.Mic,
                        )
                    }
                    else -> item("none") {
                        EmptyState(
                            if (model.query.isNotBlank()) "Nothing found" else if (model.filter == NoteFilter.FILED) "Nothing filed yet" else "Everything is filed",
                            modifier = Modifier.fillParentMaxHeight(0.6f),
                        )
                    }
                }
            }
        }
    }

    deleting?.let { DeleteNoteDialog({ deleting = null }) { deleting = null; model.delete(it) } }
    filing?.let { item ->
        ClientPickerSheet(
            "File to", item.client?.slug, { filing = null }, first = "Not filed".takeIf { item.client != null }, onFirst = { model.file(item, null) },
        ) { model.file(item, TaskClientRef(it.id, it.name, it.slug)) }
    }
    if (settingUp) SpeechSheet { settingUp = false }
}

@Composable
private fun Row(item: NoteItem, position: RowPosition, onDelete: () -> Unit, onFile: (() -> Unit)?, onOpen: () -> Unit) {
    val app = LocalApp.current
    ActionRow(
        position,
        start = onFile?.let { SwipeAction(if (item.client == null) "File to a client" else "Change client", Icons.Rounded.FolderOpen, run = it) },
        end = SwipeAction("Delete", Icons.Rounded.Delete, destructive = true, run = onDelete),
    ) { menu ->
        GroupRow(
            position = position,
            supporting = {
                val state = item.state
                val about = listOfNotNull(Dates.time(item.at), Notes.length(item.lengthMs).takeIf { item.lengthMs > 0 && item.local?.isRecording != true }).joinToString(" \u00B7 ")
                Column {
                    Text(about)
                    if (state != null) Text(state, color = if (item.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    else item.summary?.trim()?.takeIf { it.isNotEmpty() }?.let { Text(it.lineSequence().first(), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            },
            trailing = item.client?.let { client ->
                {
                    val known = app.clientBook.find(client.slug)
                    ClientMark(client.name, app.api.absoluteUrl(known?.logoUrl), known?.brandColour, Modifier.semantics { contentDescription = client.name }, size = 32.dp)
                }
            },
            onLongClick = menu, onLongClickLabel = "More", onClick = onOpen,
        ) { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
internal fun DeleteNoteDialog(onDismiss: () -> Unit, onDelete: () -> Unit) = ConfirmDialog(
    "Delete this note?", "The recording, its transcript and everything written from it go. This can\u2019t be undone.", "Delete", onDismiss = onDismiss, onConfirm = onDelete,
)

/** Records with one tap, the same kind as last time. The arrow has the other kinds. While one is going it's the way back to it. */
@Composable
private fun RecordButton(starter: RecordStarter) {
    val engine = LocalApp.current.recordings.engine
    val navigator = LocalNavigator.current
    val status by engine.status.collectAsStateWithLifecycle()
    val active = status as? CaptureStatus.Active
    if (active != null) {
        SmallExtendedFloatingActionButton(
            { navigator.open(RecorderRoute) }, Modifier.semantics { contentDescription = "Go to the recording" },
            containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ) {
            Icon(if (active.isPaused) Icons.Rounded.Pause else Icons.Rounded.FiberManualRecord, null)
            Text(Notes.clock(active.elapsedMs), Modifier.padding(start = 8.dp))
        }
        return
    }
    var choosing by remember { mutableStateOf(false) }
    val height = ButtonDefaults.MediumContainerHeight
    SplitButtonLayout(
        leadingButton = {
            SplitButtonDefaults.LeadingButton(
                { starter.start() }, Modifier.heightIn(min = height), shapes = SplitButtonDefaults.leadingButtonShapesFor(height),
                contentPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(height),
            ) {
                Icon(Icons.Rounded.Mic, null, Modifier.size(ButtonDefaults.iconSizeFor(height)))
                Text("Record", Modifier.padding(start = ButtonDefaults.iconSpacingFor(height)), style = ButtonDefaults.textStyleFor(height))
            }
        },
        trailingButton = {
            SplitButtonDefaults.TrailingButton(
                choosing, { choosing = it }, Modifier.heightIn(min = height).semantics { contentDescription = "What kind"; stateDescription = starter.mode.label },
                shapes = SplitButtonDefaults.trailingButtonShapesFor(height), contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(height),
            ) { Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(SplitButtonDefaults.trailingButtonIconSizeFor(height))) }
            ChoiceMenu(choosing, { choosing = false }, starter.mode, CaptureMode.entries, { it.label }) { choosing = false; starter.start(it) }
        },
    )
}
