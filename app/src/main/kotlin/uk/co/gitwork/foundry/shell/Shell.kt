package uk.co.gitwork.foundry.shell

import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material3.Badge
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.navigation3.runtime.EntryProviderScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.People
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.atlas.atlasEntries
import uk.co.gitwork.foundry.backstage.backstageEntries
import uk.co.gitwork.foundry.clients.clientEntries
import uk.co.gitwork.foundry.dispatch.dispatchEntries
import uk.co.gitwork.foundry.documents.documentEntries
import uk.co.gitwork.foundry.home.homeEntries
import uk.co.gitwork.foundry.notes.noteEntries
import uk.co.gitwork.foundry.pulse.pulseEntries
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.functions.AssistantFunctions
import uk.co.gitwork.foundry.session.SignedInExtras
import uk.co.gitwork.foundry.share.ClientShortcuts
import uk.co.gitwork.foundry.share.ShareSheet
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.wiki.wikiEntries
import uk.co.gitwork.foundry.work.workEntries
import uk.co.gitwork.foundry.widgets.Widgets

/** For a card that grows into the page it opens (`Modifier.sharedBounds`). */
val LocalSharedTransition = staticCompositionLocalOf<SharedTransitionScope> { error("No SharedTransitionScope") }

/** Opens the side menu, from the button on each tab's search bar. */
val LocalOpenMenu = staticCompositionLocalOf<() -> Unit> { {} }

/** The signed-in app: the tabs, the side menu over everything, and the pages. */
@Composable
fun Shell() {
    val app = LocalApp.current
    val navigator = rememberNavigator()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LifecycleResumeEffect(app) {
        val refreshing = scope.launch { app.refresh(); app.bell.refreshCounts() }
        // What was done in the app shows on the home screen it goes back to.
        onPauseOrDispose { refreshing.cancel(); Widgets.refresh(context) }
    }
    val canUseDispatch = app.me?.canUseDispatch == true
    val assistant = AssistantFunctions.Access(clients = app.canOpenClients, backstage = app.canUseBackstage, monitors = app.canSeeMonitors, team = app.isInternal)
    LaunchedEffect(canUseDispatch, assistant) {
        SignedInExtras.start(context.applicationContext, canUseDispatch, canRecord = app.isInternal, canAddTasks = app.canOpenClients, assistant)
    }
    LaunchedEffect(app.clientBook.clients) { if (app.clientBook.clients != null) ClientShortcuts.keep(context, app.clientBook.menu) }
    /** The tabs this person's role gives them. */
    fun has(tab: Tab) = when (tab) {
        Tab.CLIENTS -> app.canOpenClients
        Tab.DISPATCH -> canUseDispatch
        Tab.NOTES -> app.isInternal
        else -> true
    }
    LaunchedEffect(app.pending, app.lock.isLocked) {
        // Asked for while it's locked: it opens once they've shown it's them.
        if (app.lock.isLocked) return@LaunchedEffect
        val request = app.pending ?: return@LaunchedEffect
        // Clearing it restarts this effect, so nothing here may wait.
        app.pending = null
        scope.launch { drawer.close() }
        when (request) {
            is AppRequest.Open -> if (has(Tab.CLIENTS) || request.link !is NotificationRoute.Client && request.link !is NotificationRoute.Wiki) navigator.open(request.link, context)
            is AppRequest.Page -> if (has(request.tab) && (request.route != MonitorsRoute || app.canSeeMonitors)) navigator.open(request.route, request.tab)
            is AppRequest.PortalRequest -> Unit // A client's, and this is the team's app.
            is AppRequest.Share -> app.sharing = request.shared
            AppRequest.NewTask -> if (app.canOpenClients) { navigator.select(Tab.WORK); app.wantsNewTask = true }
            AppRequest.AskDispatch -> if (canUseDispatch) navigator.select(Tab.DISPATCH)
            AppRequest.NewToDo -> { navigator.select(Tab.WORK); app.wantsNewToDo = true }
            AppRequest.Record -> if (app.isInternal) { navigator.select(Tab.NOTES); app.wantsRecording = true }
            AppRequest.Search -> { navigator.select(Tab.HOME); app.wantsSearch = true }
        }
    }

    CompositionLocalProvider(LocalNavigator provides navigator, LocalOpenMenu provides { scope.launch { drawer.open() } }) {
        ModalNavigationDrawer(
            drawerContent = { SideMenu(drawer) { scope.launch { drawer.close() } } },
            drawerState = drawer,
            // Swiped open only from a tab's own page: deeper in, the edge belongs to Back.
            gesturesEnabled = navigator.isAtRoot || drawer.isOpen,
        ) {
            val tabs = Tab.team.filter(::has)
            // A role changed while the app was open: nobody is left on a tab they no longer have.
            LaunchedEffect(tabs) { if (navigator.tab !in tabs) navigator.select(Tab.HOME) }
            Tabs(navigator, tabs, Modifier.opensMenu(drawer, navigator.isAtRoot)) { Pages(navigator, Tab.team) {
                homeEntries()
                atlasEntries()
                workEntries()
                clientEntries()
                wikiEntries()
                noteEntries()
                dispatchEntries()
                documentEntries()
                pulseEntries()
                backstageEntries()
            } }
        }
        app.sharing?.let { shared ->
            key(shared) { ShareSheet(shared, onToDo = { app.toDoWords = shared.words; navigator.select(Tab.WORK) }) { app.sharing = null } }
        }
    }
}

@Composable
internal fun Tabs(navigator: Navigator, tabs: List<Tab>, modifier: Modifier = Modifier, badge: (Tab) -> Int = { 0 }, content: @Composable () -> Unit) {
    val type = NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfoV2())
    val isBar = type == NavigationSuiteType.ShortNavigationBarCompact || type == NavigationSuiteType.ShortNavigationBarMedium
    val state = rememberNavigationSuiteScaffoldState()
    val shows = tabs.size > 1 && (navigator.isAtRoot || !isBar)
    LaunchedEffect(shows) { if (shows) state.show() else state.hide() }
    NavigationSuiteScaffold(
        navigationItems = {
            tabs.forEach { tab ->
                val count = badge(tab)
                val selected = navigator.tab == tab
                NavigationSuiteItem(
                    selected, onClick = { navigator.select(tab) },
                    icon = { Icon(if (selected) tab.selectedIcon else tab.icon, null) },
                    label = {
                        // The rail is narrow for large text.
                        Text(
                            tab.title, if (isBar) Modifier else Modifier.padding(horizontal = 6.dp),
                            maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, LocalTextStyle.current.fontSize),
                        )
                    },
                    navigationSuiteType = type,
                    badge = if (count == 0) null else { { Badge(Modifier.semantics { contentDescription = "$count waiting on you" }) { Text("$count") } } },
                )
            }
        },
        modifier = modifier,
        navigationSuiteType = type,
        state = state,
        content = content,
    )
}

private val Tab.icon: ImageVector get() = when (this) {
    Tab.HOME -> Icons.Outlined.Home
    Tab.WORK -> Icons.Outlined.CheckCircle
    Tab.CLIENTS -> Icons.Outlined.People
    Tab.NOTES -> Icons.Outlined.Mic
    Tab.DISPATCH -> Icons.Outlined.Forum
    Tab.PORTAL_HOME -> Icons.Outlined.Home
    Tab.PORTAL_PLAN -> Icons.Outlined.Map
    Tab.PORTAL_REQUESTS -> Icons.Outlined.Inbox
    Tab.PORTAL_CHANGELOG -> Icons.Outlined.NewReleases
}

private val Tab.selectedIcon: ImageVector get() = when (this) {
    Tab.HOME -> Icons.Rounded.Home
    Tab.WORK -> Icons.Rounded.CheckCircle
    Tab.CLIENTS -> Icons.Rounded.People
    Tab.NOTES -> Icons.Rounded.Mic
    Tab.DISPATCH -> Icons.Rounded.Forum
    Tab.PORTAL_HOME -> Icons.Rounded.Home
    Tab.PORTAL_PLAN -> Icons.Rounded.Map
    Tab.PORTAL_REQUESTS -> Icons.Rounded.Inbox
    Tab.PORTAL_CHANGELOG -> Icons.Rounded.NewReleases
}

/** Two panes where they fit. Material gives a new pane the focus, which in a list opens its search: right for a keyboard, wrong for a finger. */
@Composable
private fun paneDirective(): PaneScaffoldDirective = with(calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2())) {
    PaneScaffoldDirective(
        maxHorizontalPartitions, horizontalPartitionSpacerSize, maxVerticalPartitions, verticalPartitionSpacerSize,
        defaultPanePreferredWidth, defaultPanePreferredHeight, excludedBounds,
        shouldAutoFocusCurrentDestination = LocalInputModeManager.current.inputMode == InputMode.Keyboard,
    )
}

@Composable
internal fun Pages(navigator: Navigator, tabs: List<Tab>, pages: EntryProviderScope<NavKey>.() -> Unit) {
    val provider = remember { entryProvider<NavKey>(builder = pages) }
    // Every tab's pages stay remembered, so coming back finds the list where you left it.
    val entries = tabs.associateWith { tab ->
        rememberDecoratedNavEntries(
            navigator.stack(tab),
            listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
            provider,
        )
    }
    val shown = if (navigator.tab == navigator.home) entries.getValue(navigator.home)
    else entries.getValue(navigator.home).take(1) + entries.getValue(navigator.tab)

    val slide = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val grow = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    fun move(enter: EnterTransition, exit: ExitTransition): ContentTransform =
        if (navigator.movedTab) fadeIn(fade) + scaleIn(grow, initialScale = 0.96f) togetherWith fadeOut(fade) else enter togetherWith exit

    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransition provides this) {
            NavDisplay(
                entries = shown,
                // The page colour runs between two panes, and behind one that has nothing in it yet.
                modifier = Modifier.fillMaxSize().background(FoundryTheme.page),
                sceneStrategies = listOf(rememberListDetailSceneStrategy(directive = paneDirective())),
                sharedTransitionScope = this,
                transitionSpec = { move(slideInHorizontally(slide) { it }, slideOutHorizontally(slide) { -it / 4 }) },
                popTransitionSpec = { move(slideInHorizontally(slide) { -it / 4 }, slideOutHorizontally(slide) { it }) },
                onBack = navigator::back,
            )
        }
    }
}
