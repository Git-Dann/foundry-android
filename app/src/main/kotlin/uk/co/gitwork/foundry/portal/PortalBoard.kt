package uk.co.gitwork.foundry.portal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.WikiPlan
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.PortalCardRoute
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.pageBarColours
import uk.co.gitwork.foundry.wiki.CardForm
import uk.co.gitwork.foundry.wiki.MadeRequest
import uk.co.gitwork.foundry.wiki.WikiModel
import uk.co.gitwork.foundry.work.tasks.CardColumn
import uk.co.gitwork.foundry.work.tasks.CardColumns
import java.time.LocalDate

/** The first column with cards that isn't the backlog, else the first with any. */
internal fun WikiPlan.openingLane(): Int? =
    lanes.indexOfFirst { it.stage != TaskStatus.BACKLOG && it.cards.isNotEmpty() }.takeIf { it >= 0 } ?: lanes.indexOfFirst { it.cards.isNotEmpty() }.takeIf { it >= 0 }

/** The client's own board, on the team's: a column at a time, and only their cards can be carried. */
@Composable
fun PortalBoard(model: WikiModel) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var addingTo by rememberSaveable { mutableStateOf<String?>(null) }
    var opened by rememberSaveable { mutableStateOf(false) }
    val plan = model.plan.valueOrNull
    val pager = rememberPagerState { plan?.lanes?.size ?: 0 }
    val opening = plan?.openingLane()
    LifecycleResumeEffect(model) {
        val reading = scope.launch { model.loadPlan() }
        onPauseOrDispose { reading.cancel() }
    }
    LaunchedEffect(opening) { if (!opened && opening != null) { opened = true; pager.scrollToPage(opening) } }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Board") }, navigationIcon = { BackButton(navigator::back) }, colors = pageBarColours()) },
        floatingActionButton = {
            val lanes = plan?.lanes.orEmpty()
            val lane = lanes.getOrNull(pager.currentPage)?.takeIf { it.canAdd } ?: lanes.firstOrNull { it.canAdd && it.stage == TaskStatus.TODO } ?: lanes.firstOrNull { it.canAdd }
            if (lane != null) AddButton("New card") { addingTo = lane.key }
        },
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        containerColor = FoundryTheme.page,
    ) { padding ->
        val sides = LocalLayoutDirection.current
        LoadableContent(model.plan, { scope.launch { model.loadPlan() } }, Modifier.padding(padding)) { plan ->
            Column(Modifier.fillMaxSize().padding(padding.calculateStartPadding(sides), padding.calculateTopPadding(), padding.calculateEndPadding(sides))) {
                if (plan.lanes.isEmpty()) EmptyState("Nothing on the board yet", "Cards appear here as the work is planned.")
                else CardColumns(
                    plan.lanes.map { lane -> CardColumn(lane.key, lane.label, lane.cards) }, { it.id }, pager, padding.calculateBottomPadding(),
                    onMove = { card, lane, before -> model.now { moveCard(card.id, lane, before) } }, onRefresh = { model.loadPlan() },
                    canCarry = { it.isClients }, face = { card, modifier -> CardFace(card, modifier, lifted = true) },
                ) { card, menuOpen, onMenu, modifier -> PlanCard(model, plan, card, menuOpen, onMenu, modifier) { navigator.open(PortalCardRoute(card.id)) } }
            }
        }
    }
    addingTo?.let { lane -> if (plan != null) CardForm(model, plan, lane) { addingTo = null } }
    MadeRequest(model)
}

@Composable
private fun PlanCard(model: WikiModel, plan: WikiPlan, card: WikiPlan.Card, menuOpen: Boolean, onMenu: (Boolean) -> Unit, modifier: Modifier, onOpen: () -> Unit) {
    var moving by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        // One of the team's own tasks is only a title here: there's nothing behind it for the client.
        val mine = card.isClients
        CardFace(card, Modifier.fillMaxWidth().then(if (mine) Modifier.semantics { onLongClick("More options") { onMenu(true); true } } else Modifier), onClick = onOpen.takeIf { mine })
        if (!mine) return@Box
        ActionMenu(menuOpen, { onMenu(false) }, listOf(MenuAction("Open", run = onOpen), MenuAction("Move to\u2026") { moving = true }))
        val now = plan.laneOf(card.id)
        ChoiceMenu(moving, { moving = false }, now, plan.lanes, { it.label }) { if (it.key != now?.key) model.now { moveCard(card.id, it.key) } }
    }
}

/** What it is, whether it's theirs to check, and how it stands. */
@Composable
internal fun CardFace(card: WikiPlan.Card, modifier: Modifier = Modifier, lifted: Boolean = false, onClick: (() -> Unit)? = null) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val colours = CardDefaults.cardColors(containerColor = FoundryTheme.card, contentColor = MaterialTheme.colorScheme.onSurface)
    val raised = CardDefaults.cardElevation(if (lifted) 8.dp else 0.dp)
    val words: @Composable () -> Unit = {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            if (card.waitsOnClient) Text("Ready to check", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            else if (card.itemType == "bug") Text("Bug", color = FoundryTheme.severity.danger, style = MaterialTheme.typography.labelLarge)
            Text(card.title, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
            val due = card.dueDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val said = card.feedbackCount ?: 0
            val work = card.progress?.takeIf { it.linked > 0 }
            if (card.release?.label != null || due != null || said > 0 || work != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val style = MaterialTheme.typography.bodyMedium
                card.release?.label?.let { Text(it, style = style, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (due != null) Text(Dates.day(due), Modifier.semantics { contentDescription = "Due ${Dates.day(due)}" }, style = style, color = if (due < LocalDate.now() && card.status != TaskStatus.DONE) FoundryTheme.severity.danger else quiet)
                if (work != null) Text("${work.done}/${work.linked} done", style = style, color = quiet)
                if (said > 0) Text(if (said == 1) "1 comment" else "$said comments", style = style, color = quiet)
            }
        }
    }
    if (onClick == null) Card(modifier, MaterialTheme.shapes.large, colours, raised) { words() }
    else Card(onClick, modifier, shape = MaterialTheme.shapes.large, colors = colours, elevation = raised) { words() }
}
