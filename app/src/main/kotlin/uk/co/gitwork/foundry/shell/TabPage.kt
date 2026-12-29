package uk.co.gitwork.foundry.shell

import androidx.compose.runtime.remember
import uk.co.gitwork.foundry.ui.LocalAddLabel
import uk.co.gitwork.foundry.ui.AddLabel
import androidx.compose.runtime.CompositionLocalProvider
import uk.co.gitwork.foundry.ui.PageSnackbar
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExpandedFullScreenContainedSearchBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberContainedSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.core.model.SearchHit
import uk.co.gitwork.foundry.search.SearchModel
import uk.co.gitwork.foundry.search.SearchResultsList
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.FoundryTheme

/**
 * A tab's own page. The bar is Google's search bar, as in Gmail and Drive: the menu on the left, the
 * search for everything, and your picture on the right. It slides away as you scroll down.
 */
@Composable
fun TabPage(
    modifier: Modifier = Modifier,
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = viewModel { SearchModel(app) }
    val bar = rememberContainedSearchBarState()
    val scroll = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()

    LaunchedEffect(app.wantsSearch) {
        if (app.wantsSearch) { app.wantsSearch = false; bar.animateToExpanded() }
    }
    LaunchedEffect(bar.targetValue) {
        if (bar.targetValue == SearchBarValue.Expanded) { if (app.clientBook.clients == null) app.clientBook.refresh() } else model.text.clearText()
    }

    fun leave(then: () -> Unit) {
        model.remember()
        scope.launch { bar.animateToCollapsed() }
        then()
    }

    /** Something the app has a page for opens there; anything else on the web. */
    fun open(hit: SearchHit) = leave {
        val slug = hit.clientSlug
        val task = hit.taskId
        val link = NotificationRoute.of(hit.href)
        when {
            task != null && slug != null -> navigator.open(TaskRoute(task, slug, hit.title))
            link != null && link.isNative -> navigator.open(link, context)
            slug != null && hit.group == SearchHit.Group.REQUESTS -> navigator.open(ClientRoute(slug))
            else -> openWeb(context, hit.href)
        }
    }

    val field: @Composable () -> Unit = {
        val expanded = bar.targetValue == SearchBarValue.Expanded
        SearchBarDefaults.InputField(
            textFieldState = model.text,
            searchBarState = bar,
            onSearch = { model.remember() },
            placeholder = { Text(if (expanded) "Clients, tasks, meetings, people" else "Search", Modifier.clearAndSetSemantics {}, maxLines = 1) },
            leadingIcon = if (!expanded) null else {
                { IconButton({ scope.launch { bar.animateToCollapsed() } }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }
            },
            trailingIcon = if (!expanded || model.text.text.isEmpty()) null else {
                { IconButton(model::clear) { Icon(Icons.Rounded.Close, "Clear") } }
            },
        )
    }

    val label = remember { AddLabel() }
    Scaffold(
        modifier.nestedScroll(scroll.nestedScrollConnection).nestedScroll(label),
        topBar = {
            AppBarWithSearch(
                bar, field, scrollBehavior = scroll,
                colors = SearchBarDefaults.appBarWithSearchColors(
                    searchBarColors = SearchBarDefaults.colors(containerColor = FoundryTheme.card),
                    appBarContainerColor = FoundryTheme.page, scrolledAppBarContainerColor = FoundryTheme.page,
                ),
                navigationIcon = { MenuButton() },
                actions = { AccountButton() },
            )
            ExpandedFullScreenContainedSearchBar(bar, field) {
                SearchResultsList(model, onClient = { leave { navigator.open(ClientRoute(it.slug, it.name)) } }, onHit = ::open)
            }
        },
        floatingActionButton = { CompositionLocalProvider(LocalAddLabel provides label, floatingActionButton) },
        containerColor = FoundryTheme.page,
        snackbarHost = { PageSnackbar() },
    ) { content(it) }
}

/** Opens the side menu, with a dot while there's something unread in it. */
@Composable
internal fun MenuButton() {
    val unread = LocalApp.current.bell.unread
    IconButton(LocalOpenMenu.current) {
        BadgedBox({ if (unread > 0) Badge() }) { Icon(Icons.Rounded.Menu, if (unread > 0) "Menu, $unread unread" else "Menu") }
    }
}

/** Your picture, which opens your account. */
@Composable
internal fun AccountButton() {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    IconButton({ navigator.open(AccountRoute) }) { Avatar(app.name, app.api.absoluteUrl(app.me?.avatarUrl), size = 32.dp) }
}
