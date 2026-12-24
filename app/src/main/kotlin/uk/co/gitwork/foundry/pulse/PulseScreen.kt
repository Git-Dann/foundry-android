package uk.co.gitwork.foundry.pulse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.PulseScanInput
import uk.co.gitwork.foundry.core.model.PulseScanState
import uk.co.gitwork.foundry.core.model.PulseScanSummary
import uk.co.gitwork.foundry.core.model.canRunPulseScans
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.PulseReportRoute
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SearchPage
import uk.co.gitwork.foundry.ui.SnackbarMessage
import uk.co.gitwork.foundry.ui.group

/** Every production-readiness scan this person may see, newest first. */
@Composable
internal fun PulseScreen() {
    val app = LocalApp.current
    val desk = pulseDesk()
    val navigator = LocalNavigator.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val canScan = app.me?.canRunPulseScans == true
    val isRunning = desk.scans.valueOrNull.orEmpty().any { it.status == PulseScanState.RUNNING }
    var starting by rememberSaveable { mutableStateOf(false) }
    // It looks again only while the list is on screen and the app is in front.
    LaunchedEffect(desk, lifecycle, isRunning) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { desk.watch() } }
    SnackbarMessage(desk.message) { desk.message = null }

    SearchPage(
        "Search scans", desk.search, { desk.search = it }, navigator::back,
        floatingActionButton = {
            if (canScan) SmallExtendedFloatingActionButton({ starting = true }) {
                Icon(Icons.Rounded.Add, null)
                Text("New scan", Modifier.padding(start = 8.dp))
            }
        },
    ) { padding ->
        LoadableContent(desk.scans, { scope.launch { desk.refresh() } }, Modifier.padding(padding)) { scans ->
            val shown = scans.filter { it.matches(desk.search) }
            when {
                scans.isEmpty() -> EmptyState(
                    "No scans", if (canScan) "Scan a site or a repository to see how ready it is." else "Scans of the clients you work on show here.", Modifier.padding(padding),
                )
                shown.isEmpty() -> EmptyState("No results for \u201C${desk.search.trim()}\u201D", "Try a project, a client or an address.", Modifier.padding(padding))
                else -> Refreshable(desk::refresh, Modifier.padding(top = padding.calculateTopPadding())) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = padding.calculateBottomPadding() + 96.dp)) {
                        group(shown, key = { it.id }) { scan, position ->
                            ScanRow(scan, position, Modifier.animateItem()) { navigator.open(PulseReportRoute(scan.id)) }
                        }
                    }
                }
            }
        }
    }
    if (starting) NewScanForm(desk) { started ->
        starting = false
        if (started != null) navigator.open(PulseReportRoute(started))
    }
}

/** The project, what was scanned and when, with its score or how it's doing. */
@Composable
private fun ScanRow(scan: PulseScanSummary, position: RowPosition, modifier: Modifier, onClick: () -> Unit) = GroupRow(
    modifier, position,
    supporting = {
        Column {
            Text(about(scan), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Dates.ago(scan.createdAt))
        }
    },
    trailing = {
        val score = scan.healthScore
        when {
            scan.status == PulseScanState.RUNNING -> LoadingIndicator(Modifier.size(36.dp).semantics { contentDescription = "Running" })
            scan.status == PulseScanState.FAILED -> Text("Failed", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            score == null -> Text("No score", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            else -> Text(
                "$score", Modifier.semantics { contentDescription = "Score $score out of 100" }, scoreColour(score),
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
        }
    },
    onClick = onClick,
) { Text(scan.projectName, maxLines = 2, overflow = TextOverflow.Ellipsis) }

/** The address, and the client where that says something new. */
private fun about(scan: PulseScanSummary): String =
    listOfNotNull(scan.target, scan.clientName).filter { it != scan.projectName }.joinToString(" \u00B7 ")
        .ifEmpty { if (scan.inputType == PulseScanInput.TEXT) "From a description" else "No address" }

/** The web's bands. The colour goes with the figure, never instead of it. */
@Composable
internal fun scoreColour(score: Int): Color = with(FoundryTheme.severity) { if (score >= 75) success else if (score >= 50) warning else danger }
