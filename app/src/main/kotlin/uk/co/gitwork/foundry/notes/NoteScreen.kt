package uk.co.gitwork.foundry.notes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.Note
import uk.co.gitwork.foundry.core.model.NoteAction
import uk.co.gitwork.foundry.core.model.NoteStatus
import uk.co.gitwork.foundry.core.model.Notes
import uk.co.gitwork.foundry.core.model.NotesApi
import uk.co.gitwork.foundry.core.model.SpokenEntry
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.line
import uk.co.gitwork.foundry.core.model.state
import uk.co.gitwork.foundry.core.recorder.SpeechPack
import uk.co.gitwork.foundry.core.recorder.Stage
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.AskNoteRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ClientPickerSheet
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EitherButtons
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.SheetButtons
import uk.co.gitwork.foundry.ui.SnackbarMessage
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.shareText
import uk.co.gitwork.foundry.work.tasks.TaskForm
import uk.co.gitwork.foundry.work.tasks.TaskFormMode
import uk.co.gitwork.foundry.work.tasks.TaskNews
import java.time.ZoneId

/** What's open over a note. */
private sealed interface Over {
    data object Rename : Over
    data object File : Over
    data object Delete : Over
    data class Action(val item: NoteAction) : Over
    data class NewTask(val item: NoteAction) : Over
    data class Voice(val speaker: Note.Speaker) : Over
}

/** One recording: what came of it, what was said, and the sound of it. In its client's colours once it's filed. */
@Composable
internal fun NoteScreen(id: String) {
    val app = LocalApp.current
    val list = notesModel()
    val model = viewModel(key = "note:$id") { NoteModel(app, list, id) }
    val client = model.client
    if (client == null) return NoteContent(model)
    val known = app.clientBook.find(client.slug)
    ClientTheme(client.name, app.api.absoluteUrl(known?.logoUrl), known?.brandColour) { NoteContent(model) }
}

@Composable
private fun NoteContent(model: NoteModel) {
    val app = LocalApp.current
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    val installed by app.recordings.packs.installed.collectAsStateWithLifecycle()
    val sending by app.recordings.sending.collectAsStateWithLifecycle()
    var over by remember { mutableStateOf<Over?>(null) }
    var showsTranscript by rememberSaveable { mutableStateOf(false) }
    var settingUp by remember { mutableStateOf(false) }
    val note = model.note
    val pending = model.pending
    val transcript = model.transcript
    val sound = model.sound
    val player = sound?.let { rememberNotePlayer(it, model.lengthMs) }
    val rows = rememberLazyListState()

    LaunchedEffect(model) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.follow() } }
    LaunchedEffect(app.clientBook) { if (app.clientBook.clients == null) app.clientBook.refresh() }
    ErrorSnackbar(model.error) { model.error = null }
    SnackbarMessage(player?.problem) { player?.problem = null }

    val current by remember(player, transcript) { derivedStateOf { player?.takeIf { it.isPlaying || it.positionMs > 0 }?.let { Notes.lineAt(transcript, it.positionMs) } ?: -1 } }

    DetailPage(
        model.title, navigator::back,
        subtitle = listOfNotNull(model.at?.let { Dates.dayAndTime(it) }, Notes.length(model.lengthMs).takeIf { model.lengthMs > 0 }).joinToString(" \u00B7 "),
        actions = {
            OverflowMenu(listOfNotNull(
                MenuAction("Rename", Icons.Rounded.Edit) { over = Over.Rename },
                MenuAction(if (model.client == null) "File to a client" else "Change client", Icons.Rounded.FolderOpen) { over = Over.File },
                note?.takeIf { it.summary != null || it.transcriptData.isNotEmpty() }?.let { n ->
                    MenuAction("Share", Icons.Rounded.Share) { shareText(context, if (showsTranscript) n.transcriptText() else n.shareText(), n.title) }
                },
                MenuAction("Delete", Icons.Rounded.Delete, destructive = true, group = 1) { over = Over.Delete },
            ))
        },
        floatingActionButton = {
            if (note != null && note.transcriptData.isNotEmpty() && app.me?.canUseDispatch == true) {
                SmallExtendedFloatingActionButton({ navigator.open(AskNoteRoute(note.id, note.title)) }) {
                    Icon(Icons.Rounded.Forum, null)
                    Text("Ask", Modifier.padding(start = 8.dp))
                }
            }
        },
        bottomBar = { if (player != null) PlayerBar(player) },
    ) { padding ->
        Refreshable({ model.load() }, Modifier.padding(top = padding.calculateTopPadding())) {
            LazyColumn(Modifier.fillMaxSize(), rows, contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 96.dp)) {
                item("client") {
                    Column(Modifier.padding(horizontal = PageMargin).padding(bottom = 8.dp)) {
                        FilingChip(model.client?.name, model.client?.slug) { over = Over.File }
                        if (model.client == null) {
                            Text("Only you can see this until you file it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                val staged = model.staged
                if (staged != null) item("stage") {
                    val stage = Stage.of(staged, SpeechPack.TRANSCRIPTION in installed, sending == staged.id)
                    StageRow(stage, onAgain = model::tryAgain, onSetUp = { settingUp = true })
                } else note?.status?.state?.let { state ->
                    item("state") {
                        val canRetry = state.failed && app.me?.canGenerateAi == true
                        Progress(state.label, note.summaryError ?: state.detail, state.failed, null, model.isRetrying || note.status == NoteStatus.TRANSCRIBED, ("Try again" to model::tryAgain).takeIf { canRetry })
                    }
                }
                when {
                    note == null && pending == null && model.failure != null -> item("failed") {
                        EmptyState("Couldn\u2019t open this note", model.failure?.message, Modifier.fillParentMaxHeight(0.5f), action = "Try again") { scope.launch { model.load() } }
                    }
                    note == null && pending == null -> item("loading") { LoadingState(Modifier.fillParentMaxHeight(0.5f)) }
                    else -> {
                        val hasSummary = note?.summary != null || !note?.actionItems.isNullOrEmpty() || !note?.decisions.isNullOrEmpty()
                        if (hasSummary && transcript.isNotEmpty()) item("which") {
                            Column(Modifier.padding(vertical = 8.dp)) { EitherButtons("Summary", "Transcript", showsTranscript) { showsTranscript = it } }
                        }
                        if (hasSummary && !showsTranscript) summary(note!!, model, onOpen = { over = Over.Action(it) })
                        else transcript(transcript, note?.speakers.orEmpty(), current, onVoice = { over = Over.Voice(it) }, onLine = player?.let { p -> { line -> p.playFrom(line.startMs) } })
                        if (!showsTranscript) bookmarks(model.bookmarks, onPlay = player?.let { p -> { at -> p.playFrom(at) } })
                        if (transcript.isNotEmpty()) item("check") { GroupNote("Check names and numbers before you rely on them.") }
                    }
                }
            }
        }
    }

    // The line being spoken stays in view, as long as the transcript is what's showing.
    LaunchedEffect(current) {
        if (current < 0 || player?.isPlaying != true) return@LaunchedEffect
        val key = "line:$current"
        val shown = rows.layoutInfo.visibleItemsInfo
        if (shown.none { it.key.toString().startsWith("line:") } || shown.any { it.key == key }) return@LaunchedEffect
        val first = shown.first { it.key.toString().startsWith("line:") }
        rows.animateScrollToItem((first.index + current - first.key.toString().removePrefix("line:").toInt()).coerceAtLeast(0))
    }

    val close = { over = null }
    when (val now = over) {
        null -> Unit
        Over.Rename -> NameSheet("Rename", "Title", model.title, NotesApi.TITLE_MAX, close) { model.rename(it) }
        is Over.Voice -> NameSheet("Who is ${now.speaker.name}?", "Name", now.speaker.name.takeUnless { it.startsWith("Speaker ") }.orEmpty(), NotesApi.NAME_MAX, close) { model.nameSpeaker(now.speaker.voice, it) }
        Over.File -> ClientPickerSheet("File to", model.client?.slug, close, first = "Not filed".takeIf { model.client != null }, onFirst = { model.file(null) }) {
            model.file(TaskClientRef(it.id, it.name, it.slug))
        }
        Over.Delete -> DeleteNoteDialog(close) { close(); scope.launch { if (model.delete()) navigator.back() } }
        is Over.Action -> FoundrySheet(close, now.item.name) { shut ->
            val about = listOfNotNull(now.item.owner, now.item.dueDate?.let { "due " + Dates.day(it.atZone(ZoneId.systemDefault()).toLocalDate()) }).joinToString(", ")
            now.item.detail?.let { Text(it, Modifier.padding(horizontal = PageMargin + 8.dp), style = MaterialTheme.typography.bodyLarge) }
            if (about.isNotEmpty()) Text(about, Modifier.padding(horizontal = PageMargin + 8.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SheetButtons("Make a task", { over = Over.NewTask(now.item) }, if (now.item.done) "Not done" else "Mark as done", onSecondary = { model.setDone(now.item, !now.item.done); shut() })
        }
        is Over.NewTask -> TaskForm(
            TaskFormMode.New(model.client, start = TaskFormMode.Start(now.item.name, now.item.detail.orEmpty(), now.item.dueDate?.atZone(ZoneId.systemDefault())?.toLocalDate())), close,
        ) { TaskNews.changed(it, from = Unit) }
    }
    if (settingUp) SpeechSheet { settingUp = false }
}

/** Who it's filed to, and the way to change that. */
@Composable
internal fun FilingChip(name: String?, slug: String?, onClick: () -> Unit) {
    val app = LocalApp.current
    val known = slug?.let { app.clientBook.find(it) }
    AssistChip(
        onClick, { Text(name ?: "File to a client") },
        leadingIcon = {
            if (name == null) Icon(Icons.Rounded.FolderOpen, null, Modifier.size(AssistChipDefaults.IconSize))
            else ClientMark(name, app.api.absoluteUrl(known?.logoUrl), known?.brandColour, size = 20.dp)
        },
    )
}

@Composable
private fun StageRow(stage: Stage, onAgain: () -> Unit, onSetUp: () -> Unit) = Progress(
    stage.label, stage.detail, stage.failed,
    percent = when (stage) { is Stage.Transcribing -> stage.percent; is Stage.Uploading -> stage.percent; else -> null },
    isWorking = stage is Stage.WritingSummary,
    action = when {
        stage is Stage.NeedsSpeech -> "Set up transcripts" to onSetUp
        stage.failed -> "Try again" to onAgain
        else -> null
    },
)

/** Where it's got to, while it isn't finished. */
@Composable
private fun Progress(label: String, detail: String, failed: Boolean, percent: Int?, isWorking: Boolean, action: Pair<String, () -> Unit>?) = GroupRow(
    modifier = Modifier.padding(vertical = 8.dp),
    supporting = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(detail)
            if (percent != null) LinearWavyProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth())
            if (action != null) TextButton(action.second, contentPadding = PaddingValues(0.dp)) { Text(action.first) }
        }
    },
    trailing = if (isWorking) ({ LoadingIndicator(Modifier.size(32.dp)) }) else null,
) { Text(label, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }

private fun LazyListScope.summary(note: Note, model: NoteModel, onOpen: (NoteAction) -> Unit) {
    note.summary?.let { item("summary") { MarkdownText(it, Modifier.padding(horizontal = PageMargin + 4.dp, vertical = 8.dp)) } }
    if (note.actionItems.isNotEmpty()) {
        header("To do")
        group(note.actionItems, { it.id }) { item, position ->
            GroupRow(
                position = position,
                leading = { Checkbox(item.done, { model.setDone(item, it) }, Modifier.semantics { contentDescription = item.name }) },
                supporting = listOfNotNull(item.owner, item.dueDate?.let { "Due " + Dates.day(it.atZone(ZoneId.systemDefault()).toLocalDate()) })
                    .joinToString(" \u00B7 ").takeIf { it.isNotEmpty() }?.let { { Text(it) } },
                onClick = { onOpen(item) },
            ) {
                Text(
                    item.name, textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
    lines("Decisions", note.decisions)
    lines("Dates", note.analysis?.dates.orEmpty().map { it.line })
    lines("Follow-ups", note.analysis?.followUps.orEmpty().map { it.text })
    lines("Open questions", note.analysis?.openQuestions.orEmpty().map { it.text })
}

/** When each was, and what was being said. They play from there while there's sound to play. */
private fun LazyListScope.bookmarks(bookmarks: List<Note.Bookmark>, onPlay: ((Long) -> Unit)?) {
    if (bookmarks.isEmpty()) return
    header("Bookmarks")
    group(bookmarks) { mark, position ->
        val at = Notes.clock(mark.at)
        GroupRow(
            mark.words ?: "Bookmark", position = position, titleLines = 2,
            leading = { Text(at, style = MaterialTheme.typography.labelLarge, color = if (onPlay != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
            onClick = onPlay?.let { play -> { play(mark.at) } },
        )
    }
}

private fun LazyListScope.lines(title: String, lines: List<String>) {
    val said = lines.map { it.trim() }.filter { it.isNotEmpty() }
    if (said.isEmpty()) return
    header(title)
    group(said) { line, position -> GroupRow(line, position = position, titleLines = Int.MAX_VALUE) }
}

private fun LazyListScope.transcript(
    entries: List<SpokenEntry>, speakers: List<Note.Speaker>, current: Int, onVoice: (Note.Speaker) -> Unit, onLine: ((SpokenEntry) -> Unit)?,
) {
    if (speakers.isNotEmpty()) item("speakers") {
        LazyRow(contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(speakers, { it.voice }) { speaker ->
                AssistChip({ onVoice(speaker) }, { Text(speaker.name) }, trailingIcon = { Icon(Icons.Rounded.Edit, "Change the name", Modifier.size(AssistChipDefaults.IconSize)) })
            }
        }
    }
    itemsIndexed(entries, key = { index, _ -> "line:$index" }, contentType = { _, _ -> "line" }) { index, said ->
        val changes = index == 0 || entries[index - 1].speaker != said.speaker
        val isCurrent = index == current
        Column(
            Modifier.padding(start = 8.dp, end = 8.dp, top = if (changes) 12.dp else 0.dp).fillMaxWidth().clip(MaterialTheme.shapes.large)
                .then(if (onLine != null) Modifier.clickable(onClickLabel = "Play from here") { onLine(said) } else Modifier)
                .semantics { if (isCurrent) selected = true }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            if (changes) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (said.speaker.isNotBlank()) Text(said.speaker, style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
                Text(Notes.clock(said.startMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                said.text, style = if (isCurrent) MaterialTheme.typography.bodyLargeEmphasized else MaterialTheme.typography.bodyLarge,
                color = if (current < 0 || isCurrent) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The recording itself, always within reach under what was written from it. */
@Composable
private fun PlayerBar(player: NotePlayer) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val length = player.durationMs.coerceAtLeast(1).toFloat()
    val at = dragging?.toLong() ?: player.positionMs
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = PageMargin, vertical = 8.dp)) {
            Slider(
                at.toFloat().coerceIn(0f, length), { dragging = it },
                Modifier.semantics { contentDescription = "Position"; stateDescription = "${Notes.clock(at)} of ${Notes.clock(player.durationMs)}" },
                valueRange = 0f..length, onValueChangeFinished = { dragging?.let { player.seek(it.toLong()) }; dragging = null },
            )
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(
                    "${Notes.clock(at)} / ${Notes.clock(player.durationMs)}", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton({ player.seek(player.positionMs - 10_000) }) { Icon(Icons.Rounded.Replay10, "Back 10 seconds") }
                FilledIconButton({ player.toggle() }, IconButtonDefaults.shapes(), Modifier.size(IconButtonDefaults.mediumContainerSize())) {
                    if (player.isLoading) LoadingIndicator(Modifier.size(32.dp), MaterialTheme.colorScheme.onPrimary)
                    else Icon(if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (player.isPlaying) "Pause" else "Play", Modifier.size(IconButtonDefaults.mediumIconSize))
                }
                IconButton({ player.seek(player.positionMs + 10_000) }) { Icon(Icons.Rounded.Forward10, "Forward 10 seconds") }
                Row(Modifier.weight(1f), Arrangement.End) {
                    TextButton({ choosing = true }, Modifier.semantics { contentDescription = "Speed, ${speed(player.speed)}" }) { Text(speed(player.speed)) }
                    ChoiceMenu(choosing, { choosing = false }, player.speed, listOf(1f, 1.25f, 1.5f, 2f), ::speed) { choosing = false; player.changeSpeed(it) }
                }
            }
        }
    }
}

private fun speed(of: Float) = "${of.toString().removeSuffix(".0")}\u00D7"

@Composable
private fun NameSheet(title: String, label: String, start: String, max: Int, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(start) }
    FoundrySheet(onDismiss, title, edited = text.trim() != start) { close ->
        TextFieldRow(label, text, { text = it.take(max) })
        SheetButtons("Save", { onSave(text); close() }, enabled = text.isNotBlank() && text.trim() != start)
    }
}
