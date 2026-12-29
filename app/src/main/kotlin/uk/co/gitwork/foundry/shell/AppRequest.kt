package uk.co.gitwork.foundry.shell

import android.content.Context
import android.content.Intent
import uk.co.gitwork.foundry.MainActivity
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.share.Shared

/** Something asked for from outside the pages: a notification, a shortcut, a tile, a widget or another app sharing. */
sealed interface AppRequest {
    data class Open(val link: NotificationRoute) : AppRequest
    data class Page(val route: Route, val tab: Tab) : AppRequest
    data object AskDispatch : AppRequest
    data object NewToDo : AppRequest
    data object NewTask : AppRequest
    data object Search : AppRequest
    data object Record : AppRequest
    data class Share(val shared: Shared) : AppRequest
    /** One of a client's own requests, in their own app. */
    data class PortalRequest(val id: String) : AppRequest

    companion object {
        private const val PATH = "path"
        private const val NOTE = "note"
        private const val ACTION = "uk.co.gitwork.foundry."

        fun of(intent: Intent): AppRequest? = when (intent.action) {
            ACTION + "ASK_DISPATCH" -> AskDispatch
            ACTION + "NEW_TO_DO" -> NewToDo
            ACTION + "NEW_TASK" -> NewTask
            ACTION + "MY_WORK" -> Page(WorkRoute, Tab.WORK)
            ACTION + "MESSAGES" -> Page(MessagesRoute, Tab.HOME)
            ACTION + "NOTIFICATIONS" -> Page(NotificationsRoute, Tab.HOME)
            ACTION + "MONITORS" -> Page(MonitorsRoute, Tab.HOME)
            ACTION + "NEEDS_YOU" -> Page(NeedsYouRoute, Tab.HOME)
            ACTION + "CALENDAR" -> Page(CalendarRoute, Tab.HOME)
            ACTION + "PORTAL_REQUEST" -> intent.getStringExtra(NOTE)?.let(::PortalRequest)
            ACTION + "SEARCH" -> Search
            ACTION + "RECORD" -> Record
            ACTION + "RECORDER" -> Page(RecorderRoute, Tab.NOTES)
            ACTION + "NOTES" -> Page(NotesRoute, Tab.NOTES)
            ACTION + "NOTE" -> intent.getStringExtra(NOTE)?.let { Page(NoteRoute(it), Tab.NOTES) }
            // Only ever a path on Foundry itself: NotificationRoute refuses anything else.
            ACTION + "OPEN" -> intent.getStringExtra(PATH)?.let { NotificationRoute.of(it) }?.let(::Open)
            else -> Shared.of(intent)?.let(::Share)
        }

        fun askDispatch(context: Context) = intent(context, "ASK_DISPATCH")
        fun newToDo(context: Context) = intent(context, "NEW_TO_DO")
        fun search(context: Context) = intent(context, "SEARCH")
        fun newTask(context: Context) = intent(context, "NEW_TASK")
        fun myWork(context: Context) = intent(context, "MY_WORK")
        fun messages(context: Context) = intent(context, "MESSAGES")
        fun notifications(context: Context) = intent(context, "NOTIFICATIONS")
        fun monitors(context: Context) = intent(context, "MONITORS")
        fun needsYou(context: Context) = intent(context, "NEEDS_YOU")
        fun calendar(context: Context) = intent(context, "CALENDAR")
        fun portalRequest(context: Context, id: String) = intent(context, "PORTAL_REQUEST").putExtra(NOTE, id)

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
