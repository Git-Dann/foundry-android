package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.MonitorBoard.State
import uk.co.gitwork.foundry.core.model.WikiIncidentStatus
import uk.co.gitwork.foundry.core.model.WikiMonitorDraft
import uk.co.gitwork.foundry.core.model.WikiMonitorDraft.Kind
import uk.co.gitwork.foundry.core.model.WikiMonitorEnvironment
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.monitors.colour
import uk.co.gitwork.foundry.monitors.icon
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.Fact
import uk.co.gitwork.foundry.ui.Facts
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header

/** Any open incident first, then each monitor with how it's doing. */
@Composable
fun MonitorsPage(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    var adding by rememberSaveable { mutableStateOf(false) }
    var showsResolved by rememberSaveable { mutableStateOf(false) }
    val monitors = wiki.monitors.monitors
    val (open, resolved) = wiki.monitors.incidents.partition { it.isOpen }
    fun open(id: String) = navigator.open(WikiPageRoute(model.slug, WikiSectionId.MONITORS, id))
    DetailPage("Monitors", navigator::back, floatingActionButton = { if (model.rights.monitors) AddButton("New monitor") { adding = true } }) { padding ->
        WikiList(
            padding, { model.load() }, model.rights.monitors,
            empty = if (monitors.isEmpty() && open.isEmpty() && resolved.isEmpty()) "No monitors" to "A monitor checks a site, an API or a port, and says when it goes down." else null,
        ) {
            if (monitors.any { !it.isPaused }) item("health") { TextCard(Modifier.semantics(mergeDescendants = true) {}) { MonitorHealth(monitors) } }
            if (open.isNotEmpty()) header("Open incidents")
            group(open, { "incident:${it.id}" }) { incident, position -> IncidentRow(incident, position, Modifier.animateItem()) { open(incident.id) } }
            if (monitors.isNotEmpty()) header("Monitors")
            cards(monitors, "monitors") { monitor, cell -> MonitorCard(monitor, cell) { open(monitor.id) } }
            if (resolved.isNotEmpty()) {
                header("Resolved")
                item("fold") { FoldRow("${resolved.size} in the last 30 days", showsResolved, RowPosition(0, if (showsResolved) resolved.size + 1 else 1)) { showsResolved = !showsResolved } }
                if (showsResolved) group(resolved, { "incident:${it.id}" }) { incident, position ->
                    IncidentRow(incident, RowPosition(position.index + 1, resolved.size + 1), Modifier.animateItem()) { open(incident.id) }
                }
            }
        }
    }
    if (adding) MonitorForm(model, null) { adding = false }
}

/** What it watches, how often it was up, its latest checks, and how it is now. */
@Composable
private fun MonitorCard(monitor: ClientWiki.Monitor, modifier: Modifier, onClick: () -> Unit) = WikiCard(modifier, onClick) {
    val up = monitor.uptime?.d30?.takeIf { !monitor.isStale }?.let(::percent)
    CardWords(monitor.name, if (monitor.isHeartbeat) "Heartbeat" else monitor.target?.ifBlank { null }?.let(::hostOf), lines = 1)
    Spacer(Modifier.weight(1f))
    if (up != null) Text(
        up, Modifier.padding(top = 12.dp).semantics { contentDescription = "$up uptime over 30 days" },
        style = MaterialTheme.typography.titleLargeEmphasized.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
    )
    if (!monitor.history.isNullOrEmpty()) Checks(monitor.history.orEmpty(), Modifier.padding(top = 8.dp).height(20.dp), latest = 20)
    val day = monitor.checkedAt?.takeIf { monitor.isStale && !monitor.isPaused }
    Status(if (day != null) "Not checked since ${day(day)}" else monitor.statusTitle, monitor.colour, Modifier.padding(top = 12.dp))
}

private val ClientWiki.Monitor.colour: Color @Composable get() = when {
    isPaused || maintenance != null && !isStale -> MaterialTheme.colorScheme.onSurfaceVariant
    else -> state.colour
}

/** How the client's monitors are doing: the words first, then how they divide, worst first. */
@Composable
internal fun MonitorHealth(monitors: List<ClientWiki.Monitor>) {
    val watched = monitors.filter { !it.isPaused }
    val down = watched.count { it.statusTitle == "Down" }
    val words = when {
        down > 0 -> if (down == 1) "1 is down" else "$down are down"
        watched.all { it.statusTitle == "Up" } -> if (watched.size == 1) "It\u2019s up" else "All ${watched.size} are up"
        else -> "Nothing\u2019s down"
    }
    val state = if (down > 0) State.DOWN else State.UP
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(state.icon, null, tint = state.colour)
        Text(words, style = MaterialTheme.typography.titleLargeEmphasized)
    }
    val order = listOf("Down", "Slow", "Maintenance", "Not checked lately", "Waiting for a check", "Paused", "Up")
    val shares = monitors.groupBy { it.statusTitle }.entries.sortedBy { order.indexOf(it.key) }.map { (title, like) -> Share(title.lowercase(), like.size, like.first().colour) }
    if (shares.size > 1) Shares(shares, Modifier.padding(top = 16.dp))
}

/** One of the page's rows: an incident when that's what the id names. */
@Composable
fun MonitorOrIncidentPage(model: WikiModel, wiki: ClientWiki, id: String) {
    val incident = wiki.monitors.incidents.firstOrNull { it.id == id }
    val monitor = wiki.monitors.monitors.firstOrNull { it.id == id }
    if (incident != null) IncidentPage(model, incident) else if (monitor != null) MonitorPage(model, monitor) else GonePage("Monitor")
}

private val ClientWiki.Monitor.isHeartbeat get() = type?.uppercase() == "HEARTBEAT"

internal val ClientWiki.Monitor.statusTitle: String get() = when {
    isPaused -> "Paused"
    isStale -> "Not checked lately"
    maintenance != null -> "Maintenance"
    else -> when (state) {
        State.UP -> "Up"
        State.SLOW -> "Slow"
        State.DOWN -> "Down"
        else -> "Waiting for a check"
    }
}

private val ClientWiki.Monitor.state: State get() = when {
    isStale -> State.STALE
    else -> checkState(status)
}

private fun checkState(status: String?) = when (status?.uppercase()) {
    "UP" -> State.UP
    "DEGRADED" -> State.SLOW
    "DOWN" -> State.DOWN
    else -> State.PENDING
}

@Composable
private fun MonitorIcon(monitor: ClientWiki.Monitor, modifier: Modifier = Modifier) =
    if (monitor.isPaused || monitor.maintenance != null && !monitor.isStale) Icon(Icons.Rounded.PauseCircle, null, modifier, MaterialTheme.colorScheme.onSurfaceVariant)
    else Icon(monitor.state.icon, null, modifier, monitor.state.colour)

private fun percent(value: Double): String = "%.2f".format(value).trimEnd('0').trimEnd('.') + "%"

@Composable
private fun IncidentRow(incident: ClientWiki.Incident, position: RowPosition, modifier: Modifier, onClick: () -> Unit) {
    val severity = FoundryTheme.severity
    GroupRow(
        incident.title ?: incident.monitorName ?: "Incident", modifier, position,
        supporting = listOfNotNull(incident.statusTitle, incident.startedAt?.let(Dates::dayAndTime)).joinToString(" \u00B7 "),
        leading = {
            if (incident.isOpen) Icon(Icons.Rounded.Warning, null, tint = if (incident.kind == "flaky") severity.warning else severity.danger)
            else Icon(Icons.Rounded.CheckCircle, null, tint = severity.success)
        },
        onClick = onClick,
    )
}

private fun incidentStatus(value: String?) = WikiIncidentStatus.entries.firstOrNull { it.wire == value?.lowercase() }
private val ClientWiki.Incident.statusTitle: String? get() = incidentStatus(status)?.title ?: status?.replaceFirstChar(Char::uppercase)

private val pauses = listOf(1L to "For 1 hour", 4L to "For 4 hours", 24L to "For 1 day")

/** How a monitor is doing, what can be done about it, then what it watches. */
@Composable
private fun MonitorPage(model: WikiModel, monitor: ClientWiki.Monitor) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var pausing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val manages = model.rights.monitors
    DetailPage(monitor.name, navigator::back, actions = {
        if (manages) OverflowMenu(listOf(
            MenuAction("Edit", Icons.Rounded.Edit) { editing = true },
            MenuAction("Delete monitor", Icons.Rounded.Delete, destructive = true) { deleting = true },
        ))
    }) { padding ->
        WikiList(padding, { model.load() }) {
            item("state") {
                TextCard {
                    Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        MonitorIcon(monitor, Modifier.size(40.dp))
                        Column {
                            Text(monitor.statusTitle, style = MaterialTheme.typography.titleLargeEmphasized)
                            monitor.checkedAt?.let { Text("Checked ${ago(it)}", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    if (!monitor.history.isNullOrEmpty()) Checks(monitor.history.orEmpty(), Modifier.padding(top = 16.dp).height(32.dp))
                    listOfNotNull(monitor.error.takeIf { monitor.status?.uppercase() != "UP" }, monitor.remoteNote).filter { it.isNotBlank() }
                        .forEach { Text(it, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            if (manages) {
                item("actions-gap") { Spacer(Modifier.height(16.dp)) }
                item("actions") {
                    val canCheck = !monitor.isHeartbeat
                    val canPause = monitor.maintenance != null || !monitor.isPaused
                    val rows = 1 + listOf(canCheck, canPause).count { it }
                    Column {
                        if (canCheck) GroupRow(
                            "Check now", position = RowPosition(0, rows), enabled = !checking,
                            trailing = if (checking) { { LoadingIndicator(Modifier.size(24.dp)) } } else null,
                        ) {
                            checking = true
                            scope.launch {
                                failure = model.check(monitor.id)
                                checking = false
                                if (failure == null) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            }
                        }
                        val second = RowPosition(if (canCheck) 1 else 0, rows)
                        if (monitor.maintenance != null) GroupRow("End maintenance", position = second) { model.now { setMaintenance(monitor.id, null) } }
                        else if (canPause) Box {
                            GroupRow("Pause alerts for maintenance", position = second) { pausing = true }
                            ChoiceMenu(pausing, { pausing = false }, null, pauses, { it.second }) { (hours, _) ->
                                model.now { setMaintenance(monitor.id, Instant.now() + Duration.ofHours(hours)) }
                            }
                        }
                        SwitchRow("Monitoring", !monitor.isPaused, RowPosition(rows - 1, rows)) { on -> model.now { setMonitoring(monitor.id, on) } }
                        if (monitor.isPaused) GroupNote("Nothing is checked, and nobody is told if it goes down.")
                    }
                }
            }
            monitor.maintenance?.let { work ->
                header("Maintenance")
                item("maintenance") { Column { Facts("Alerts paused until" to Dates.dayAndTime(work.until), "Note" to work.note) } }
            }
            header("Uptime")
            item("uptime") {
                val up = monitor.uptime
                val spans = listOf("24 hours" to up?.d1, "7 days" to up?.d7, "30 days" to up?.d30)
                TextCard { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    spans.forEach { (span, value) ->
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                            Text(value?.let(::percent) ?: "\u2013", style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"), maxLines = 1, autoSize = TextAutoSize.StepBased(12.sp, MaterialTheme.typography.titleLargeEmphasized.fontSize))
                            Text(span, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } }
            }
            header("Details")
            item("details") {
                val address = monitor.target?.takeIf { "://" in it }?.let(::webAddress)
                Column {
                    Facts(
                        if (monitor.isHeartbeat) listOf(
                            Fact("Type", "Heartbeat"), Fact("Last ping", monitor.heartbeat?.lastPingAt?.let(Dates::ago)), Fact("Grace", monitor.heartbeat?.graceMinutes?.let { "$it min" }),
                        ) else listOf(
                            if (address != null) Fact("Watches", hostOf(address)) { openWeb(context, address) } else Fact("Watches", monitor.target),
                        ) + listOf(
                            Fact("Environment", monitor.environment?.lowercase()?.replaceFirstChar(Char::uppercase)),
                            Fact("Response time", monitor.latencyMs?.let { "%,d ms".format(it) }),
                            Fact("Average (24 h)", monitor.avgLatencyMs?.let { "%,.0f ms".format(it) }),
                            Fact("Status code", monitor.statusCode?.toString()),
                            Fact("Checked every", monitor.intervalMinutes?.let { "$it min" }),
                        ),
                    )
                }
            }
            val renewals = listOf(
                "Certificate expires" to monitor.ssl?.expiresAt?.let(::utcDay), "Certificate" to monitor.ssl?.error?.takeIf { monitor.ssl?.expiresAt == null },
                "Domain renews" to monitor.domain?.expiresAt?.let(::utcDay), "Domain" to monitor.domain?.error?.takeIf { monitor.domain?.expiresAt == null },
            )
            if (renewals.any { !it.second.isNullOrBlank() }) {
                header("Renewals")
                item("renewals") { Column { Facts(*renewals.toTypedArray()) } }
            }
        }
    }
    if (editing) MonitorForm(model, monitor) { editing = false }
    if (deleting) ConfirmDialog("Delete \u201C${monitor.name}\u201D?", "Its history goes too. This can\u2019t be undone.", "Delete", onDismiss = { deleting = false }) {
        deleting = false
        // Not this page's to wait for: leaving would stop it. If it's refused, the list puts it back and says why.
        model.now { deleteMonitor(monitor.id) }
        navigator.back()
    }
    failure?.let { MessageDialog("That didn\u2019t work", it) { failure = null } }
}

/** The latest checks, oldest first, each in the colour of what it found. Material has no strip like it. */
@Composable
private fun Checks(history: List<ClientWiki.Monitor.Check>, modifier: Modifier, latest: Int = 40) {
    val shown = history.takeLast(latest)
    val down = shown.count { checkState(it.status) == State.DOWN }
    val slow = shown.count { checkState(it.status) == State.SLOW }
    Row(
        modifier.fillMaxWidth().semantics { contentDescription = "Recent checks: ${shown.size} checks, $down down, $slow slow" },
        Arrangement.spacedBy(2.dp),
    ) {
        shown.forEach { Box(Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.extraSmall).background(checkState(it.status).colour)) }
    }
}

/** What happened, who's on it, and what's been said about it. */
@Composable
private fun IncidentPage(model: WikiModel, incident: ClientWiki.Incident) {
    var updating by rememberSaveable { mutableStateOf(false) }
    val manages = model.rights.monitors
    DetailPage(
        incident.title ?: "Incident", LocalNavigator.current::back,
        floatingActionButton = { if (manages) AddButton("Post update", Icons.Rounded.Edit) { updating = true } },
    ) { padding ->
        WikiList(padding, { model.load() }, manages) {
            if (manages && incident.isOpen && incident.acknowledgedAt == null) item("mine") {
                GroupRow("I\u2019m on it", Modifier.padding(bottom = 16.dp), supporting = "Tells the team you\u2019ve picked it up.") { model.now { acknowledge(incident.id) } }
            }
            item("facts") {
                Column {
                    Facts(
                        "Monitor" to incident.monitorName, "Status" to incident.statusTitle, "Started" to incident.startedAt?.let(Dates::dayAndTime),
                        "Resolved" to incident.resolvedAt?.let(Dates::dayAndTime), "Picked up by" to incident.acknowledgedByName.takeIf { incident.acknowledgedAt != null },
                    )
                }
            }
            val updates = incident.updates.orEmpty()
            if (updates.isNotEmpty()) header("Updates")
            group(updates, { it.id }) { update, position ->
                GroupRow(
                    Modifier.animateItem(), position,
                    overline = { Text(listOfNotNull(incidentStatus(update.status)?.title ?: "Update", update.createdAt?.let(Dates::dayAndTime)).joinToString(" \u00B7 ")) },
                    supporting = listOfNotNull(update.authorName, "Team only".takeIf { update.isPublic == false }).joinToString(" \u00B7 ").ifEmpty { null }?.let { { Text(it) } },
                ) { Text(update.message.orEmpty()) }
            }
        }
    }
    if (updating) IncidentForm(model, incident) { updating = false }
}

/** Where an incident stands, and what to say about it. */
@Composable
private fun IncidentForm(model: WikiModel, incident: ClientWiki.Incident, onDismiss: () -> Unit) {
    var status by rememberSaveable { mutableStateOf(incidentStatus(incident.status) ?: WikiIncidentStatus.INVESTIGATING) }
    var message by rememberSaveable { mutableStateOf("") }
    var isPublic by rememberSaveable { mutableStateOf(true) }
    FormScreen(
        "Post update", "Post", onDismiss, edited = message.isNotBlank(), canSave = message.isNotBlank() && message.length <= 2000,
        onSave = { model.updateIncident(incident.id, status, message.trim(), isPublic) },
    ) {
        TextFieldRow("What\u2019s happening", message, { message = it }, singleLine = false, minLines = 4, isError = message.length > 2000, supporting = if (message.length > 2000) "Keep it under 2,000 characters." else null)
        ChoiceRow("Status", status, WikiIncidentStatus.entries, { it.title }, RowPosition(0, 2)) { status = it }
        SwitchRow("Show to client", isPublic, RowPosition(1, 2)) { isPublic = it }
        if (incident.isOpen && status == WikiIncidentStatus.RESOLVED) GroupNote("This closes the incident.")
        if (!incident.isOpen && status != WikiIncidentStatus.RESOLVED) GroupNote("This opens the incident again.")
        GroupNote(if (isPublic) "${model.name} reads this in their wiki." else "Only the team sees this.")
    }
}

/** A new monitor, or changes to one. What else the web can set is left as it is. */
@Composable
private fun MonitorForm(model: WikiModel, editing: ClientWiki.Monitor?, onDismiss: () -> Unit) {
    val before = rememberSaveable(saver = savedForm()) { editing?.let(WikiMonitorDraft::of) ?: WikiMonitorDraft() }
    var draft by rememberSaveable(stateSaver = savedForm()) { mutableStateOf(before) }
    val type = draft.type
    val every = (listOf(1, 5, 10, 15, 30, 60) + draft.intervalMinutes).distinct().sorted()
    val ready = draft.ready
    FormScreen(
        if (editing == null) "New monitor" else "Edit monitor", if (editing == null) "Add" else "Save", onDismiss, edited = draft != before, canSave = ready != null,
        onSave = { if (ready == null) null else if (editing == null) model.addMonitor(ready) else model.editMonitor(editing.id, ready) },
    ) {
        TextFieldRow("Name", draft.name, { draft = draft.copy(name = it) })
        if (type != null) TextFieldRow(
            if (type == Kind.HTTP) "Address" else "Host and port", draft.target.orEmpty(), { draft = draft.copy(target = it) },
            supporting = if (type == Kind.TCP) "For example db.example.com:5432." else null, keyboard = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        )
        val rows = if (type == null) 2 else 3
        if (type != null) ChoiceRow("Watch", type, Kind.entries, { it.title }, RowPosition(0, rows)) { draft = draft.copy(type = it) }
        ChoiceRow("Environment", draft.environment, WikiMonitorEnvironment.entries, { it.title }, RowPosition(rows - 2, rows)) { draft = draft.copy(environment = it) }
        ChoiceRow("Check every", draft.intervalMinutes, every, { if (it == 60) "Hour" else if (it == 1) "Minute" else "$it minutes" }, RowPosition(rows - 1, rows)) { draft = draft.copy(intervalMinutes = it) }
        GroupNote(if (draft.environment == WikiMonitorEnvironment.PRODUCTION) "${model.name} sees production monitors in their wiki." else "Only the team sees this one.")
    }
}
