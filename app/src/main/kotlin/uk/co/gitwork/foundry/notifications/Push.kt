package uk.co.gitwork.foundry.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.BuildConfig
import uk.co.gitwork.foundry.FoundryApp
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.model.DevicesApi
import uk.co.gitwork.foundry.core.model.News
import uk.co.gitwork.foundry.core.model.PushConfig
import uk.co.gitwork.foundry.foundry

/**
 * Notifications the moment they happen, over Firebase Cloud Messaging. Which Firebase project is the
 * server's to say, each time someone signs in: nothing about it is in the app or this repo. Until the
 * server has one, or on a phone without Google Play services, [NewsCheck] goes on asking instead.
 */
object Push {
    private const val REGISTER = "push-register"
    private const val FORGET = "push-forget"

    /** What this phone last registered with, so a message can wake the app before anything has been asked. */
    @Serializable
    internal data class Kept(val config: PushConfig, val token: String? = null, val wiki: String? = null)

    private fun file(context: Context) = File(context.noBackupFilesDir, "push.json")

    internal fun kept(context: Context): Kept? =
        try { FoundryJson.decodeFromString<Kept>(file(context).readText()) } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }

    internal fun keep(context: Context, kept: Kept) {
        file(context).writeText(FoundryJson.encodeToString(Kept.serializer(), kept))
        if (kept.token != null) state.value = true
    }

    private val state = MutableStateFlow(false)

    /** Turns true once this phone has registered. A client is only offered notifications when they'd really come. */
    fun on(context: Context): StateFlow<Boolean> = state.also { it.value = isOn(context) }

    /** This phone has registered, so Foundry tells it rather than being asked. */
    fun isOn(context: Context): Boolean = kept(context)?.token != null

    /** Registers this phone for whoever is signed in. Safe to do as often as the app is opened. */
    fun start(context: Context) {
        if (!hasPlayServices(context)) return
        WorkManager.getInstance(context).enqueueUniqueWork(REGISTER, ExistingWorkPolicy.REPLACE, work<PushRegistration>())
    }

    private inline fun <reified W : CoroutineWorker> work() = OneTimeWorkRequestBuilder<W>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()

    private fun hasPlayServices(context: Context) =
        GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

    /** Firebase, set up from what the server sent. Null when it can't be. */
    internal fun messaging(context: Context, config: PushConfig): FirebaseMessaging? {
        if (!config.isUsable) return null
        val wanted = FirebaseOptions.Builder()
            .setProjectId(config.projectId).setApplicationId(config.applicationId!!).setApiKey(config.apiKey!!).setGcmSenderId(config.senderId).build()
        val running = FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        if (running?.options != wanted) {
            running?.delete()
            FirebaseApp.initializeApp(context, wanted)
        }
        return FirebaseMessaging.getInstance()
    }

    /**
     * Signing out. Call it while the credential is still there: what comes back tells Foundry to stop,
     * and is sent once everything of the person's has gone, so nobody waits for it.
     */
    fun farewell(foundry: FoundryApp): (suspend () -> Unit)? {
        val kept = kept(foundry) ?: return null
        file(foundry).delete()
        state.value = false
        WorkManager.getInstance(foundry).cancelUniqueWork(REGISTER)
        val token = kept.token ?: return null
        val door = kept.wiki?.let(WikiDoor::Client)
        val goodbye = (if (door == null) foundry.api else foundry.portalApi).prepared(DevicesApi.forget(token, door))
        // The address itself is thrown away too, whenever there's a network, in case Foundry can't be told.
        WorkManager.getInstance(foundry).enqueueUniqueWork(FORGET, ExistingWorkPolicy.REPLACE, work<PushForget>())
        return goodbye
    }

    /** Who a push is for. Anything that arrives after they've signed out, or for the other kind of sign-in, is dropped. */
    internal fun isFor(foundry: FoundryApp, news: News, kind: String?): Boolean {
        val isClients = news.action?.category?.isClients ?: (kind?.startsWith("client-") == true)
        return if (isClients) foundry.api.credentials.current() == null && foundry.portal.current() != null else foundry.api.credentials.current() != null
    }
}

/** Asks Foundry which Firebase project to use, gets this phone's address in it, and hands that over. */
class PushRegistration(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val foundry = applicationContext.foundry
        val isTeam = foundry.api.credentials.current() != null
        val door = if (isTeam) null else foundry.portal.current()?.wiki?.door as? WikiDoor.Client ?: return Result.success()
        val api = if (isTeam) foundry.api else foundry.portalApi
        try {
            val config = api.send(DevicesApi.pushConfig(door))
            val messaging = Push.messaging(applicationContext, config)
            if (messaging == null) {
                Push.farewell(foundry)
                if (isTeam) NewsCheck.start(applicationContext)
                return Result.success()
            }
            Push.keep(applicationContext, Push.Kept(config, wiki = door?.token))
            val token = messaging.token.await()
            api.send(DevicesApi.register(token, "${BuildConfig.VERSION_CODE}", BuildConfig.VERSION_NAME, door))
            // Signed out while it was registering: the address is thrown away again.
            if (isStopped || (if (isTeam) foundry.api.credentials.current() else foundry.portal.current()) == null) {
                Push.keep(applicationContext, Push.Kept(config, token, door?.token))
                Push.farewell(foundry)?.invoke()
                return Result.success()
            }
            Push.keep(applicationContext, Push.Kept(config, token, door?.token))
            if (isTeam) NewsCheck.start(applicationContext)
            return Result.success()
        } catch (error: ApiError) {
            return if (error.isConnection && runAttemptCount < 5) Result.retry() else Result.success()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            // Google's side: no account service, or a project it doesn't know. The check for news carries on.
            return if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }
}

/** Throws this phone's address away, so nothing meant for the last person can arrive. */
class PushForget(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // Someone has signed in since and registered: the address is theirs now.
        if (Push.isOn(applicationContext) || FirebaseApp.getApps(applicationContext).isEmpty()) return Result.success()
        return try { FirebaseMessaging.getInstance().deleteToken().await(); Result.success() } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (runAttemptCount < 5) Result.retry() else Result.success()
        }
    }
}

/** Where pushes arrive, whether or not the app is open. Foundry sends only data; what's shown is made here. */
class PushService : FirebaseMessagingService() {
    override fun onCreate() {
        super.onCreate()
        Push.kept(this)?.let { Push.messaging(this, it.config) }
    }

    override fun onNewToken(token: String) { if (Push.isOn(this) && Push.kept(this)?.token != token) Push.start(this) }

    override fun onMessageReceived(message: RemoteMessage) {
        val news = News.of(message.data, Instant.ofEpochMilli(message.sentTime.takeIf { it > 0 } ?: System.currentTimeMillis())) ?: return
        if (!Push.isFor(foundry, news, message.data["kind"])) return
        // Android gives this 20 seconds and its own thread, and takes returning as finished.
        runBlocking { withTimeoutOrNull(15_000) { withContext(Dispatchers.Default) { Notices.show(this@PushService, news) } } }
    }
}
