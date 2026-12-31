package uk.co.gitwork.foundry.lock

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.lock.LockAfter
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.header

/** The app lock, on the Account page, for the team and for clients. */
fun LazyListScope.lockSettings() {
    header("App lock")
    item("lock") { LockRows() }
}

@Composable
private fun LockRows() {
    val lock = LocalApp.current.lock
    val activity = LocalActivity.current ?: return
    val scope = rememberCoroutineScope()
    var canLock by remember { mutableStateOf(AppLock.canLock(activity)) }
    // They may be back from setting one up.
    LifecycleResumeEffect(Unit) { canLock = AppLock.canLock(activity); onPauseOrDispose { } }

    if (!canLock && !lock.isOn) {
        GroupRow("Lock Foundry", supporting = "Set up a screen lock on this phone first") { activity.startActivity(AppLock.setUp()) }
        return
    }
    SwitchRow("Lock Foundry", lock.isOn, if (lock.isOn) RowPosition(0, 2) else RowPosition.Only, AppLock.means(activity) ?: "Use this phone\u2019s screen lock", !lock.isAsking) { on ->
        scope.launch { lock.set(on, activity) }
    }
    if (lock.isOn) ChoiceRow("When to lock", lock.after, LockAfter.entries, { it.label }, RowPosition(1, 2)) { scope.launch { lock.lockAfter(it) } }
    GroupNote((lock.refusal as? AppLock.Answer.Failed)?.why ?: "Widgets, notifications and your assistant still work while it\u2019s locked.")
}
