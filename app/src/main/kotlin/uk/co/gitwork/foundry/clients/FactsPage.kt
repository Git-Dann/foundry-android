package uk.co.gitwork.foundry.clients

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientFact
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.group

private enum class FactKind(val label: String) { ALL("All"), DECISIONS("Decisions"), FACTS("Facts") }

/** Every current fact and decision, searchable, decisions or facts on their own. */
@Composable
internal fun FactsPage(route: ClientFactsRoute, onBack: () -> Unit) {
    val app = LocalApp.current
    val model = viewModel(key = route.slug) { ClientModel(app, ClientRoute(route.slug, route.name)) }
    val client = model.summary
    val snackbar = LocalSnackbar.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var words by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(FactKind.ALL) }

    ClientTheme(client.name, app.api.absoluteUrl(client.logoUrl), client.brandColour) {
        DetailPage("Facts and decisions", onBack, subtitle = client.name) { padding ->
            val facts = model.facts?.current
            if (facts == null) {
                if (model.hasLoaded) EmptyState("Couldn\u2019t load this", modifier = Modifier.padding(padding), action = "Try again") { scope.launch { model.refresh() } }
                else LoadingState(Modifier.padding(padding))
                return@DetailPage
            }
            val shown = facts.filter { (kind == FactKind.ALL || it.isDecision == (kind == FactKind.DECISIONS)) && matches(words, it.text, it.sourceTitle) }
            Refreshable(model::refresh, Modifier.padding(top = padding.calculateTopPadding())) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 32.dp)) {
                    item("search") { FilterField(words, { words = it }, "Search facts and decisions") }
                    item("kinds") {
                        LazyRow(Modifier.padding(bottom = 8.dp), contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(FactKind.entries) { FilterChip(it == kind, { kind = it }, { Text(it.label) }) }
                        }
                    }
                    if (shown.isEmpty()) item("none") { EmptyState("Nothing found", if (words.isBlank()) null else "Try a different word, or fewer of them.", Modifier.fillParentMaxHeight(0.5f)) }
                    group(shown, { it.id }) { fact, position ->
                        val state = rememberSwipeToDismissBoxState()
                        val wrong: (ClientFact) -> Unit = { scope.launch { model.markWrong(it, snackbar) } }
                        SwipeToDismissBox(
                            state, enableDismissFromStartToEnd = false, modifier = Modifier.animateItem(),
                            // Back in its place first: the list remembers a row's swipe, so one that Undo or a refusal
                            // puts back would otherwise go straight off again.
                            onDismiss = { scope.launch { state.snapTo(SwipeToDismissBoxValue.Settled); model.markWrong(fact, snackbar) } },
                            backgroundContent = {
                                if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart) Box(
                                    Modifier.fillMaxSize().padding(horizontal = PageMargin).background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.large).padding(horizontal = 24.dp),
                                    Alignment.CenterEnd,
                                ) { Icon(Icons.Rounded.Close, "Mark as wrong", tint = MaterialTheme.colorScheme.onErrorContainer) }
                            },
                        ) {
                            FactRow(fact, position, { text -> scope.launch { clipboard.setClipEntry(ClipData.newPlainText(client.name, text).toClipEntry()) } }, wrong)
                        }
                    }
                }
            }
        }
    }
}

/** It goes at once; Undo puts it back, and so does a refusal. */
internal suspend fun ClientModel.markWrong(fact: ClientFact, snackbar: SnackbarHostState) {
    val failure = markWrong(fact)
    if (failure != null) { snackbar.showSnackbar(failure); return }
    val answer = snackbar.showSnackbar("Marked as wrong for everyone", actionLabel = "Undo", duration = SnackbarDuration.Long)
    if (answer == SnackbarResult.ActionPerformed) putBack(fact)?.let { snackbar.showSnackbar(it) }
}
