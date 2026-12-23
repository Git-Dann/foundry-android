package uk.co.gitwork.foundry.notifications

import android.Manifest
import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import uk.co.gitwork.foundry.shell.openNotificationSettings

/** Whether Foundry may show notifications, and the way to change it: Android's own question first, then its settings. */
class NotificationAccess internal constructor(private val context: Context, private val activity: Activity?, isOn: Boolean) {
    var isOn by mutableStateOf(isOn)
        internal set
    internal var ask: () -> Unit = {}

    /** Android asks at most twice, and turning them off is only ever done in Settings. */
    fun change() {
        val canAsk = Build.VERSION.SDK_INT >= 33 && !isOn && (!asked || activity?.shouldShowRequestPermissionRationale(PERMISSION) == true)
        if (canAsk) { asked = true; ask() } else openNotificationSettings(context)
    }

    internal fun check() { isOn = NotificationManagerCompat.from(context).areNotificationsEnabled() }

    internal companion object {
        const val PERMISSION = Manifest.permission.POST_NOTIFICATIONS
        private var asked = false
    }
}

@Composable
fun rememberNotificationAccess(onAnswer: () -> Unit = {}): NotificationAccess {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val access = remember { NotificationAccess(context, activity, NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { access.check(); onAnswer() }
    access.ask = { question.launch(NotificationAccess.PERMISSION) }
    LifecycleResumeEffect(access) { access.check(); onPauseOrDispose { } }
    return access
}
