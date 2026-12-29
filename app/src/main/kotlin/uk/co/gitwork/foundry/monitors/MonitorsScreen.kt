package uk.co.gitwork.foundry.monitors

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.MonitorBoard
import uk.co.gitwork.foundry.core.model.MonitorBoard.State
import uk.co.gitwork.foundry.core.model.MonitorsApi
import uk.co.gitwork.foundry.core.model.TextRules
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiRoute
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.FilterField
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header

class MonitorsModel(private val api: ApiClient) : ViewModel() {
    var state by mutableStateOf<Loadable<MonitorBoard>>(Loadable.Loading)
        private set
    var error by mutableStateOf<ApiError?>(null)

    suspend fun refresh() {
        val request = MonitorsApi.board()
        if (state.valueOrNull == null) api.cached(request)?.let { state = Loadable.Ready(it) }
        try {
            state = Loadable.Ready(api.send(request))
        } catch (failure: ApiError) {
            if (state.valueOrNull == null) state = Loadable.Failed(failure) else error = failure
        }
    }

    /** Pulling down runs the checks that are due, then reads the board again as they land. */
    suspend fun checkNow() {
        try { api.send(MonitorsApi.refresh()) } catch (failure: ApiError) { error = failure; return }
        delay(3_000)
        refresh()
    }
}

/** Every client's monitors: what's wrong first, then each client, worst first. */
@Composable
fun MonitorsScreen() {
    val model = sessionModel { MonitorsModel(it.api) }
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var environment by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }

    LifecycleResumeEffect(model) {
        val reading = scope.launch { model.refresh() }
        onPauseOrDispose { reading.cancel() }
    }
    ErrorSnackbar(model.error) { model.error = null }
    DetailPage(
        "Monitors", navigator::back, subtitle = environment?.let(::environmentLabel),
        actions = {
            val environments = model.state.valueOrNull?.environments.orEmpty()
            if (environments.size > 1) Box {
                IconButton({ choosing = true }) { Icon(Icons.Rounded.FilterList, "Filter by environment") }
                ChoiceMenu(choosing, { choosing = false }, environment.orEmpty(), listOf("") + environments, { if (it.isEmpty()) "All environments" else environmentLabel(it) }) {
                    environment = it.ifEmpty { null }
                }
            }
        },
    ) { padding ->
        LoadableContent(model.state, { scope.launch { model.refresh() } }, Modifier.padding(padding)) { all ->
            val board = all.filtered(environment)
            val clients = board.monitored.filter { it.matches(search.trim()) }
            // The client's own Monitors is where they're managed. Someone who can't open the client sees the state and no way in.
            fun open(slug: String): (() -> Unit)? = if (all.canOpen(slug)) ({ navigator.open(WikiRoute(slug, "monitors")) }) else null
            Refreshable({ model.checkNow() }) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                    item("search") { FilterField(search, { search = it }, "Search monitors") }
                    if (search.isBlank()) {
                        item("headline") { Headline(board, Modifier.animateItem()) }
                        if (all.incidents.isNotEmpty()) header("Open incidents")
                        group(all.incidents, { "incident:${it.id}" }) { incident, position -> IncidentRow(incident, position, Modifier.animateItem(), open(incident.clientSlug)) }
                    } else if (clients.isEmpty()) item("none") { EmptyState("Nothing found", "No monitor matches \u201C$search\u201D.", Modifier.fillParentMaxHeight(0.6f)) }
                    clients.forEach { client ->
                        header(client.name, key = "client:${client.clientId}")
                        group(client.monitors.sortedByDescending { it.state }, { it.id }) { monitor, position -> MonitorRow(monitor, position, Modifier.animateItem(), open(client.slug)) }
                    }
                    if (search.isBlank() && environment == null && board.unmonitored.isNotEmpty()) {
                        header("Not monitored")
                        item("unmonitored") { GroupRow(board.unmonitored.joinToString(", ") { it.name }, titleLines = 12) }
                    }
                }
            }
        }
    }
}

private fun environmentLabel(value: String) = MonitorBoard.Monitor("", "", "", value, "UP", stale = false).environmentLabel

private fun MonitorBoard.Client.matches(search: String) =
    search.isEmpty() || TextRules.contains(name, search) || monitors.any { TextRules.contains(it.name, search) || TextRules.contains(it.target, search) }

@Composable
private fun Headline(board: MonitorBoard, modifier: Modifier) {
    val headline = board.headline
    GroupRow(
        modifier, RowPosition.Only, supporting = { Text("${board.upCount} of ${board.total} up") },
        leading = { Icon(headline.state?.icon ?: Icons.Rounded.MonitorHeart, null, Modifier.size(40.dp), headline.state?.colour ?: MaterialTheme.colorScheme.onSurfaceVariant) },
    ) { Text(headline.text, style = MaterialTheme.typography.titleLargeEmphasized) }
}

@Composable
private fun IncidentRow(incident: MonitorBoard.Incident, position: RowPosition, modifier: Modifier, onOpen: (() -> Unit)?) {
    val severity = FoundryTheme.severity
    val since = "${incident.clientName} \u00B7 ${Dates.ago(incident.startedAt)}"
    val owned = incident.acknowledgedAt?.let { incident.acknowledgedByName?.let { name -> "$name is on it" } ?: "Acknowledged" }
    GroupRow(
        incident.title, modifier, position, supporting = listOfNotNull(since, owned).joinToString(" \u00B7 "),
        leading = { Icon(Icons.Rounded.Warning, null, tint = if (incident.kind == "flaky") severity.warning else severity.danger) },
        onClick = onOpen,
    )
}

@Composable
private fun MonitorRow(monitor: MonitorBoard.Monitor, position: RowPosition, modifier: Modifier, onOpen: (() -> Unit)?) = GroupRow(
    monitor.name, modifier, position, supporting = monitor.detail,
    leading = { Icon(monitor.state.icon, null, tint = monitor.state.colour) },
    trailing = monitor.uptime24h?.takeIf { !monitor.stale }?.let { up -> { Text((if (up % 1 == 0.0) "${up.toInt()}" else "%.1f".format(up)) + "%") } },
    onClick = onOpen,
)

/** With the day: a time alone reads as today. */
private fun since(at: Instant) = Dates.dayAndTime(at).replaceFirstChar(Char::lowercase)

private val MonitorBoard.Monitor.detail: String get() = buildList {
    when {
        state == State.STALE && checkedAt != null -> add("Not checked since ${since(checkedAt!!)}")
        state == State.DOWN && downSince != null -> add("Down since ${since(downSince!!)}")
        else -> add(state.title)
    }
    if (!isProduction) add(environmentLabel)
    if (state == State.UP || state == State.SLOW) latencyMs?.let { add("%,d ms".format(it)) }
    if (state == State.DOWN) error?.takeIf { it.isNotBlank() }?.let(::add)
}.joinToString(" \u00B7 ")

internal val State.title: String get() = when (this) {
    State.UP -> "Up"
    State.PENDING -> "Waiting for a check"
    State.SLOW -> "Slow"
    State.STALE -> "Not checked lately"
    State.FLAKY -> "Unstable"
    State.DOWN -> "Down"
}

/** A shape as well as a colour, so the state reads without colour. */
internal val State.icon: ImageVector get() = when (this) {
    State.UP -> Icons.Rounded.CheckCircle
    State.PENDING, State.STALE -> Icons.AutoMirrored.Rounded.Help
    State.SLOW, State.FLAKY -> Icons.Rounded.Error
    State.DOWN -> Icons.Rounded.Cancel
}

internal val State.colour: Color @Composable get() = when (this) {
    State.UP -> FoundryTheme.severity.success
    State.PENDING, State.STALE -> MaterialTheme.colorScheme.onSurfaceVariant
    State.SLOW, State.FLAKY -> FoundryTheme.severity.warning
    State.DOWN -> FoundryTheme.severity.danger
}
