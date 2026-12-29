package uk.co.gitwork.foundry.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.model.Me
import uk.co.gitwork.foundry.core.model.cachedMe
import uk.co.gitwork.foundry.core.recorder.CaptureStatus
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.shell.AppRequest

/** The Quick Settings tiles, as Account offers them. */
enum class QuickTile(val title: String, @DrawableRes val icon: Int, internal val service: Class<out TileService>) {
    RECORD("Record a note", R.drawable.glyph_mic, RecordTile::class.java),
    NEW_TASK("New task", R.drawable.glyph_add_task, NewTaskTile::class.java);

    fun isFor(me: Me): Boolean = when (this) {
        RECORD -> me.role != "GUEST"
        NEW_TASK -> me.canOpenClients
    }

    /** Android asks the person, and puts it in for them. */
    @RequiresApi(33)
    fun add(context: Context) = context.getSystemService(StatusBarManager::class.java)
        .requestAddTileService(ComponentName(context, service), title, Icon.createWithResource(context, icon), context.mainExecutor) { }
}

/** A tile that opens the app at the job. The phone is unlocked first, by Android. */
abstract class FoundryTile internal constructor(private val kind: QuickTile) : TileService() {
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    protected abstract fun request(): Intent

    override fun onStartListening() { scope.launch { draw() } }

    protected open suspend fun draw() {
        val foundry = foundry
        val me = if (foundry.api.credentials.current() == null) null else foundry.api.cachedMe()
        val isSignedIn = foundry.api.credentials.current() != null
        show(
            state = if (!isSignedIn || me?.let(kind::isFor) == true) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE,
            says = when { !isSignedIn -> "Sign in first"; me != null && !kind.isFor(me) -> "Not part of your role"; else -> null },
        )
    }

    protected fun show(state: Int, says: String?) {
        // Gone from the panel while this was being worked out.
        val tile = qsTile ?: return
        tile.state = state
        tile.label = kind.title
        tile.subtitle = says
        tile.icon = Icon.createWithResource(this, kind.icon)
        tile.updateTile()
    }

    override fun onClick() = if (isLocked) unlockAndRun(::open) else open()

    @SuppressLint("StartActivityAndCollapseDeprecated") // The only way before Android 14.
    private fun open() {
        val intent = request()
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, kind.ordinal, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

/** Starts a recording, or goes back to the one that's running. */
class RecordTile : FoundryTile(QuickTile.RECORD) {
    private val isRecording get() = foundry.recordings.isRecording
    override fun request() = if (isRecording) AppRequest.recorder(this) else AppRequest.record(this)

    override fun onStartListening() {
        // It can start or stop while the panel is open.
        scope.launch { foundry.recordings.engine.status.map { it is CaptureStatus.Active }.distinctUntilChanged().collect { draw() } }
    }

    override fun onStopListening() = scope.coroutineContext.cancelChildren()

    override suspend fun draw() = if (isRecording) show(Tile.STATE_ACTIVE, "Recording") else super.draw()
}

class NewTaskTile : FoundryTile(QuickTile.NEW_TASK) {
    override fun request() = AppRequest.newTask(this)
}
