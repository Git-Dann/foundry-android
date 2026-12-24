package uk.co.gitwork.foundry.notes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.recorder.SpeechPack
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SheetButtons
import uk.co.gitwork.foundry.ui.SwitchRow

private val megabytes = SpeechPack.TRANSCRIPTION.bytes / 1_000_000

/** At the top of Notes until transcripts can be made here: what's needed, or how it's getting on. */
@Composable
internal fun SpeechRow(onOpen: () -> Unit) {
    val context = LocalContext.current
    val download by remember { NoteWork.downloading(context) }.collectAsStateWithLifecycle(SpeechDownload.None)
    SpeechRow(download, onOpen)
}

@Composable
internal fun SpeechRow(download: SpeechDownload, onOpen: () -> Unit) = GroupRow(
    modifier = Modifier.padding(bottom = 16.dp),
    supporting = {
        when (download) {
            SpeechDownload.None -> Text("A one-off download of $megabytes MB. English only.")
            is SpeechDownload.Waiting -> Text(if (download.forWifi) "Waiting for Wi-Fi." else "Waiting for a connection.")
            is SpeechDownload.Failed -> Text(download.why, color = MaterialTheme.colorScheme.error)
            is SpeechDownload.Running -> LinearWavyProgressIndicator({ download.percent / 100f }, Modifier.fillMaxWidth().padding(vertical = 8.dp))
        }
    },
    trailing = (download as? SpeechDownload.Running)?.let { { Text("${it.percent}%") } },
    onClick = onOpen,
) { Text(if (download is SpeechDownload.Running) "Downloading transcripts" else "Set up transcripts") }

/** The one-off download, asked for plainly. */
@Composable
internal fun SpeechSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val download by remember { NoteWork.downloading(context) }.collectAsStateWithLifecycle(SpeechDownload.None)
    FoundrySheet(onDismiss, "Set up transcripts") { close ->
        Text(
            "Your phone turns each recording into text itself. That needs a one-off download of $megabytes MB, and it understands English only.",
            Modifier.padding(horizontal = PageMargin + 8.dp), style = MaterialTheme.typography.bodyLarge,
        )
        when (val now = download) {
            is SpeechDownload.Running -> {
                Column(Modifier.padding(horizontal = PageMargin + 8.dp).padding(top = 24.dp)) {
                    LinearWavyProgressIndicator({ now.percent / 100f }, Modifier.fillMaxWidth())
                    Text("${now.percent}% of $megabytes MB. It carries on if you leave.", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SheetButtons("Done", close, "Stop", onSecondary = { NoteWork.cancelDownload(context) })
            }
            is SpeechDownload.Waiting -> {
                GroupNote(if (now.forWifi) "It starts when you\u2019re on Wi-Fi." else "It starts when there\u2019s a connection.")
                if (now.forWifi) SheetButtons("Wait for Wi-Fi", close, "Use mobile data", onSecondary = { NoteWork.download(context, wifiOnly = false) })
                else SheetButtons("Done", close, "Stop", onSecondary = { NoteWork.cancelDownload(context) })
            }
            else -> {
                if (now is SpeechDownload.Failed) GroupNote(now.why)
                SheetButtons("Download on Wi-Fi", { NoteWork.download(context, wifiOnly = true) }, "Use mobile data", onSecondary = { NoteWork.download(context, wifiOnly = false) })
            }
        }
    }
}

/** How recordings use this phone: from Account. */
@Composable
internal fun RecordingSettingsSheet(onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val wifiOnly by remember { app.prefs.flow(Recordings.WIFI_ONLY, false) }.collectAsStateWithLifecycle(false)
    val installed by app.recordings.packs.installed.collectAsStateWithLifecycle()
    var settingUp by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    FoundrySheet(onDismiss, "Recordings") {
        SwitchRow("Upload on Wi-Fi only", wifiOnly, RowPosition(0, 2), supporting = "An hour of recording is about 115 MB") { on ->
            scope.launch { app.prefs.set(Recordings.WIFI_ONLY, on); app.recordings.work() }
        }
        if (SpeechPack.TRANSCRIPTION in installed) GroupRow("Remove the speech download", position = RowPosition(1, 2), supporting = "Frees $megabytes MB. New recordings won\u2019t be transcribed.") { removing = true }
        else GroupRow("Set up transcripts", position = RowPosition(1, 2), supporting = "A one-off download of $megabytes MB") { settingUp = true }
        // Two of these ask to be named wherever they're used (docs/licences.md).
        GroupNote("Transcripts use Parakeet and TitaNet by NVIDIA (CC BY 4.0), Silero VAD, pyannote and sherpa-onnx.")
    }
    if (settingUp) SpeechSheet { settingUp = false }
    if (removing) {
        ConfirmDialog("Remove the speech download?", "Recordings can\u2019t be turned into text on this phone until it\u2019s downloaded again.", "Remove", onDismiss = { removing = false }) {
            removing = false
            app.recordings.packs.delete(SpeechPack.TRANSCRIPTION)
        }
    }
}
