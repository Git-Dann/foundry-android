package uk.co.gitwork.foundry.dispatch

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.shell.DocumentRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.Navigator
import uk.co.gitwork.foundry.shell.PersonRoute
import uk.co.gitwork.foundry.shell.PulseReportRoute
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.WikiRoute
import uk.co.gitwork.foundry.shell.openWeb

/** A link Dispatch gave. What the app has a page for opens on top of the chat, so Back returns to the answer. */
internal fun openFromChat(link: String, navigator: Navigator, context: Context) {
    val route = pathOnFoundry(link, context)?.let { NotificationRoute.of(it) }
    when (route) {
        is NotificationRoute.Task -> navigator.open(TaskRoute(route.id, route.clientSlug))
        is NotificationRoute.Client -> navigator.open(ClientRoute(route.slug))
        is NotificationRoute.Wiki -> navigator.open(WikiRoute(route.slug, route.section))
        is NotificationRoute.Document -> navigator.open(DocumentRoute(route.id))
        is NotificationRoute.PulseReport -> navigator.open(PulseReportRoute(route.scanId))
        is NotificationRoute.Person -> navigator.open(PersonRoute(route.recordId))
        null -> openWeb(context, link)
        else -> navigator.open(route, context)
    }
}

/** `/app/portal/…` from a path or a full address on Foundry itself; null for anywhere else. */
private fun pathOnFoundry(link: String, context: Context): String? {
    if (link.startsWith("/")) return link
    val url = link.toHttpUrlOrNull() ?: return null
    if (url.host != context.foundry.api.baseUrl.host) return null
    return url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty() + url.encodedFragment?.let { "#$it" }.orEmpty()
}

/** Makes the links inside an answer open the same way. */
@Composable
internal fun rememberChatUriHandler(): UriHandler {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val phone = LocalUriHandler.current
    return remember(navigator, context, phone) {
        object : UriHandler {
            override fun openUri(uri: String) = if (uri.startsWith("http")) openFromChat(uri, navigator, context) else phone.openUri(uri)
        }
    }
}
