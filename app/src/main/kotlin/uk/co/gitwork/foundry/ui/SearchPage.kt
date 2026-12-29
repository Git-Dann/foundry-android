package uk.co.gitwork.foundry.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * A long list you search as you type, with Google's search bar as its title ("Search documents"),
 * as Drive and Contacts have it. The bar slides away as you scroll down.
 */
@Composable
fun SearchPage(
    placeholder: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    navigationIcon: @Composable () -> Unit = { LocalPageMenu.current?.invoke() ?: BackButton(onBack) },
    actions: (@Composable RowScope.() -> Unit)? = null,
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scroll = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()
    val focus = LocalFocusManager.current
    val label = remember { AddLabel() }
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection).nestedScroll(label),
        topBar = {
            AppBarWithSearch(
                rememberSearchBarState(),
                inputField = {
                    // Never expanded: what's typed filters the list below, so there's no second page to open.
                    SearchBarDefaults.InputField(
                        query, onQueryChange, onSearch = { focus.clearFocus() }, expanded = false, onExpandedChange = {},
                        placeholder = { Text(placeholder, Modifier.clearAndSetSemantics {}, maxLines = 1) },
                        trailingIcon = if (query.isEmpty()) null else {
                            { IconButton({ onQueryChange("") }) { Icon(Icons.Rounded.Close, "Clear") } }
                        },
                    )
                },
                navigationIcon = navigationIcon,
                actions = actions,
                colors = SearchBarDefaults.appBarWithSearchColors(
                    searchBarColors = SearchBarDefaults.colors(containerColor = FoundryTheme.card),
                    appBarContainerColor = FoundryTheme.page, scrolledAppBarContainerColor = FoundryTheme.page,
                ),
                scrollBehavior = scroll,
            )
        },
        floatingActionButton = { CompositionLocalProvider(LocalAddLabel provides label, floatingActionButton) },
        snackbarHost = { PageSnackbar() },
        containerColor = FoundryTheme.page,
    ) { content(it) }
}

/** Says [text] at the foot of the screen once, then lets go of it. */
@Composable
fun SnackbarMessage(text: String?, onShown: () -> Unit) {
    val snackbar = LocalSnackbar.current
    LaunchedEffect(text) {
        if (text == null) return@LaunchedEffect
        // Clearing the text first would restart this and take the message away before it's read.
        snackbar.showSnackbar(text, withDismissAction = true, duration = SnackbarDuration.Long)
        onShown()
    }
}
