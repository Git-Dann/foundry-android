package uk.co.gitwork.foundry.clients

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.shell.ClientsRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.ui.EmptyState

/** Every fact and decision about a client, from their page. */
@Serializable internal data class ClientFactsRoute(val slug: String, val name: String) : Route

private const val PANES = "clients"

/** The client's card grows into the page, so what's around it only fades. */
private fun fade(): ContentTransform = MotionScheme.expressive().defaultEffectsSpec<Float>().let { fadeIn(it) togetherWith fadeOut(it) }
private val grows = NavDisplay.transitionSpec { fade() } + NavDisplay.popTransitionSpec { fade() } + NavDisplay.predictivePopTransitionSpec { fade() }

/** The pages this area draws. */
fun EntryProviderScope<NavKey>.clientEntries() {
    entry<ClientsRoute>(metadata = ListDetailSceneStrategy.listPane(PANES) { EmptyState("Choose a client") }) { ClientsScreen() }
    entry<ClientRoute>(metadata = ListDetailSceneStrategy.detailPane(PANES) + grows) { route ->
        val app = LocalApp.current
        ClientPage(viewModel(key = route.slug) { ClientModel(app, route) }, LocalNavigator.current::back)
    }
    entry<ClientFactsRoute> { route -> FactsPage(route, LocalNavigator.current::back) }
}
