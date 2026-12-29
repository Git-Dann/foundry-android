package uk.co.gitwork.foundry.session

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.functions.AssistantFunctions
import uk.co.gitwork.foundry.notes.NoteNotices
import uk.co.gitwork.foundry.notifications.NewsCheck
import uk.co.gitwork.foundry.notifications.NoticeActions
import uk.co.gitwork.foundry.notifications.Notices
import uk.co.gitwork.foundry.notifications.Push
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.widgets.Widgets

/** What the phone does for someone outside the app while they're signed in: shortcuts, notifications, tiles and widgets. */
object SignedInExtras {
    private val ids = listOf("record", "new-task", "ask-dispatch", "my-work", "new-to-do", "search")

    fun start(context: Context, canUseDispatch: Boolean, canRecord: Boolean, canAddTasks: Boolean, assistant: AssistantFunctions.Access? = null) {
        context.foundry.scope.launch { AssistantFunctions.set(context, assistant) }
        Notices.start(context, isClient = false)
        NewsCheck.start(context)
        Push.start(context)
        Widgets.refresh(context)
        context.foundry.scope.launch { Widgets.offerPreviews(context) }
        if (canRecord) { NoteNotices.start(context); context.foundry.recordings.start() }
        val shortcuts = listOfNotNull(
            shortcut(context, "record", "Record", R.drawable.shortcut_record, AppRequest.record(context)).takeIf { canRecord },
            shortcut(context, "new-task", "New task", R.drawable.shortcut_new_to_do, AppRequest.newTask(context)).takeIf { canAddTasks },
            shortcut(context, "ask-dispatch", "Ask Dispatch", R.drawable.shortcut_dispatch, AppRequest.askDispatch(context)).takeIf { canUseDispatch },
            shortcut(context, "my-work", "My work", R.drawable.shortcut_my_work, AppRequest.myWork(context)),
        )
        // One pinned to the home screen was switched off at the last sign-out. These two aren't offered any more, and still work.
        val older = listOf(
            shortcut(context, "new-to-do", "New to-do", R.drawable.shortcut_new_to_do, AppRequest.newToDo(context)),
            shortcut(context, "search", "Search", R.drawable.shortcut_search, AppRequest.search(context)),
        )
        ShortcutManagerCompat.enableShortcuts(context, shortcuts + older)
        // Added to what's there, which also holds conversations and the clients in the share sheet.
        ShortcutManagerCompat.removeDynamicShortcuts(context, ids - shortcuts.map { it.id }.toSet())
        try { ShortcutManagerCompat.addDynamicShortcuts(context, shortcuts.mapIndexed { rank, it -> ShortcutInfoCompat.Builder(it).setRank(rank).build() }) }
        catch (_: IllegalArgumentException) { } // No room left: Android has a limit, and they're still in the app.
    }

    /** A client has notifications about their own work, and nothing else outside the app. */
    fun startClient(context: Context) {
        Notices.start(context, isClient = true)
        Push.start(context)
    }

    fun clear(context: Context) {
        NewsCheck.stop(context)
        context.foundry.scope.launch { AssistantFunctions.set(context, null) }
        NoticeActions.clear(context)
        Widgets.clear(context)
        // Conversations too: they carry a colleague's name and photo.
        ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_CACHED)
            .map { it.id }.filter { it !in ids }.let { ShortcutManagerCompat.removeLongLivedShortcuts(context, it) }
        ShortcutManagerCompat.removeAllDynamicShortcuts(context)
        // A pinned one can't be removed for them, only switched off.
        ShortcutManagerCompat.disableShortcuts(context, ids, "Sign in to Foundry first")
    }

    private fun shortcut(context: Context, id: String, label: String, @DrawableRes icon: Int, intent: Intent) =
        ShortcutInfoCompat.Builder(context, id).setShortLabel(label).setIcon(IconCompat.createWithResource(context, icon)).setIntent(intent).build()
}
