package uk.co.gitwork.foundry.pulse

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.PulseCheck
import uk.co.gitwork.foundry.core.model.PulseCheckGroup
import uk.co.gitwork.foundry.core.model.PulseScan
import uk.co.gitwork.foundry.core.model.PulseScanInput
import uk.co.gitwork.foundry.core.model.PulseScanState
import uk.co.gitwork.foundry.core.model.PulseScoreBreakdown
import uk.co.gitwork.foundry.core.model.canManagePulse
import uk.co.gitwork.foundry.core.model.canRunPulseScans
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.dispatch.put
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.PulseReportRoute
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.Fact
import uk.co.gitwork.foundry.ui.Facts
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SnackbarMessage
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.shareText
import kotlin.math.abs
import kotlin.math.roundToInt

/** How many findings a report shows before "See all". */
private const val SHOWN = 5

/** One scan's report: the score, what it means, then what needs work, worst first. */
@Composable
internal fun ReportScreen(scanId: String) {
    val app = LocalApp.current
    val desk = pulseDesk()
    val navigator = LocalNavigator.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    var isRetrying by remember { mutableStateOf(false) }
    val state = desk.report(scanId)
    val scan = state.valueOrNull
    // A running scan's stream is open only while its page is on screen and the app is in front.
    LaunchedEffect(desk, scanId, attempt, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { desk.open(scanId) } }
    SnackbarMessage(desk.message) { desk.message = null }

    DetailPage(
        scan?.projectName ?: "Report", navigator::back,
        // Until there's a report, the rows under the state say this in full.
        subtitle = scan?.takeIf { it.status == PulseScanState.COMPLETED }?.let { listOfNotNull(it.target, it.clientName).filter { text -> text != scan.projectName }.joinToString(" \u00B7 ").ifEmpty { null } },
        actions = { if (scan != null && scan.status != PulseScanState.RUNNING && app.me?.canManagePulse == true) Actions(desk, scan) },
    ) { padding ->
        LoadableContent(state, { attempt++ }, Modifier.padding(padding)) { report ->
            Refreshable({ desk.load(scanId, asked = true) }, Modifier.padding(top = padding.calculateTopPadding())) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp)) {
                    when (report.status) {
                        PulseScanState.RUNNING -> item("running") { Running(desk, report) }
                        PulseScanState.FAILED -> item("failed") {
                            Failed(report, isRetrying, app.me?.canRunPulseScans == true) {
                                isRetrying = true
                                scope.launch {
                                    if (desk.retry(scanId)) attempt++
                                    isRetrying = false
                                }
                            }
                        }
                        PulseScanState.COMPLETED -> report(desk, report, app.me?.canManagePulse == true) { navigator.open(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Actions(desk: PulseDesk, scan: PulseScan) {
    val app = LocalApp.current
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var isBusy by remember { mutableStateOf(false) }
    var isRenaming by rememberSaveable { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    fun run(work: suspend () -> Unit) {
        isBusy = true
        scope.launch { try { work() } finally { isBusy = false } }
    }
    val isDone = scan.status == PulseScanState.COMPLETED
    val canRepeat = isDone && app.me?.canRunPulseScans == true && (scan.target != null || scan.inputDescription != null)

    OverflowMenu(listOfNotNull(
        MenuAction("Scan again", Icons.Rounded.Refresh, enabled = !isBusy) { run { desk.rescan(scan)?.let { navigator.open(PulseReportRoute(it)) } } }.takeIf { canRepeat },
        MenuAction("Open as PDF", Icons.Rounded.PictureAsPdf, enabled = !isBusy) { run { desk.openPdf(context, scan) } }.takeIf { isDone && scan.isShared },
        MenuAction("Rename", Icons.Rounded.Edit) { isRenaming = true },
        MenuAction("Delete", Icons.Rounded.Delete, destructive = true, group = 1) { isDeleting = true },
    ))
    if (isRenaming) RenameForm(desk, scan) { isRenaming = false }
    if (isDeleting) {
        ConfirmDialog(
            "Delete this scan?", "The report goes, and any public link to it stops working. This can\u2019t be undone.", "Delete", onDismiss = { isDeleting = false },
        ) {
            isDeleting = false
            scope.launch { if (desk.delete(scan.id)) navigator.back() }
        }
    }
}

@Composable
private fun RenameForm(desk: PulseDesk, scan: PulseScan, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(scan.projectName) }
    val trimmed = name.trim()
    FormScreen(
        "Rename scan", "Save", onDismiss, edited = trimmed != scan.projectName, canSave = trimmed.isNotEmpty() && trimmed.length <= 200,
        onSave = { desk.rename(scan.id, trimmed) },
    ) { TextFieldRow("Project", name, { name = it }) }
}

// Not a report yet

@Composable
private fun Running(desk: PulseDesk, scan: PulseScan) {
    val app = LocalApp.current
    var isStopping by remember { mutableStateOf(false) }
    val progress = desk.progress(scan.id)
    Card {
        Text(if (progress?.writingUp == true) "Writing it up" else "Scanning", style = MaterialTheme.typography.headlineSmallEmphasized)
        Text(
            when (val count = progress?.count ?: 0) { 0 -> "Waiting for the first checks"; 1 -> "1 check back"; else -> "$count checks back" },
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
        )
        LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp))
    }
    GroupNote("The report opens here when the scan is done. It carries on if you leave.")
    Column(Modifier.padding(top = 8.dp)) { Scanned(scan) }
    if (app.me?.canManagePulse == true) {
        FilledTonalButton({ isStopping = true }, Modifier.padding(PageMargin)) { Text("Stop scan") }
    }
    if (isStopping) {
        ConfirmDialog("Stop this scan?", "What it has found so far won\u2019t become a report.", "Stop scan", dismiss = "Keep scanning", onDismiss = { isStopping = false }) {
            isStopping = false
            desk.stop(scan.id)
        }
    }
}

@Composable
private fun Failed(scan: PulseScan, isRetrying: Boolean, canRetry: Boolean, onRetry: () -> Unit) {
    val wasStopped = scan.errorCode == "USER_CANCELLED"
    Card {
        Text(if (wasStopped) "Scan stopped" else "Scan failed", style = MaterialTheme.typography.headlineSmallEmphasized)
        Text(
            if (wasStopped) "Someone stopped it before it finished, so there\u2019s no report."
            else scan.errorMessage?.trim()?.ifEmpty { null } ?: "It didn\u2019t finish, so there\u2019s no report.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
        )
        if (canRetry) FilledTonalButton(onRetry, Modifier.padding(top = 12.dp), enabled = !isRetrying) { Text("Try again") }
    }
    Column(Modifier.padding(top = 16.dp)) { Scanned(scan) }
}

/** What was scanned, for whom and when. */
@Composable
private fun Scanned(scan: PulseScan) = Facts(listOf(
    scan.target?.let { Fact(if (scan.inputType == PulseScanInput.REPO) "Repository" else "Site", it) },
    scan.clientName?.let { Fact("Client", it) },
    Fact(if (scan.status == PulseScanState.RUNNING) "Started" else "Scanned", Dates.dayAndTime(scan.completedAt ?: scan.startedAt)),
))

// The report

private fun LazyListScope.report(desk: PulseDesk, scan: PulseScan, canManage: Boolean, open: (Route) -> Unit) {
    item("score") { Score(scan) }
    scan.scoreBreakdown?.gate?.let { item("gate") { Release(it) } }
    header("Summary")
    item("summary") {
        Words(scan.summary, "The AI write-up didn\u2019t run for this scan. What\u2019s below comes from the checks themselves.")
    }
    desk.changes(scan.id)?.let { changes ->
        header("Since last time")
        item("changes") { GroupRow(changes.summary, titleLines = 6) { open(PulseChangesRoute(scan.id)) } }
    }

    val fix = desk.checks(scan, CheckList.FIX)
    if (fix.isNotEmpty()) findings(scan, CheckList.FIX, fix, open)
    else if (scan.checks.isNotEmpty()) {
        header("Fix")
        item("nothing") { Words(null, "No check that ran found something to fix.") }
    }
    findings(scan, CheckList.WORTH_FIXING, desk.checks(scan, CheckList.WORTH_FIXING), open)

    val areas = scan.scoreBreakdown?.byCategory.orEmpty()
    val lowest = areas.scored().take(4)
    if (lowest.isNotEmpty()) {
        header("Lowest areas", action = "See all".takeIf { areas.size > lowest.size }) { open(PulseAreasRoute(scan.id)) }
        group(lowest, key = { "area:${it.category}" }) { area, position -> AreaRow(area, position) }
    }

    header("Other checks")
    item("rest") {
        val lists = listOf(CheckList.UNCHECKED, CheckList.SET_ASIDE, CheckList.PASSING, CheckList.NOT_APPLICABLE)
            .map { it to desk.checks(scan, it).size }.filter { (list, count) -> count > 0 || list != CheckList.SET_ASIDE }
        Column {
            Facts(lists.map { (list, count) ->
                val hasMore = count > 0 || (list == CheckList.UNCHECKED && scan.scoreBreakdown?.collectors?.gaps?.isNotEmpty() == true)
                Fact(list.title, "$count", onClick = { open(PulseChecksRoute(scan.id, list)) }.takeIf { hasMore })
            })
            GroupNote("A check Pulse couldn\u2019t finish is never counted as passing.")
        }
    }
    if (canManage) item("share") { Sharing(desk, scan) }
    header("This scan")
    item("scanned") { Column { Scanned(scan) } }
}

/** The worst few, with the rest a tap away. */
private fun LazyListScope.findings(scan: PulseScan, list: CheckList, checks: List<PulseCheck>, open: (Route) -> Unit) {
    if (checks.isEmpty()) return
    val worst = PulseCheckGroup.groups(checks).flatMap { it.checks }.sortedBy { SEVERITIES.indexOf(it.severity).let { rank -> if (rank < 0) 2 else rank } }
    header("${list.title} (${checks.size})", key = list, action = "See all".takeIf { checks.size > SHOWN }) { open(PulseChecksRoute(scan.id, list)) }
    group(worst.take(SHOWN), key = { it.id }) { check, position -> CheckRow(check, position, showsArea = true) { open(PulseCheckRoute(scan.id, check.id)) } }
}

private val SEVERITIES = listOf("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO")

@Composable
private fun Score(scan: PulseScan) {
    val breakdown = scan.scoreBreakdown
    Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 8.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        val score = scan.healthScore
        if (score == null) Text("This scan has no score", style = MaterialTheme.typography.titleLarge)
        else {
            // The ring draws itself up to the score the first time it's seen.
            var shown by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { shown = true }
            val filled by animateFloatAsState(if (shown) score.coerceIn(0, 100) / 100f else 0f, MaterialTheme.motionScheme.slowEffectsSpec())
            val thick = with(LocalDensity.current) { Stroke(12.dp.toPx(), cap = StrokeCap.Round) }
            Box(Modifier.clearAndSetSemantics { contentDescription = "Score $score ${change(scan, score)}" }, Alignment.Center) {
                CircularWavyProgressIndicator({ filled }, Modifier.size(200.dp), scoreColour(score), stroke = thick, trackStroke = thick, wavelength = 44.dp)
                Text("$score", style = MaterialTheme.typography.displayLargeEmphasized.copy(fontFeatureSettings = "tnum"), maxLines = 1)
            }
            Text(change(scan, score), Modifier.clearAndSetSemantics {}, MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        }
        val notes = listOfNotNull(breakdown?.completeness?.let { "Pulse could check ${it.roundToInt()}% of what applies here. The rest isn\u2019t in the score." }) +
            breakdown?.capsApplied.orEmpty().map { "Held back: ${it.reason}" }
        notes.forEach {
            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading))
        }
    }
}

private fun change(scan: PulseScan, score: Int): String {
    val moved = score - (scan.previousHealthScore ?: return "Out of 100")
    return if (moved == 0) "Out of 100, same as last time" else "Out of 100, ${if (moved > 0) "up" else "down"} ${abs(moved)} from last time"
}

/** Whether it can ship, and why. */
@Composable
private fun Release(gate: PulseScoreBreakdown.Gate) {
    val severity = FoundryTheme.severity
    val (icon, tint) = when (gate.decision) {
        "READY" -> Icons.Rounded.CheckCircle to severity.success
        "CONDITIONAL" -> Icons.Rounded.Warning to severity.warning
        "BLOCKED" -> Icons.Rounded.Block to severity.danger
        else -> Icons.AutoMirrored.Rounded.HelpOutline to MaterialTheme.colorScheme.onSurfaceVariant
    }
    GroupRow(
        leading = { Icon(icon, null, tint = tint) },
        supporting = if (gate.reasons.isEmpty()) null else { { Column { gate.reasons.forEach { Text(it.summary) } } } },
    ) { Text(gate.label, style = MaterialTheme.typography.titleMedium) }
}

/** The report's public link. Anyone who has it can read the report, so turning it on asks first. */
@Composable
private fun Sharing(desk: PulseDesk, scan: PulseScan) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var changing by remember { mutableStateOf<Boolean?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    val link = desk.publicLink(scan)?.takeUnless { isSaving }
    val rows = if (link == null) 1 else 3
    Column {
        SectionHeader("Sharing")
        SwitchRow("Public link", scan.isShared, RowPosition(0, rows), enabled = !isSaving) { changing = it }
        if (link != null) {
            GroupRow("Send link", position = RowPosition(1, rows)) { shareText(context, link, "${scan.projectName} Pulse report") }
            GroupRow("Copy link", position = RowPosition(2, rows)) {
                scope.launch { clipboard.put(link) }
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            }
        }
        GroupNote(if (scan.isShared) "Anyone with the link can read this report." else "Only your team can see this report.")
    }
    val turningOn = changing ?: return
    ConfirmDialog(
        if (turningOn) "Make this report public?" else "Turn off the public link?",
        if (turningOn) "Anyone with the link can read this report without signing in." else "The link stops working for everyone who has it. Turning it on again makes a new one.",
        if (turningOn) "Make public" else "Turn off", destructive = !turningOn, onDismiss = { changing = null },
    ) {
        changing = null
        isSaving = true
        scope.launch { try { desk.setShared(scan, turningOn) } finally { isSaving = false } }
    }
}

// Shared by the report and its pages

/** A card holding words rather than rows. */
@Composable
internal fun Card(content: @Composable () -> Unit) =
    Surface(Modifier.fillMaxWidth().padding(horizontal = PageMargin), MaterialTheme.shapes.large, FoundryTheme.card) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) { content() }
    }

/** A paragraph you can select, or [otherwise] in a quieter colour when there isn't one. */
@Composable
internal fun Words(text: String?, otherwise: String) = Card {
    if (text != null) SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
    else Text(otherwise, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
}

internal fun List<PulseScoreBreakdown.Category>.scored() = filter { it.score != null }.sortedWith(compareBy({ it.score }, { it.category }))
