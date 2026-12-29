package uk.co.gitwork.foundry.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError

/** Something read from Foundry. A failure after the first load keeps showing what we had. */
@Immutable
sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Ready<T>(val value: T) : Loadable<T>
    data class Failed(val error: ApiError) : Loadable<Nothing>

    val valueOrNull: T? get() = (this as? Ready)?.value
}

/** Draws a [Loadable]: Google's loading shape, the content, or what went wrong with Try again. */
@Composable
fun <T> LoadableContent(state: Loadable<T>, onRetry: () -> Unit, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    when (state) {
        Loadable.Loading -> LoadingState(modifier)
        is Loadable.Failed -> EmptyState("Couldn\u2019t load this", state.error.message, modifier, action = "Try again", onAction = onRetry)
        is Loadable.Ready -> content(state.value)
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(64.dp)) }
}

/** Nothing here: what would be, and the way to add it when there is one. */
@Composable
fun EmptyState(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: String? = null,
    mark: (@Composable () -> Unit)? = null,
    // Last, so a lambda after the brackets is always what the button does.
    onAction: () -> Unit = {},
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        if (mark != null) Box(Modifier.padding(bottom = 8.dp)) { mark() }
        if (icon != null) Icon(icon, null, Modifier.padding(bottom = 8.dp).size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (detail != null) {
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (action != null) FilledTonalButton(onAction, Modifier.padding(top = 8.dp)) { Text(action) }
    }
}

/**
 * Pull down to read it again, with the Expressive indicator. [refresh] returns when it's done; an
 * [ApiError] it returns is said at the foot of the page, as what's showing is still the old answer.
 */
@Composable
fun Refreshable(refresh: suspend () -> Any?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state = rememberPullToRefreshState()
    val snackbar = LocalSnackbar.current
    PullToRefreshBox(
        refreshing,
        onRefresh = {
            refreshing = true
            scope.launch {
                val failure = try { refresh() as? ApiError } finally { refreshing = false }
                if (failure != null) snackbar.showSnackbar(failure.message)
            }
        },
        modifier = modifier,
        state = state,
        indicator = { PullToRefreshDefaults.LoadingIndicator(state, refreshing, Modifier.align(Alignment.TopCenter)) },
    ) { content() }
}
