package uk.co.gitwork.foundry.portal

import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.wiki.SharedRequest
import uk.co.gitwork.foundry.wiki.RequestStart
import uk.co.gitwork.foundry.share.Shared
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.PortalSession
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.SignedInExtras
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.Heading
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.LocalOpenMenu
import uk.co.gitwork.foundry.shell.MenuButton
import uk.co.gitwork.foundry.shell.Pages
import uk.co.gitwork.foundry.shell.PortalAccountRoute
import uk.co.gitwork.foundry.shell.PortalBoardRoute
import uk.co.gitwork.foundry.shell.PortalCardRoute
import uk.co.gitwork.foundry.shell.PortalChangelogRoute
import uk.co.gitwork.foundry.shell.PortalHomeRoute
import uk.co.gitwork.foundry.shell.PortalPlanRoute
import uk.co.gitwork.foundry.shell.PortalRequestsRoute
import uk.co.gitwork.foundry.shell.PortalWebRoute
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.shell.Tabs
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.shell.opensMenu
import uk.co.gitwork.foundry.shell.rememberNavigator
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.LocalPageMenu
import uk.co.gitwork.foundry.welcome.WelcomeGate
import uk.co.gitwork.foundry.wiki.SectionPage
import uk.co.gitwork.foundry.wiki.WikiFrame
import uk.co.gitwork.foundry.wiki.WikiModel
import uk.co.gitwork.foundry.wiki.icon
import uk.co.gitwork.foundry.wiki.isNative
import uk.co.gitwork.foundry.wiki.wikiEntries
import uk.co.gitwork.foundry.wiki.wikiModel

/** A client, signed in: their wiki, or the list to pick from when their email opens several. */
@Composable
fun PortalRoot() {
    // Kept while signing out fades it away, when there's no session left to ask.
    val session = LocalApp.current.portalSession ?: return
    val context = LocalContext.current
    LaunchedEffect(session.wiki?.token) { SignedInExtras.startClient(context.applicationContext) }
    WelcomeGate {
        AnimatedContent(session.wiki, label = "wiki", contentKey = { it?.token }) { wiki ->
            if (wiki == null) WikiChooser(session) else key(wiki.token) { PortalShell(session, wiki) }
        }
    }
}

/** A link to one section of a wiki shows that section and nothing round it, as on the web. */
internal val ClientWiki.isOneSection: Boolean get() = visibleSections?.let { it.size == 1 && it.first() != "dashboard" } == true

/** The client's app: the team's shell, with their own wiki in it. */
@Composable
fun PortalShell(session: PortalSession, wiki: PortalSession.Wiki) {
    val app = LocalApp.current
    val navigator = rememberNavigator(Tab.client)
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    val model = wikiModel(wiki.slug)
    LifecycleResumeEffect(model) {
        val reading = scope.launch {
            model.freshen()
            // Home says what's ready to check, which only the Plan knows.
            if (WikiSectionId.BOARD in model.sections) model.loadPlan()
        }
        onPauseOrDispose { reading.cancel() }
    }
    LaunchedEffect(app.pending, app.lock.isLocked) {
        // Asked for while it's locked: it opens once they've shown it's them.
        if (app.lock.isLocked) return@LaunchedEffect
        val request = app.pending ?: return@LaunchedEffect
        app.pending = null
        if (request is AppRequest.Share) app.sharing = request.shared
        if (request is AppRequest.PortalRequest) navigator.open(WikiPageRoute(wiki.slug, WikiSectionId.INTAKE, request.id), Tab.PORTAL_REQUESTS)
    }
    app.sharing?.let { shared ->
        val pages by produceState<Shared.Pages?>(null, shared) { value = shared.read(context) }
        pages?.let { read ->
            key(shared) {
                SharedRequest(wiki.slug, RequestStart(shared.words.title, shared.words.details, read.pictures.firstOrNull(), read.pictures.size), { app.sharing = null }) { said -> scope.launch { snackbar.showSnackbar(said) } }
            }
        }
    }
    val tabs = if (model.wiki?.isOneSection == true) listOf(Tab.PORTAL_HOME) else Tab.client.filter { it.section == null || it.section in model.sections }
    ClientTheme(model.name, app.api.absoluteUrl(model.logoUrl), model.brandColour) {
        CompositionLocalProvider(LocalNavigator provides navigator, LocalOpenMenu provides { scope.launch { drawer.open() } }) {
            ModalNavigationDrawer(
                drawerContent = { PortalMenu(model, session, tabs, drawer) { scope.launch { drawer.close() } } },
                drawerState = drawer,
                gesturesEnabled = navigator.isAtRoot || drawer.isOpen,
            ) {
                Tabs(navigator, tabs, Modifier.opensMenu(drawer, navigator.isAtRoot), badge = { tab -> if (tab == Tab.PORTAL_REQUESTS) model.wiki?.blockers.orEmpty().count { !it.isAnswered } else 0 }) {
                    Pages(navigator, Tab.client) { portalEntries(); wikiEntries() }
                }
            }
        }
    }
}

private fun EntryProviderScope<NavKey>.portalEntries() {
    entry<PortalHomeRoute> {
        TabRoot { model, wiki -> if (wiki.isOneSection) OnlySection(model, wiki) else PortalHome(model, wiki) }
    }
    entry<PortalPlanRoute> { TabRoot { model, wiki -> SectionPage(model, wiki, WikiSectionId.BOARD) } }
    entry<PortalRequestsRoute> { TabRoot { model, wiki -> SectionPage(model, wiki, WikiSectionId.INTAKE) } }
    entry<PortalChangelogRoute> { TabRoot { model, wiki -> SectionPage(model, wiki, WikiSectionId.CHANGELOG) } }
    entry<PortalBoardRoute> { InWiki { model, _ -> PortalBoard(model) } }
    entry<PortalCardRoute> { route -> InWiki { model, _ -> PortalCardPage(model, route.id) } }
    entry<PortalWebRoute> { route -> InWiki { model, wiki -> PortalWebPage(model, wiki, route.section) } }
    entry<PortalAccountRoute> { InWiki { model, _ -> PortalAccount(model) } }
}

@Composable
private fun InWiki(page: @Composable (WikiModel, ClientWiki) -> Unit) {
    val wiki = LocalApp.current.portalSession?.wiki ?: return
    WikiFrame(wiki.slug, wiki.name, page)
}

/** A tab's own page has the menu where another page has Back. */
@Composable
private fun TabRoot(page: @Composable (WikiModel, ClientWiki) -> Unit) =
    CompositionLocalProvider(LocalPageMenu provides { MenuButton() }) { InWiki(page) }

@Composable
private fun OnlySection(model: WikiModel, wiki: ClientWiki) {
    val section = model.sections.firstOrNull() ?: return PortalHome(model, wiki)
    if (section.isNative) SectionPage(model, wiki, section) else PortalWebPage(model, wiki, section)
}

/** The team's menu, with what a client has in it: the rest of their wiki, and their other wikis. */
@Composable
private fun PortalMenu(model: WikiModel, session: PortalSession, tabs: List<Tab>, state: DrawerState, close: () -> Unit) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    fun go(route: Route) {
        close()
        navigator.open(route, Tab.PORTAL_HOME)
    }
    ModalDrawerSheet(state) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp)) {
            Surface(onClick = { go(PortalAccountRoute) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    ClientMark(model.name, app.api.absoluteUrl(model.logoUrl), model.brandColour, size = 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(model.name, style = MaterialTheme.typography.titleMediumEmphasized)
                        Text(session.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (model.wiki?.isOneSection != true) model.sections.filter { section -> tabs.none { it.section == section } }.forEach { section ->
                NavigationDrawerItem(
                    label = { Text(section.title) },
                    selected = when (val page = navigator.current) { is WikiPageRoute -> page.section == section; is PortalWebRoute -> page.section == section; else -> false },
                    onClick = { go(if (section.isNative) WikiPageRoute(model.slug, section) else PortalWebRoute(section)) },
                    icon = { Icon(section.icon, null) },
                )
            }
            if (session.wikis.size > 1) {
                Heading("Your wikis")
                session.wikis.forEach { wiki ->
                    NavigationDrawerItem(
                        label = { Text(wiki.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = wiki.token == session.chosen,
                        onClick = { close(); app.choose(wiki) },
                        icon = { ClientMark(wiki.name, null, null, size = 28.dp) },
                    )
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            NavigationDrawerItem(
                { Text("Open on the web") }, selected = false, onClick = { close(); openWeb(context, model.webUrl()) },
                icon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
            )
        }
    }
}
