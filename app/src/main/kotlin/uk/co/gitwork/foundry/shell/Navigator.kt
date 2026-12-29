package uk.co.gitwork.foundry.shell

import android.content.Context
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.net.toUri
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.foundry

/** [section] is the part of their wiki a client's tab shows. */
enum class Tab(val root: Route, val title: String, val section: WikiSectionId? = null) {
    HOME(HomeRoute, "Home"),
    WORK(WorkRoute, "Work"),
    CLIENTS(ClientsRoute, "Clients"),
    NOTES(NotesRoute, "Notes"),
    DISPATCH(DispatchRoute, "Dispatch"),

    // A client's, in the same places.
    PORTAL_HOME(PortalHomeRoute, "Home"),
    PORTAL_PLAN(PortalPlanRoute, "Plan", WikiSectionId.BOARD),
    PORTAL_REQUESTS(PortalRequestsRoute, "Requests", WikiSectionId.INTAKE),
    PORTAL_CHANGELOG(PortalChangelogRoute, "Changelog", WikiSectionId.CHANGELOG);

    companion object {
        val team = listOf(HOME, WORK, CLIENTS, NOTES, DISPATCH)
        val client = listOf(PORTAL_HOME, PORTAL_PLAN, PORTAL_REQUESTS, PORTAL_CHANGELOG)
    }
}

/**
 * Where the app is: one back stack for each tab, kept while you're on another. Back from a tab's own
 * page goes to Home, and from Home it leaves the app, as Google's apps do.
 */
class Navigator(selected: MutableState<Tab>, private val stacks: Map<Tab, NavBackStack<NavKey>>) {
    /** The first tab, where Back ends up. */
    val home: Tab = stacks.keys.first()
    var tab: Tab by selected
        private set

    /** The last move was between tabs, which fades through instead of sliding. */
    var movedTab by mutableStateOf(false)
        private set

    /** Counts up each time the tab you're already on is tapped, so its list can go to the top. */
    var reselected by mutableStateOf(0)
        private set

    val current: NavKey get() = stack(tab).last()
    val isAtRoot: Boolean get() = stack(tab).size == 1

    fun stack(tab: Tab): NavBackStack<NavKey> = stacks.getValue(tab)

    fun select(to: Tab) {
        if (to != tab) {
            movedTab = true
            tab = to
        } else if (!isAtRoot) {
            movedTab = false
            stack(to).run { while (size > 1) removeAt(lastIndex) }
        } else reselected++
    }

    /** Opens a page on top of this one. A part of a client's wiki that has its own tab opens there. */
    fun open(route: Route) {
        val own = (route as? WikiPageRoute)?.takeIf { it.item == null }?.let { page -> stacks.keys.firstOrNull { it.section == page.section } }
        if (own != null) return open(own.root, own)
        if (current == route) return
        movedTab = false
        stack(tab).add(route)
    }

    /** Opens a page in the tab it belongs to, so Back goes somewhere that makes sense. */
    fun open(route: Route, on: Tab) {
        val moving = on != tab
        tab = on
        if (route != on.root && current != route) stack(on).add(route)
        movedTab = moving
    }

    /** Puts a page where this one was, so Back doesn't return to something that's over. */
    fun replace(route: Route) {
        movedTab = false
        stack(tab).run { this[lastIndex] = route }
    }

    fun back() {
        if (!isAtRoot) {
            movedTab = false
            stack(tab).removeAt(stack(tab).lastIndex)
        } else if (tab != home) {
            movedTab = true
            tab = home
        }
    }

    /** Where a notification, a search hit or a link on Foundry goes. A page the app doesn't have opens on the web. */
    fun open(link: NotificationRoute, context: Context) {
        when (link) {
            is NotificationRoute.Client -> open(ClientRoute(link.slug), Tab.CLIENTS)
            is NotificationRoute.Wiki -> open(WikiRoute(link.slug, link.section), Tab.CLIENTS)
            is NotificationRoute.Task -> open(TaskRoute(link.id, link.clientSlug), Tab.WORK)
            is NotificationRoute.Message -> open(MessageRoute(link.id), Tab.HOME)
            NotificationRoute.Backstage -> open(BackstageRoute(), Tab.HOME)
            NotificationRoute.Monitors -> open(MonitorsRoute, Tab.HOME)
            NotificationRoute.Documents -> open(DocumentsRoute, Tab.HOME)
            is NotificationRoute.Document -> open(DocumentRoute(link.id), Tab.HOME)
            NotificationRoute.Pulse -> open(PulseRoute, Tab.HOME)
            is NotificationRoute.PulseReport -> open(PulseReportRoute(link.scanId), Tab.HOME)
            is NotificationRoute.Person -> open(PersonRoute(link.recordId), Tab.HOME)
            is NotificationRoute.Web -> openWeb(context, link.path)
        }
    }
}

@Composable
fun rememberNavigator(tabs: List<Tab> = Tab.team): Navigator {
    val selected = rememberSaveable { mutableStateOf(tabs.first()) }
    val stacks = tabs.associateWith { rememberNavBackStack(it.root) }
    return remember(selected, stacks.values.toList()) { Navigator(selected, stacks) }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("No Navigator") }

/** A page on Foundry's web, or any other address, in a Chrome tab over the app. */
fun openWeb(context: Context, link: String?) {
    val address = context.foundry.api.absoluteUrl(link)?.toUri() ?: return
    if (address.scheme !in setOf("https", "http")) return
    CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, address)
}
