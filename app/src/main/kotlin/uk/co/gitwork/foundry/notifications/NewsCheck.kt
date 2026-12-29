package uk.co.gitwork.foundry.notifications

import android.content.Context
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.FoundryNotification
import uk.co.gitwork.foundry.core.model.News
import uk.co.gitwork.foundry.core.model.NotificationTab
import uk.co.gitwork.foundry.core.model.NotificationsApi
import uk.co.gitwork.foundry.foundry
import java.util.concurrent.TimeUnit

/**
 * Asks Foundry what's new for you and shows it as Android notifications. Until this phone can be pushed
 * to ([Push]) it looks every 15 minutes, the shortest Android allows; after that only now and then, in
 * case a push was lost.
 */
class NewsCheck(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val foundry = applicationContext.foundry
        if (foundry.api.credentials.current() == null) return Result.success()
        val items = try {
            foundry.api.send(NotificationsApi.list(NotificationTab.FOR_YOU, limit = 20))
        } catch (_: ApiError) {
            return Result.success() // It looks again soon anyway.
        }
        // Signed out while it was asking: nothing of theirs is shown.
        if (foundry.api.credentials.current() == null) return Result.success()
        val seen = foundry.prefs.get(SEEN)
        foundry.prefs.set(SEEN, latest(items, seen))
        items.filter { it.read }.forEach { Notices.cancel(applicationContext, it.id) }
        news(items, seen).forEach { Notices.show(applicationContext, News.of(it)) }
        return Result.success()
    }

    companion object {
        private const val NAME = "news"
        private val SEEN = longPreferencesKey("news.seen")

        fun start(context: Context) {
            val minutes = if (Push.isOn(context)) 12 * 60L else 15L
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<NewsCheck>(minutes, TimeUnit.MINUTES)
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
