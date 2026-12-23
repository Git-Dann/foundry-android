package uk.co.gitwork.foundry.shell

import android.content.Context
import android.content.Intent
import uk.co.gitwork.foundry.MainActivity
import uk.co.gitwork.foundry.core.model.NotificationRoute

/** Something asked for from outside the app: a notification, a widget or a shortcut. */
sealed interface AppRequest {
    data class Open(val link: NotificationRoute) : AppRequest
    data object AskDispatch : AppRequest
    data object NewToDo : AppRequest
    data object Search : AppRequest

    companion object {
        private const val PATH = "path"
        private const val ACTION = "uk.co.gitwork.foundry."

        fun of(intent: Intent): AppRequest? = when (intent.action) {
            ACTION + "ASK_DISPATCH" -> AskDispatch
            ACTION + "NEW_TO_DO" -> NewToDo
            ACTION + "SEARCH" -> Search
            // Only ever a path on Foundry itself: NotificationRoute refuses anything else.
            ACTION + "OPEN" -> intent.getStringExtra(PATH)?.let { NotificationRoute.of(it) }?.let(::Open)
            else -> null
        }

        fun intent(context: Context, request: AppRequest): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .setAction(
                ACTION + when (request) {
                    is Open -> "OPEN"
                    AskDispatch -> "ASK_DISPATCH"
                    NewToDo -> "NEW_TO_DO"
                    Search -> "SEARCH"
                },
            )

        fun open(context: Context, path: String): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).setAction(ACTION + "OPEN").putExtra(PATH, path)
    }
}
