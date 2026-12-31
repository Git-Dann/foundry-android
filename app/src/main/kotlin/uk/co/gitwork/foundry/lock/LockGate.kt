package uk.co.gitwork.foundry.lock

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.FullScreenDialog

/** [content], unless the app is locked; then a page over everything until they've shown it's them. */
@Composable
fun LockGate(content: @Composable () -> Unit) {
    val lock = LocalApp.current.lock
    val activity = LocalActivity.current
    val focus = LocalFocusManager.current
    // Opened locked, nothing is drawn or loaded behind the page until it's unlocked once.
    var opened by remember { mutableStateOf(!lock.isLocked) }

    LifecycleStartEffect(lock) {
        lock.returned()
        // The phone turning dark or changing language rebuilds the page: that isn't leaving.
        onStopOrDispose { if (activity?.isChangingConfigurations != true) lock.left() }
    }
    LaunchedEffect(lock.isOn) { activity?.hideFromRecents(lock.isOn) }
    LaunchedEffect(lock.isLocked) { if (lock.isLocked) focus.clearFocus(true) }
    SideEffect { if (!lock.isLocked) opened = true }

    // What they had open is kept as it was, out of sight, so a half-written comment is still there.
    if (opened) Box(if (lock.isLocked) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier) { content() }
    if (lock.isLocked) {
        if (!opened) LockPage()
        // In a window of its own, or a sheet that was open would sit on top of it.
        else FullScreenDialog({}, closesOnBack = false) { LockPage() }
    }
}

/** The list of recent apps shows a picture of each one. */
private fun Activity.hideFromRecents(hidden: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return setRecentsScreenshotEnabled(!hidden)
    if (hidden) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
}

@Composable
internal fun LockPage() {
    val app = LocalApp.current
    val lock = app.lock
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()

    BackHandler { activity?.moveTaskToBack(true) }
    LifecycleResumeEffect(lock) {
        if (activity != null) scope.launch { lock.unlock(activity, byItself = true) }
        onPauseOrDispose { }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            Image(painterResource(R.drawable.foundry_mark), null, Modifier.padding(bottom = 12.dp).size(96.dp))
            Text("Foundry is locked", style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
            when (val refusal = lock.refusal) {
                is AppLock.Answer.Failed -> refusal.why
                AppLock.Answer.NoScreenLock -> "This phone no longer has a screen lock. Set one up to unlock Foundry, or sign out."
                else -> null
            }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            Column(Modifier.widthIn(max = 420.dp).padding(top = 20.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                val isMissing = lock.refusal == AppLock.Answer.NoScreenLock
                Button(
                    { if (isMissing) activity?.startActivity(AppLock.setUp()) else if (activity != null) scope.launch { lock.unlock(activity) } },
                    Modifier.fillMaxWidth().heightIn(ButtonDefaults.MediumContainerHeight), enabled = !lock.isAsking,
                ) { Text(if (isMissing) "Set up a screen lock" else "Unlock", style = MaterialTheme.typography.titleMediumEmphasized) }
                if (isMissing) TextButton(app::signOut) { Text("Sign out") }
            }
        }
    }
}
