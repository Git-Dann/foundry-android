package uk.co.gitwork.foundry.notes

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.model.Notes
import uk.co.gitwork.foundry.core.recorder.CaptureStatus
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.shell.AppRequest

/**
 * Keeps a recording going with the screen off or another app in front, and says so for as long as it
 * does. Android only lets it start while Foundry is on screen, and only the Record button starts it.
 */
class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engine get() = foundry.recordings.engine
    private var showing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            PAUSE -> engine.pause()
            RESUME -> engine.resume()
            BOOKMARK -> scope.launch { engine.bookmark() }
            STOP -> scope.launch { engine.stop() }
            else -> show()
        }
        return START_NOT_STICKY // It never starts again without the person.
    }

    private fun show() {
        ServiceCompat.startForeground(this, ID, notice(engine.status.value as? CaptureStatus.Active), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        if (showing) return
        showing = true
        scope.launch {
            // The clock counts by itself, so the notification only changes when something else does.
            engine.status.distinctUntilChangedBy { (it as? CaptureStatus.Active)?.let { a -> listOf(a.id, a.isPaused, a.isSilenced, a.bookmarks) } }.collect { status ->
                if (status is CaptureStatus.Active) getSystemService(NotificationManager::class.java).notify(ID, notice(status))
                else {
                    ServiceCompat.stopForeground(this@RecordingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    showing = false
                    stopSelf()
                }
            }
        }
    }

    private fun notice(status: CaptureStatus.Active?): Notification {
        val isPaused = status?.isPaused == true
        return NotificationCompat.Builder(this, NoteNotices.RECORDING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (isPaused) "Recording paused" else "Recording")
            .setContentText(
                when {
                    status == null -> null
                    status.isSilenced -> "Another app has the microphone, so this is recording silence."
                    isPaused -> "${status.title}, ${Notes.clock(status.elapsedMs)} so far"
                    else -> status.title
                },
            )
            .setContentIntent(PendingIntent.getActivity(this, 0, AppRequest.recorder(this), PendingIntent.FLAG_IMMUTABLE))
            .apply {
                if (status != null && !isPaused) setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - status.elapsedMs)
                else setShowWhen(false)
            }
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setRequestPromotedOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, if (isPaused) "Resume" else "Pause", action(if (isPaused) RESUME else PAUSE, 1))
            .addAction(0, "Bookmark", action(BOOKMARK, 2))
            .addAction(0, "Stop", action(STOP, 3))
            .build()
    }

    private fun action(name: String, code: Int) =
        PendingIntent.getService(this, code, Intent(this, RecordingService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    override fun onDestroy() = scope.cancel()

    companion object {
        private const val ID = 1001
        private const val PAUSE = "uk.co.gitwork.foundry.recording.PAUSE"
        private const val RESUME = "uk.co.gitwork.foundry.recording.RESUME"
        private const val BOOKMARK = "uk.co.gitwork.foundry.recording.BOOKMARK"
        private const val STOP = "uk.co.gitwork.foundry.recording.STOP"

        fun start(context: Context) = context.startForegroundService(Intent(context, RecordingService::class.java))
    }
}
