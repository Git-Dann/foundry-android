package uk.co.gitwork.foundry.session

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.notes.NoteNotices
import uk.co.gitwork.foundry.notifications.NewsCheck
import uk.co.gitwork.foundry.shell.AppRequest

/** What the phone does for someone outside the app while they're signed in: shortcuts, and the check for news. */
object SignedInExtras {
    private val ids = listOf("ask-dispatch", "new-to-do", "search", "record")

    fun start(context: Context, canUseDispatch: Boolean, canRecord: Boolean) {
        NewsCheck.start(context)
        if (canRecord) { NoteNotices.start(context); context.foundry.recordings.start() }
        val shortcuts = listOfNotNull(
            shortcut(context, ids[3], "Record", R.drawable.shortcut_record, AppRequest.record(context)).takeIf { canRecord },
            shortcut(context, ids[0], "Ask Dispatch", R.drawable.shortcut_dispatch, AppRequest.askDispatch(context)).takeIf { canUseDispatch },
            shortcut(context, ids[1], "New to-do", R.drawable.shortcut_new_to_do, AppRequest.newToDo(context)),
            shortcut(context, ids[2], "Search", R.drawable.shortcut_search, AppRequest.search(context)),
        )
        // One pinned to the home screen was switched off at the last sign-out.
        ShortcutManagerCompat.enableShortcuts(context, shortcuts)
        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
    }

    fun clear(context: Context) {
        NewsCheck.stop(context)
        ShortcutManagerCompat.removeAllDynamicShortcuts(context)
        // A pinned one can't be removed for them, only switched off.
        ShortcutManagerCompat.disableShortcuts(context, ids, "Sign in to Foundry first")
    }

    private fun shortcut(context: Context, id: String, label: String, @DrawableRes icon: Int, intent: Intent) =
        ShortcutInfoCompat.Builder(context, id).setShortLabel(label).setIcon(IconCompat.createWithResource(context, icon)).setIntent(intent).build()
}
