package uk.co.gitwork.foundry.notes

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.recorder.CaptureStatus
import uk.co.gitwork.foundry.core.recorder.SpeechException
import uk.co.gitwork.foundry.core.recorder.SpeechPack
import uk.co.gitwork.foundry.core.recorder.Stage
import uk.co.gitwork.foundry.core.recorder.StopReason
import uk.co.gitwork.foundry.core.recorder.orNull
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.shell.AppRequest
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What goes on after the Stop button, whether or not Foundry is open. */
object NoteWork {
    private const val TRANSCRIBE = "notes-transcribe"
    private const val UPLOAD = "notes-upload"
    private const val UPLOAD_LATER = "notes-upload-later"
    private const val SPEECH = "notes-speech"
    internal const val PERCENT = "percent"
    internal const val ERROR = "error"
    internal const val WIFI = "wifi"

    // A request made just as a run ends isn't lost: it goes on the end.
    fun transcribe(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            TRANSCRIBE, ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<TranscribeWorker>().setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build(),
        )
    }

    /** Now, or [at] a time: two queues, so waiting to try one again never holds up a new one. */
    fun upload(context: Context, wifiOnly: Boolean, at: Long? = null) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .apply { if (at != null) setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(1_000), TimeUnit.MILLISECONDS) }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            if (at == null) UPLOAD else UPLOAD_LATER, if (at == null) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, request,
        )
    }

    /** Started only by a tap. */
    fun download(context: Context, wifiOnly: Boolean) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            SPEECH, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SpeechDownloadWorker>()
                .setInputData(workDataOf(WIFI to wifiOnly))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).setRequiresStorageNotLow(true).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build(),
        )
    }

    fun cancelDownload(context: Context) { WorkManager.getInstance(context).cancelUniqueWork(SPEECH) }

    fun cancel(context: Context) = with(WorkManager.getInstance(context)) { listOf(TRANSCRIBE, UPLOAD, UPLOAD_LATER).forEach { cancelUniqueWork(it) } }

    fun downloading(context: Context): Flow<SpeechDownload> = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(SPEECH).map { infos ->
        val info = infos.lastOrNull()
        when (info?.state) {
            WorkInfo.State.RUNNING -> SpeechDownload.Running(info.progress.getInt(PERCENT, 0))
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> SpeechDownload.Waiting(info.constraints.requiredNetworkType == NetworkType.UNMETERED)
            WorkInfo.State.FAILED -> SpeechDownload.Failed(info.outputData.getString(ERROR) ?: "The download stopped.")
            else -> SpeechDownload.None
        }
    }
}

sealed interface SpeechDownload {
    data object None : SpeechDownload
    data class Waiting(val forWifi: Boolean) : SpeechDownload
    data class Running(val percent: Int) : SpeechDownload
    data class Failed(val why: String) : SpeechDownload
}

class TranscribeWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // Android may refuse the notification from the background. It still runs, in shorter goes that carry on.
        val recordings = applicationContext.foundry.recordings
        saying(NoteNotices.TRANSCRIBING, "Transcribing", recordings, { (it as? Stage.Transcribing)?.percent }) { recordings.transcribe { !isStopped } }
        return Result.success()
    }
}

/** Does [work] with a Live Update that keeps up with the recording it's on. */
private suspend fun <T> CoroutineWorker.saying(id: Int, title: String, recordings: Recordings, percent: (Stage) -> Int?, work: suspend () -> T): T = coroutineScope {
    val told = launch {
        combine(recordings.store.recordings, recordings.sending) { all, sending ->
            all.filter { it.owner == recordings.owner }.firstNotNullOfOrNull { r -> percent(Stage.of(r, recordings.hasSpeech, sending == r.id))?.let { r.title to it } }
        }.distinctUntilChanged().collect { now ->
            // Android may refuse it from the background, and will again: the work goes on without.
            orNull { setForeground(NoteNotices.working(applicationContext, id, title, now?.first, now?.second)) } ?: cancel()
        }
    }
    try { work() } finally { told.cancel() }
}

class UploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val foundry = applicationContext.foundry
        val next = saying(NoteNotices.SENDING, "Sending to Foundry", foundry.recordings, { (it as? Stage.Uploading)?.percent }) {
            try { foundry.recordings.upload() } catch (_: ApiError) { null }
        }
        if (next != null) NoteWork.upload(applicationContext, wifiOnly = foundry.prefs.get(Recordings.WIFI_ONLY) == true, at = next)
        return Result.success()
    }
}

class SpeechDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val recordings = applicationContext.foundry.recordings
        val pack = SpeechPack.TRANSCRIPTION
        val size = "${pack.bytes / 1_000_000} MB"
        suspend fun say(percent: Int?) = orNull { setForeground(NoteNotices.working(applicationContext, NoteNotices.DOWNLOADING, "Downloading on-phone transcripts", size, percent)) }
        // Refused from the background: the download carries on without it.
        val says = say(null) != null
        var shown = -1
        try {
            recordings.packs.download(pack) { held ->
                val percent = (held * 100 / pack.bytes).toInt()
                if (percent != shown) { shown = percent; setProgress(workDataOf(NoteWork.PERCENT to percent)); if (says) say(percent) }
            }
        } catch (_: SpeechException) {
            return failed("What was downloaded wasn\u2019t right, so it was thrown away. Try again.")
        } catch (_: IOException) {
            // What it has is kept, and the next go carries on from there.
            return if (runAttemptCount < 5) Result.retry() else failed("The download kept stopping. Try again on a better connection.")
        }
        recordings.work()
        return Result.success()
    }

    private fun failed(why: String) = Result.failure(workDataOf(NoteWork.ERROR to why))
}

internal object NoteNotices {
    const val RECORDING = "recording"
    const val TRANSCRIBING = 3001
    const val DOWNLOADING = 3002
    const val SENDING = 3003
    private const val WORKING = "notes-working"
    private const val READY = "notes-ready"

    fun start(context: Context) = context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
        NotificationChannel(RECORDING, "Recording", NotificationManager.IMPORTANCE_LOW).apply { description = "Shown while Foundry is recording"; setShowBadge(false) },
        NotificationChannel(WORKING, "Transcribing and sending", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        NotificationChannel(READY, "Notes", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When a note is ready to read" },
    ))

    /** On Android 16 a Live Update: how far it's got, in the status bar and on the lock screen. */
    fun working(context: Context, id: Int, title: String, text: String?, percent: Int? = null): ForegroundInfo = ForegroundInfo(
        id,
        NotificationCompat.Builder(context, WORKING)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text)
            .setContentIntent(open(context, AppRequest.notes(context), id))
            .setOngoing(true).setSilent(true).setOnlyAlertOnce(true)
            .setStyle(NotificationCompat.ProgressStyle().setProgressIndeterminate(percent == null).setProgress(percent ?: 0))
            .setRequestPromotedOngoing(true).setShortCriticalText(percent?.let { "$it%" })
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build(),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )

    fun written(context: Context, title: String, noteId: String) = tell(context, noteId, "Your note is ready", title, AppRequest.note(context, noteId))

    fun stopped(context: Context, status: CaptureStatus.Stopped) {
        tell(context, status.id, "Recording stopped", status.reason.words ?: return, AppRequest.note(context, status.id))
    }

    @SuppressLint("MissingPermission") // areNotificationsEnabled covers it.
    private fun tell(context: Context, tag: String, title: String, text: String, intent: Intent) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        manager.notify(
            tag, 1,
            NotificationCompat.Builder(context, READY)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open(context, intent, tag.hashCode())).setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .build(),
        )
    }

    private fun open(context: Context, intent: Intent, code: Int) =
        PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** Why a recording stopped by itself. Null when the person stopped it. */
internal val StopReason.words: String?
    get() = when (this) {
        StopReason.PERSON -> null
        StopReason.STORAGE_LOW -> "This phone\u2019s storage is nearly full. Everything up to then is saved."
        StopReason.MICROPHONE_LOST -> "The microphone stopped working. Everything up to then is saved."
        StopReason.TOO_LONG -> "Nine hours is as long as one can be. It\u2019s all saved."
    }
