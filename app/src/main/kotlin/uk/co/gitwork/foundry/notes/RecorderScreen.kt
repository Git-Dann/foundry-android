package uk.co.gitwork.foundry.notes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.Notes
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.recorder.CaptureEngine
import uk.co.gitwork.foundry.core.recorder.CaptureStatus
import uk.co.gitwork.foundry.core.recorder.LocalRecording
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.ClientPickerSheet
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState

/** The recording being made now. Going back leaves it running; only Stop ends it. */
@Composable
internal fun RecorderScreen() {
    val recordings = LocalApp.current.recordings
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val status by recordings.engine.status.collectAsStateWithLifecycle()
    val all by recordings.store.recordings.collectAsStateWithLifecycle()
    WhenStopped(onKept = { navigator.replace(it) }, onNothing = navigator::back)

    val active = status as? CaptureStatus.Active
    if (active == null) {
        DetailPage("Recording", navigator::back) { EmptyState("Nothing is being recorded", modifier = Modifier.padding(it)) }
        return
    }
    Recorder(
        active, all.firstOrNull { it.id == active.id }?.client, navigator::back,
        onPause = { if (active.isPaused) recordings.engine.resume() else recordings.engine.pause() },
        onBookmark = { scope.launch { recordings.engine.bookmark() } },
        onStop = { scope.launch { recordings.engine.stop() } },
        onFile = { client -> scope.launch { recordings.change(active.id) { r -> r.copy(client = client?.let { LocalRecording.Filing(it.id, it.name) }) } } },
    )
}

@Composable
internal fun Recorder(
    active: CaptureStatus.Active,
    client: LocalRecording.Filing?,
    onBack: () -> Unit,
    onPause: () -> Unit,
    onBookmark: () -> Unit,
    onStop: () -> Unit,
    onFile: (TaskClientRef?) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val app = LocalApp.current
    var filing by remember { mutableStateOf(false) }
    val known = client?.let { c -> app.clientBook.clients?.firstOrNull { it.id == c.id } }
    LaunchedEffect(app.clientBook) { if (app.clientBook.clients == null) app.clientBook.refresh() }

    DetailPage(active.mode.label, onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
            Arrangement.spacedBy(32.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val clock = Notes.clock(active.elapsedMs)
                Text(
                    clock, Modifier.semantics { contentDescription = "$clock recorded" },
                    style = MaterialTheme.typography.displayLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                )
                Text(
                    if (active.isPaused) "Paused" else "Recording", style = MaterialTheme.typography.titleMedium,
                    color = if (active.isPaused) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
            Waveform(active, Modifier.fillMaxWidth().height(144.dp))
            AnimatedVisibility(active.isSilenced) {
                Text(
                    "Another app has the microphone. This is recording silence.", Modifier.padding(horizontal = 32.dp),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
                )
            }
            Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                BadgedBox({ if (active.bookmarks > 0) Badge { Text("${active.bookmarks}") } }) {
                    FilledTonalIconButton(
                        { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onBookmark() }, IconButtonDefaults.shapes(),
                        Modifier.size(IconButtonDefaults.mediumContainerSize()),
                    ) { Icon(Icons.Rounded.BookmarkAdd, "Bookmark this moment", Modifier.size(IconButtonDefaults.mediumIconSize)) }
                }
                FilledIconButton(
                    { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onStop() }, IconButtonDefaults.shapes(),
                    Modifier.size(IconButtonDefaults.largeContainerSize()),
                    colors = IconButtonDefaults.filledIconButtonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
                ) { Icon(Icons.Rounded.Stop, "Stop", Modifier.size(IconButtonDefaults.largeIconSize)) }
                FilledTonalIconButton(
                    { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); onPause() }, IconButtonDefaults.shapes(),
                    Modifier.size(IconButtonDefaults.mediumContainerSize()),
                ) {
                    Icon(if (active.isPaused) Icons.Rounded.Mic else Icons.Rounded.Pause, if (active.isPaused) "Resume" else "Pause", Modifier.size(IconButtonDefaults.mediumIconSize))
                }
            }
            FilingChip(client?.name, known?.slug) { filing = true }
        }
    }
    if (filing) {
        ClientPickerSheet("File to", known?.slug, { filing = false }, first = "Not filed".takeIf { client != null }, onFirst = { onFile(null) }) {
            onFile(TaskClientRef(it.id, it.name, it.slug))
        }
    }
}

/** What the microphone has heard over the last few seconds, newest on the right. Material has no waveform, so this one is drawn. */
@Composable
private fun Waveform(active: CaptureStatus.Active, modifier: Modifier) {
    val colour = if (active.isPaused) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary
    Canvas(modifier.clearAndSetSemantics {}) {
        val step = 7.dp.toPx()
        val width = 4.dp.toPx()
        val room = minOf((size.width / step).toInt(), CaptureEngine.LEVELS_KEPT)
        val levels = active.levels.takeLast(room)
        repeat(room) { place ->
            val level = levels.getOrNull(place - (room - levels.size)) ?: 0f
            val height = (level.coerceIn(0f, 1f) * size.height).coerceAtLeast(width)
            drawRoundRect(
                colour, Offset(size.width - (room - place) * step, (size.height - height) / 2), Size(width, height), CornerRadius(width / 2),
            )
        }
    }
}
