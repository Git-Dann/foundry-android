package uk.co.gitwork.foundry.notifications

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import uk.co.gitwork.foundry.FoundryApp
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.model.News
import uk.co.gitwork.foundry.core.model.NoticeAction
import uk.co.gitwork.foundry.core.model.NoticeButton
import uk.co.gitwork.foundry.core.model.NoticeCategory
import uk.co.gitwork.foundry.core.model.NotificationsApi
import uk.co.gitwork.foundry.foundry

/** Does what a notification's button says, as the person signed in. Foundry decides whether they may. */
object NoticeActions {
    private const val TAG = "notice-action"

    /** Null when it's done; otherwise why not, in the server's words. */
    suspend fun run(foundry: FoundryApp, action: NoticeAction, button: NoticeButton, words: String?): ApiError? = try {
        val isClients = action.category.isClients
        val request = action.request(button, words, if (isClients) foundry.door(action.clientSlug) else null)
        when {
            request != null -> { (if (isClients) foundry.portalApi else foundry.api).send(request); null }
            isClients && foundry.portal.current() == null -> ApiError.SignedOut
            else -> ApiError.Rejected("Open Foundry to do this.")
        }
    } catch (error: ApiError) { error }

    /** The wiki it's about, when the client's sign-in opens several. */
    private fun FoundryApp.door(slug: String?): WikiDoor.Client? {
        val session = portal.current() ?: return null
        val wiki = session.wikis.firstOrNull { it.slug == slug } ?: session.wiki ?: return null
        return wiki.door as? WikiDoor.Client
    }

    internal fun enqueue(context: Context, data: Data) {
        // The same button pressed twice sends once.
        WorkManager.getInstance(context).enqueueUniqueWork(
            "$TAG:${data.getString(KEY)}", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<NoticeActionWorker>().setInputData(data).addTag(TAG)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build(),
        )
    }

    /** Signing out: nothing waiting to go is sent as whoever is next, and what was typed isn't kept. */
    fun clear(context: Context) = with(WorkManager.getInstance(context)) { cancelAllWorkByTag(TAG); pruneWork(); Unit }

    internal const val KEY = "key"
    internal const val BUTTON = "button"
    internal const val CATEGORY = "category"
    internal const val TARGET = "target"
    internal const val CLIENT = "client"
    internal const val ROW = "row"
    internal const val ABOUT = "about"
    internal const val PATH = "path"
    internal const val WORDS = "words"
    internal val fields = listOf(KEY, BUTTON, CATEGORY, TARGET, CLIENT, ROW, ABOUT, PATH)
}

/** A button pressed on a notification. Not exported: only the notification's own intents reach it. */
class NoticeActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(NoticeActions.KEY) ?: return
        val button = NoticeButton.entries.firstOrNull { it.name == intent.getStringExtra(NoticeActions.BUTTON) } ?: return
        val words = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(NoticeActions.WORDS)?.toString()
        if (button.asks != null && words.isNullOrBlank()) return
        Notices.working(context, key, button.doing)
        val data = workDataOf(*NoticeActions.fields.map { it to intent.getStringExtra(it) }.toTypedArray(), NoticeActions.WORDS to words?.take(MAX_WORDS))
        NoticeActions.enqueue(context, data)
    }

    internal companion object {
        /** WorkManager holds 10 KB for one job, and a notification's box is for a line or two. */
        const val MAX_WORDS = 2_000

        fun button(context: Context, news: News, action: NoticeAction, button: NoticeButton): NotificationCompat.Action {
            val intent = Intent(context, NoticeActionReceiver::class.java)
                // Two buttons, or two notifications, are never the same intent.
                .setData(Uri.fromParts("notice", news.key, button.name))
                .putExtra(NoticeActions.KEY, news.key).putExtra(NoticeActions.BUTTON, button.name)
                .putExtra(NoticeActions.CATEGORY, action.category.name).putExtra(NoticeActions.TARGET, action.id).putExtra(NoticeActions.CLIENT, action.clientSlug)
                .putExtra(NoticeActions.ROW, news.id).putExtra(NoticeActions.ABOUT, news.title.take(200)).putExtra(NoticeActions.PATH, news.path)
            // Android writes what was typed into the intent, so that kind has to be one it can change.
            val change = if (button.asks == null) PendingIntent.FLAG_IMMUTABLE else PendingIntent.FLAG_MUTABLE
            val press = PendingIntent.getBroadcast(context, 0, intent, change or PendingIntent.FLAG_UPDATE_CURRENT)
            return NotificationCompat.Action.Builder(0, button.title, press)
                .setAuthenticationRequired(button.needsUnlock)
                .setShowsUserInterface(false)
                .setAllowGeneratedReplies(button == NoticeButton.REPLY)
                .apply {
                    if (button == NoticeButton.REPLY) setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                    button.asks?.let { addRemoteInput(RemoteInput.Builder(NoticeActions.WORDS).setLabel(it).build()) }
                }.build()
        }
    }
}

class NoticeActionWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        fun field(name: String) = inputData.getString(name)
        val foundry = applicationContext.foundry
        val key = field(NoticeActions.KEY) ?: return Result.success()
        val button = NoticeButton.entries.firstOrNull { it.name == field(NoticeActions.BUTTON) } ?: return Result.success()
        val category = NoticeCategory.entries.firstOrNull { it.name == field(NoticeActions.CATEGORY) } ?: return Result.success()
        val action = NoticeAction(category, field(NoticeActions.TARGET) ?: return Result.success(), field(NoticeActions.CLIENT))
        val words = field(NoticeActions.WORDS)

        val failure = NoticeActions.run(foundry, action, button, words)
        // A reply whose answer was lost may well have arrived, so it's never sent again by itself.
        val again = failure == ApiError.Offline || failure == ApiError.Unreachable && button.isRepeatable
        if (again && runAttemptCount < 3) return Result.retry()
        if (failure != null) {
            Notices.failed(applicationContext, key, button, failure.message, words, field(NoticeActions.ABOUT), field(NoticeActions.PATH))
            return Result.success()
        }
        Notices.cancel(applicationContext, key)
        val row = field(NoticeActions.ROW)
        if (row != null && !category.isClients) try { foundry.api.send(NotificationsApi.markRead(listOf(row))) } catch (_: ApiError) { }
        return Result.success()
    }
}
