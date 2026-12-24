package uk.co.gitwork.foundry.shell

import android.content.Context
import android.content.Intent
import uk.co.gitwork.foundry.MainActivity
import uk.co.gitwork.foundry.core.model.NotificationRoute

/** Something asked for from outside the pages: a notification or a shortcut. */
sealed interface AppRequest {
    data class Open(val link: NotificationRoute) : AppRequest
    data class Page(val route: Route, val tab: Tab) : AppRequest
    data object AskDispatch : AppRequest
    data object NewToDo : AppRequest
    data object Search : AppRequest
    data object Record : AppRequest

    companion object {
        private const val PATH = "path"
        private const val NOTE = "note"
        private const val ACTION = "uk.co.gitwork.foundry."

        fun of(intent: Intent): AppRequest? = when (intent.action) {
            ACTION + "ASK_DISPATCH" -> AskDispatch
            ACTION + "NEW_TO_DO" -> NewToDo
            ACTION + "SEARCH" -> Search
            ACTION + "RECORD" -> Record
            ACTION + "RECORDER" -> Page(RecorderRoute, Tab.NOTES)
            ACTION + "NOTES" -> Page(NotesRoute, Tab.NOTES)
            ACTION + "NOTE" -> intent.getStringExtra(NOTE)?.let { Page(NoteRoute(it), Tab.NOTES) }
            // Only ever a path on Foundry itself: NotificationRoute refuses anything else.
            ACTION + "OPEN" -> intent.getStringExtra(PATH)?.let { NotificationRoute.of(it) }?.let(::Open)
            else -> null
        }

        fun askDispatch(context: Context) = intent(context, "ASK_DISPATCH")
        fun newToDo(context: Context) = intent(context, "NEW_TO_DO")
        fun search(context: Context) = intent(context, "SEARCH")

        /** Starts a recording, as the Record button does. */
        fun record(context: Context) = intent(context, "RECORD")
        fun recorder(context: Context) = intent(context, "RECORDER")
        fun notes(context: Context) = intent(context, "NOTES")
        /** A note by its own id, or by that of the recording it's being made from. */
        fun note(context: Context, id: String) = intent(context, "NOTE").putExtra(NOTE, id)

        /** Opens a page on Foundry by its address (`/app/portal/…`). */
        fun open(context: Context, path: String) = intent(context, "OPEN").putExtra(PATH, path)

        private fun intent(context: Context, action: String) =
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).setAction(ACTION + action)
    }
}
