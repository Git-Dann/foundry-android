package uk.co.gitwork.foundry.notes

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.recorder.CaptureEngine
import uk.co.gitwork.foundry.core.recorder.CaptureMode
import uk.co.gitwork.foundry.core.recorder.CaptureStatus
import uk.co.gitwork.foundry.core.recorder.StartResult
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.NoteRoute
import uk.co.gitwork.foundry.shell.RecorderRoute
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MessageDialog

/** The Record button's work: who has agreed, may the microphone be used, and off it goes. */
@Stable
class RecordStarter internal constructor(private val app: AppModel, private val context: Context, private val scope: CoroutineScope, private val onStarted: () -> Unit) {
    /** The kind recorded last, so one tap records another. */
    var mode by mutableStateOf(CaptureMode.VOICE_NOTE)
        internal set
    internal var consenting by mutableStateOf<CaptureMode?>(null)
    internal var refused by mutableStateOf(false)
    internal var problem by mutableStateOf<String?>(null)
    internal var ask: (Array<String>) -> Unit = {}

    fun start(kind: CaptureMode = mode) {
        mode = kind
        scope.launch { app.prefs.set(LAST, kind.name) }
        if (kind.needsConsent) consenting = kind else agreed()
    }

    internal fun agreed() {
        val wanted = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS).filter { !allowed(it) }
        // The notification is what stops a recording from the lock screen. Android itself stops asking after two refusals.
        if (wanted.isNotEmpty()) ask(wanted.toTypedArray()) else begin()
    }

    internal fun answered() { if (allowed(Manifest.permission.RECORD_AUDIO)) begin() else refused = true }

    private fun allowed(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun begin() {
        scope.launch {
            when (val result = app.recordings.record(mode)) {
                is StartResult.Started, StartResult.AlreadyRecording -> onStarted()
                is StartResult.NoRoom -> problem = "This phone has ${result.freeBytes / 1_000_000} MB free. Recording needs ${CaptureEngine.ROOM_TO_START / 1_000_000} MB to start."
                is StartResult.NoMicrophone -> problem = result.why
            }
        }
    }

    internal companion object { val LAST = stringPreferencesKey("notes.kind") }
}

@Composable
fun rememberRecordStarter(): RecordStarter {
    val app = LocalApp.current
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val starter = remember(app) {
        RecordStarter(app, context, scope) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            navigator.open(RecorderRoute, Tab.NOTES)
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { starter.answered() }
    starter.ask = { launcher.launch(it) }
    val last by remember(app) { app.prefs.flow(RecordStarter.LAST, "").map { name -> CaptureMode.entries.firstOrNull { it.name == name } } }.collectAsStateWithLifecycle(null)
    LaunchedEffect(last) { last?.let { starter.mode = it } }

    if (starter.consenting != null) {
        ConfirmDialog(
            "Everyone OK with recording?", "Tell the people you\u2019re with that this is being recorded and will be transcribed. Only start if they agree.",
            confirm = "They\u2019ve agreed", destructive = false, onDismiss = { starter.consenting = null },
        ) { starter.consenting = null; starter.agreed() }
    }
    if (starter.refused) {
        ConfirmDialog(
            "Foundry can\u2019t use the microphone", "Allow it in this phone\u2019s settings, under Permissions.", confirm = "Open settings", destructive = false, onDismiss = { starter.refused = false },
        ) {
            starter.refused = false
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
    starter.problem?.let { MessageDialog("Couldn\u2019t start recording", it) { starter.problem = null } }
    return starter
}

/** Says how a recording ended, once, on whichever page is showing. [onKept] is given it when there's something to open. */
@Composable
fun WhenStopped(onKept: (NoteRoute) -> Unit = {}, onNothing: () -> Unit = {}) {
    val app = LocalApp.current
    val engine = app.recordings.engine
    val snackbar = LocalSnackbar.current
    val status by engine.status.collectAsStateWithLifecycle()
    LaunchedEffect(status) {
        val stopped = status as? CaptureStatus.Stopped ?: return@LaunchedEffect
        engine.acknowledge()
        val words = if (stopped.kept) stopped.reason.words else "Nothing was recorded."
        // Longer than this page has left: it's about to be replaced by the note.
        if (words != null) app.viewModelScope.launch { snackbar.showSnackbar(words, withDismissAction = true) }
        if (stopped.kept) onKept(NoteRoute(stopped.id)) else onNothing()
    }
}
