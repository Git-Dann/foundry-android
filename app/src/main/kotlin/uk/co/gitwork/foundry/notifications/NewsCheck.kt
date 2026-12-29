package uk.co.gitwork.foundry.notifications

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.FoundryNotification
import uk.co.gitwork.foundry.core.model.NotificationTab
import uk.co.gitwork.foundry.core.model.NotificationsApi
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.shell.AppRequest
import java.util.concurrent.TimeUnit

/**
 * Asks Foundry what's new for you and shows it as Android notifications. Foundry only pushes to
 * iPhones today, so this looks every 15 minutes, the shortest Android allows, whenever there's a
 * network. It goes when the server can push here.
 */
class NewsCheck(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val foundry = applicationContext.foundry
        if (foundry.api.credentials.current() == null) return Result.success()
        val items = try {
            foundry.api.send(NotificationsApi.list(NotificationTab.FOR_YOU, limit = 20))
        } catch (_: ApiError) {
            return Result.success() // It looks again in a quarter of an hour anyway.
        }
        // Signed out while it was asking: nothing of theirs is shown.
        if (foundry.api.credentials.current() == null) return Result.success()
        val seen = foundry.prefs.get(SEEN)
        foundry.prefs.set(SEEN, latest(items, seen))
        val manager = NotificationManagerCompat.from(applicationContext)
        items.filter { it.read }.forEach { manager.cancel(it.id, ID) }
        if (manager.areNotificationsEnabled()) news(items, seen).forEach { manager.show(it) }
        return Result.success()
    }

    @SuppressLint("MissingPermission") // Asked just above: areNotificationsEnabled covers it.
    private fun NotificationManagerCompat.show(item: FoundryNotification) {
        val context = applicationContext
        val open = PendingIntent.getActivity(
            context, item.id.hashCode(), AppRequest.open(context, item.actionUrl ?: "/app"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        notify(
            item.id, ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(item.words)
                .setContentText(item.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(item.body))
                .setWhen(item.updatedAt.toEpochMilli()).setShowWhen(true)
                .setContentIntent(open)
                .setAutoCancel(true)
                // A locked screen that hides private content says only that Foundry has something.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .build(),
        )
    }

    companion object {
        private const val NAME = "news"
        private const val CHANNEL = "for-you"
        private const val ID = 1
        private val SEEN = longPreferencesKey("news.seen")

        fun start(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "For you", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Requests, mentions and work that\u2019s yours" },
            )
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<NewsCheck>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
            )
        }

        fun stop(context: Context) { WorkManager.getInstance(context).cancelUniqueWork(NAME) }

        /** Unread and newer than the last look. The first look shows nothing: that isn't news. */
        fun news(items: List<FoundryNotification>, seen: Long?): List<FoundryNotification> =
            if (seen == null) emptyList() else items.filter { !it.read && it.updatedAt.toEpochMilli() > seen }.sortedBy { it.updatedAt }

        fun latest(items: List<FoundryNotification>, seen: Long?): Long =
            maxOf(seen ?: 0, items.maxOfOrNull { it.updatedAt.toEpochMilli() } ?: 0)
    }
}
