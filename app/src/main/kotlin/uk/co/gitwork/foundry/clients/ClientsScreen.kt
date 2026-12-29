package uk.co.gitwork.foundry.clients

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.DeletedClient
import uk.co.gitwork.foundry.core.model.canManageClients
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.dispatch.askDispatch
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.BoardRoute
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.TabPage
import uk.co.gitwork.foundry.shell.WikiRoute
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.AvatarStack
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.Face
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition

/** The Clients tab: a card for each client, active ones first. The search above it finds any of them. */
@Composable
internal fun ClientsScreen() {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val model = viewModel { ClientsModel(app) }
    val canManage = app.me?.canManageClients == true
    val active = app.clientBook.clients
    val others = app.clientBook.others
    // One that changed between two answers can be in both lists for a moment.
    val clients = remember(active, others) { active?.let { (it + others.orEmpty()).distinctBy(ClientSummary::id) } }
    var chosen by rememberSaveable { mutableStateOf(Stage.ACTIVE) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var showingDeleted by rememberSaveable { mutableStateOf(false) }
    val grid = rememberLazyStaggeredGridState()

    val stages = Stage.entries.filter { stage -> clients.orEmpty().any { it.stage == stage } }
    val stage = if (chosen in stages) chosen else stages.firstOrNull()
    val shown = remember(clients, stage) { clients.orEmpty().filter { it.stage == stage } }
    LaunchedEffect(navigator.reselected) { if (navigator.reselected > 0) grid.animateScrollToItem(0) }

    ErrorSnackbar(app.clientBook.othersFailure) { app.clientBook.othersFailure = null }
    TabPage(floatingActionButton = {
        if (canManage) AddButton("New client") { adding = true }
    }) { padding ->
        val failure = app.clientBook.failure
        when {
            clients == null && failure != null -> {
                val scope = rememberCoroutineScope()
                EmptyState("Couldn\u2019t load clients", failure.message, Modifier.padding(padding), action = "Try again") { scope.launch { model.refresh() } }
            }
            clients == null -> LoadingState(Modifier.padding(padding))
            else -> Refreshable(model::refresh, Modifier.padding(top = padding.calculateTopPadding())) {
                if (clients.isEmpty() && model.deleted.isEmpty()) {
                    EmptyState("No clients yet", "Clients you work on appear here.")
                    return@Refreshable
                }
                val direction = LocalLayoutDirection.current
                LazyVerticalStaggeredGrid(
                    StaggeredGridCells.Adaptive(320.dp),
                    state = grid,
                    contentPadding = PaddingValues(
                        start = padding.calculateStartPadding(direction) + PageMargin, end = padding.calculateEndPadding(direction) + PageMargin,
                        // Room for the last card to clear the button.
                        bottom = padding.calculateBottomPadding() + if (canManage) 96.dp else 24.dp,
                    ),
                    verticalItemSpacing = 12.dp,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Always there, if empty: leads and paused arrive after the list, and an item put in
                    // above the first card would be scrolled out of sight.
                    item("stages", span = StaggeredGridItemSpan.FullLine) {
                        if (stages.size > 1) Stages(stages, stage, count = { s -> clients.count { it.stage == s } }) { chosen = it }
                        else Spacer(Modifier.height(1.dp))
                    }
                    items(shown, key = { it.id }, contentType = { "client" }) { ClientCard(it, Modifier.animateItem()) }
                    if (model.deleted.isNotEmpty()) item("deleted", span = StaggeredGridItemSpan.FullLine) {
                        GroupRow(
                            "Recently deleted", Modifier.bleed(PageMargin).padding(top = 12.dp).animateItem(),
                            trailing = { Text("${model.deleted.size}") },
                        ) { showingDeleted = true }
                    }
                }
            }
        }
    }
    if (adding) NewClientForm({ adding = false }) { navigator.open(ClientRoute(it.slug, it.name)) }
    val scope = rememberCoroutineScope()
    if (showingDeleted) DeletedClients(model, scope) { showingDeleted = false }
}

@Composable
private fun Stages(stages: List<Stage>, chosen: Stage?, count: (Stage) -> Int, onChoose: (Stage) -> Unit) {
    // Runs to the screen's edges, past the grid's own margins.
    LazyRow(Modifier.bleed(PageMargin), contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(stages) { stage -> FilterChip(stage == chosen, { onChoose(stage) }, { Text("${stage.label}  ${count(stage)}") }) }
    }
}

/** A client: who they are, the figures that are set, who's on them, and their two main places. */
@Composable
internal fun ClientCard(client: ClientSummary, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val logo = app.api.absoluteUrl(client.logoUrl)
    val people = client.people.orEmpty()
    val showMoney = app.showMoney
    val shape = MaterialTheme.shapes.extraLarge

    ClientTheme(client.name, logo, client.brandColour) {
        Box(modifier) {
            Card(Modifier.grows("client:${client.slug}", shape).fillMaxWidth(), shape, CardDefaults.cardColors(FoundryTheme.card, MaterialTheme.colorScheme.onSurface)) {
                Column(
                    // Material's clickable card has no long press.
                    Modifier.clip(shape).combinedClickable(
                        onClickLabel = "Open ${client.name}", onLongClickLabel = "More", onLongClick = { menu = true },
                    ) { navigator.open(ClientRoute(client.slug, client.name)) }.padding(16.dp),
                    Arrangement.spacedBy(16.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        ClientMark(client.name, logo, client.brandColour, Modifier.travels("logo:${client.slug}"), size = 56.dp)
                        Column(Modifier.weight(1f)) {
                            Text(client.name, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(client.cardLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    val figures = client.figures(showMoney).take(4)
                    if (figures.isNotEmpty()) Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Figures(figures, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), MaterialTheme.colorScheme.surfaceBright)
                    }
                    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        if (people.isEmpty()) Spacer(Modifier) else AvatarStack(
                            people.map { Face(it.name, app.api.absoluteUrl(it.avatarUrl)) },
                            Modifier.semantics { contentDescription = people.joinToString { it.name } }, size = 32.dp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton({ navigator.open(WikiRoute(client.slug, name = client.name)) }) { Text("Wiki") }
                            Button({ navigator.open(BoardRoute(client.slug, client.name)) }) { Text("Board") }
                        }
                    }
                }
            }
            ActionMenu(menu, { menu = false }, buildList {
                if (app.me?.canUseDispatch == true) add(MenuAction("Ask Dispatch") { app.askDispatch(navigator, client.slug, client.name) })
                add(MenuAction("Open wiki") { navigator.open(WikiRoute(client.slug, name = client.name)) })
                add(MenuAction("Open board") { navigator.open(BoardRoute(client.slug, client.name)) })
                add(MenuAction("Share link") { app.shareClient(client, context) })
            })
        }
    }
}

@Composable
private fun DeletedClients(model: ClientsModel, scope: CoroutineScope, onDismiss: () -> Unit) = FoundrySheet(onDismiss, "Recently deleted") { close ->
    val app = LocalApp.current
    val snackbar = LocalSnackbar.current
    var restoring by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }

    fun restore(client: DeletedClient) {
        restoring = client.id
        scope.launch {
            failure = model.restore(client)
            restoring = null
            if (failure == null) {
                if (model.deleted.isEmpty()) close()
                snackbar.showSnackbar("${client.name} is back")
            }
        }
    }
    model.deleted.forEachIndexed { index, client ->
        GroupRow(
            client.name, position = RowPosition(index, model.deleted.size),
            supporting = "Deleted ${Dates.short(client.deletedAt.localDay())}",
            leading = { ClientMark(client.name, app.api.absoluteUrl(client.logoUrl), null) },
            trailing = {
                FilledTonalButton(
                    { restore(client) }, Modifier.semantics { contentDescription = "Restore ${client.name}" }, enabled = restoring == null,
                ) { Text(if (restoring == client.id) "Restoring" else "Restore") }
            },
        )
    }
    failure?.let { Text(it, Modifier.padding(horizontal = PageMargin + 4.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    GroupNote("Everything on a deleted client is kept. Restoring one doesn\u2019t put its team back. Deleting one for good is on the web, for Super Admins.")
}
