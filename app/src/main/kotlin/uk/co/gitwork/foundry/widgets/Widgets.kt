package uk.co.gitwork.foundry.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.BuildConfig
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.Me
import uk.co.gitwork.foundry.core.model.cachedMe
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.foundry
import java.time.Instant
import kotlin.reflect.KClass

/** What a widget has to show. */
internal sealed interface WidgetState<out T> {
    data object SignedOut : WidgetState<Nothing>
    /** Signed in, but this isn't something their role sees. */
    data class NotForYou(val why: String) : WidgetState<Nothing>
    data object Loading : WidgetState<Nothing>
    data class Failed(val why: String) : WidgetState<Nothing>
    data class Ready<T>(val value: T, val readAt: Instant) : WidgetState<T>
}

/** A button pressed on a widget, until Foundry has answered. */
internal sealed interface WidgetStep {
    data class Working(val done: Boolean = true) : WidgetStep
    data class Failed(val why: String) : WidgetStep
}

/** One of the three, as the widget picker and Account know it. */
enum class WidgetKind(val title: String, val about: String, internal val receiver: KClass<out GlanceAppWidgetReceiver>) {
    NEEDS_YOU("Needs you", "What\u2019s waiting on you, dealt with in a tap", NeedsYouReceiver::class),
    TODAY("Today", "Your next meetings, and to-dos to tick", TodayReceiver::class),
    MONITORS("Monitors", "Whether every service is up", MonitorsReceiver::class);

    internal val widget: GlanceAppWidget get() = when (this) {
        NEEDS_YOU -> NeedsYouWidget()
        TODAY -> TodayWidget()
        MONITORS -> MonitorsWidget()
    }

    /** Only what the person sees in the app. Foundry checks every request again. */
    fun isFor(me: Me): Boolean = me.role != "GUEST" && (this != MONITORS || me.can("monitors") && me.hasProduct("clients"))
}

/**
 * The home screen widgets. They draw the answers the app already keeps on the phone, so they open at
 * once, hold nothing of their own, and empty when that cache is erased at sign-out.
 */
object Widgets {
    private val drawing = MutableStateFlow(0)
    private val moving = MutableStateFlow<Map<String, WidgetStep>>(emptyMap())
    private val why = MutableStateFlow<String?>(null)
    /** Goes up each time there's something new to draw. A widget that's awake reads again. */
    internal val turn: StateFlow<Int> = drawing
    internal val steps: StateFlow<Map<String, WidgetStep>> = moving

    fun placed(context: Context): List<WidgetKind> {
        val manager = AppWidgetManager.getInstance(context) ?: return emptyList()
        return WidgetKind.entries.filter { manager.getAppWidgetIds(ComponentName(context, it.receiver.java)).isNotEmpty() }
    }

    /** What Foundry last said, or why there's nothing to show. */
    internal suspend fun <T : Any> read(context: Context, kind: WidgetKind, read: suspend (Me) -> WidgetState<T>): WidgetState<T> {
        val foundry = context.foundry
        Dates.is24Hour = DateFormat.is24HourFormat(context)
        if (foundry.api.credentials.current() == null) {
            return if (foundry.portal.current() == null) WidgetState.SignedOut else WidgetState.NotForYou("This widget is for the team.")
        }
        val me = foundry.api.cachedMe() ?: return why.value?.let { WidgetState.Failed(it) } ?: WidgetState.Loading
        if (!kind.isFor(me)) return WidgetState.NotForYou("${kind.title} isn\u2019t part of your role.")
        return read(me)
    }

    internal suspend fun <T : Any> kept(context: Context, endpoint: Endpoint<T>): WidgetState<T> {
        val api = context.foundry.api
        val value = api.cached(endpoint) ?: return why.value?.let { WidgetState.Failed(it) } ?: WidgetState.Loading
        return WidgetState.Ready(value, api.cachedAt(endpoint) ?: Instant.now())
    }

    /** Asks Foundry again, when there's a widget to show it on and someone signed in. */
    fun refresh(context: Context) {
        if (context.foundry.api.credentials.current() == null || placed(context).isEmpty()) return
        WorkManager.getInstance(context).enqueueUniqueWork(TAG, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<WidgetRefresh>().online().build())
    }

    internal fun act(context: Context, key: String, step: WidgetStep, data: Data) {
        moving.update { it + (key to step) }
        // The last word counts: ticked and then unticked before it was sent goes as unticked.
        WorkManager.getInstance(context).enqueueUniqueWork("$TAG:$key", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<WidgetAct>().setInputData(data).online().build())
    }

    internal fun settle(key: String, failure: String?) = moving.update { if (failure == null) it - key else it + (key to WidgetStep.Failed(failure)) }
    internal fun forgetFailures() = moving.update { all -> all.filterValues { it !is WidgetStep.Failed } }
    internal fun failed(message: String?) { why.value = message }

    internal suspend fun draw(context: Context) {
        drawing.update { it + 1 }
        placed(context).forEach { it.widget.updateAll(context) }
    }

    /** Signing out: nothing waiting is sent, and every widget goes back to asking for a sign-in. */
    fun clear(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
        moving.value = emptyMap()
        why.value = null
        context.foundry.scope.launch { draw(context) }
    }

    fun canPin(context: Context) = AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true

    /** The home screen shows the picker's own preview. Drawing the live one here never finishes: it keeps listening. */
    suspend fun pin(context: Context, kind: WidgetKind) {
        GlanceAppWidgetManager(context).requestPinGlanceAppWidget(kind.receiver.java)
    }

    /** Android 15 draws the real widget, in the phone's own colours, in its picker. Once for each version of the app. */
    suspend fun offerPreviews(context: Context) {
        if (Build.VERSION.SDK_INT < 35 || context.foundry.prefs.get(PREVIEWED) == BuildConfig.VERSION_CODE) return
        val manager = GlanceAppWidgetManager(context)
        val results = WidgetKind.entries.map { manager.setWidgetPreviews(it.receiver) }
        if (results.all { it == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS }) context.foundry.prefs.set(PREVIEWED, BuildConfig.VERSION_CODE)
    }

    private fun OneTimeWorkRequest.Builder.online() = addTag(TAG)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)

    private const val TAG = "widgets"
    /** The phone's own, not the person's: the pictures are of invented work. */
    val PREVIEWED = intPreferencesKey("widgets.previewed")
}
