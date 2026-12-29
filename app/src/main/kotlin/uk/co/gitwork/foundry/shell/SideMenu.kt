package uk.co.gitwork.foundry.shell

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.DrawerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.atlas.AtlasMark
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ClientMark

/** Everything that isn't a tab, and your clients. Google's own drawer: it lies over the app from the left. */
@Composable
fun SideMenu(state: DrawerState, close: () -> Unit) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    LaunchedEffect(state.isOpen) { if (state.isOpen) app.clientBook.refresh() }

    fun go(route: Route, on: Tab = Tab.HOME) {
        close()
        navigator.open(route, on)
    }

    ModalDrawerSheet(state) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp)) {
            Surface(onClick = { go(AccountRoute) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Avatar(app.name, app.api.absoluteUrl(app.me?.avatarUrl), size = 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(app.name, style = MaterialTheme.typography.titleMediumEmphasized)
                        app.me?.workspace?.name?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            if (app.isInternal) {
                Item("Notifications", Icons.Rounded.Notifications, NotificationsRoute, count = app.bell.unread, go = ::go)
                Item("Messages", Icons.AutoMirrored.Rounded.Message, MessagesRoute, go = ::go)
                Item("Calendar", Icons.Rounded.CalendarMonth, CalendarRoute, go = ::go)
                if (app.canUseAtlas) Item("Atlas", { AtlasMark() }, AtlasRoute, go = ::go)
                if (app.sees("codeclear")) Item("People", Icons.Rounded.Groups, PeopleRoute, go = ::go)
                if (app.canUseBackstage) Item("Backstage", Icons.Rounded.BeachAccess, BackstageRoute(), go = ::go)
                if (app.sees("proposals")) Item("Documents", Icons.Rounded.Description, DocumentsRoute, go = ::go)
                if (app.sees("pulse")) Item("Pulse", Icons.Rounded.Speed, PulseRoute, go = ::go)
                if (app.canSeeMonitors) Item("Monitors", Icons.Rounded.MonitorHeart, MonitorsRoute, go = ::go)
            }
            val clients = app.clientBook.menu
            if (clients.isNotEmpty()) {
                Heading("Your clients")
                clients.take(8).forEach { client ->
                    val route = ClientRoute(client.slug, client.name)
                    NavigationDrawerItem(
                        label = { Text(client.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = (navigator.current as? ClientRoute)?.slug == client.slug,
                        onClick = { go(route, Tab.CLIENTS) },
                        icon = { ClientMark(client.name, app.api.absoluteUrl(client.logoUrl), client.brandColour, size = 28.dp) },
                    )
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            NavigationDrawerItem(
                { Text("Notification settings") }, selected = false, onClick = { close(); openNotificationSettings(context) },
                icon = { Icon(Icons.Rounded.Settings, null) },
            )
            NavigationDrawerItem(
                { Text("Open Foundry on the web") }, selected = false, onClick = { close(); openWeb(context, "/app") },
                icon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
            )
        }
    }
}

@Composable
private fun Item(title: String, icon: ImageVector, route: Route, count: Int = 0, go: (Route, Tab) -> Unit) = Item(title, { Icon(icon, null) }, route, count, go)

@Composable
private fun Item(title: String, icon: @Composable () -> Unit, route: Route, count: Int = 0, go: (Route, Tab) -> Unit) = NavigationDrawerItem(
    label = { Text(title) },
    selected = LocalNavigator.current.current::class == route::class,
    onClick = { go(route, Tab.HOME) },
    icon = icon,
    badge = if (count == 0) null else { { Text("$count", Modifier.semantics { contentDescription = "$count unread" }) } },
)

@Composable
internal fun Heading(text: String) = Text(
    text, Modifier.padding(start = 16.dp, top = 24.dp, bottom = 12.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

fun openNotificationSettings(context: Context) = context.startActivity(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
)
