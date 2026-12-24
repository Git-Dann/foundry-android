package uk.co.gitwork.foundry.pulse

import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.shell.PulseReportRoute
import uk.co.gitwork.foundry.shell.PulseRoute
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.ui.EmptyState

@Serializable internal data class PulseAreasRoute(val scanId: String) : Route
@Serializable internal data class PulseChecksRoute(val scanId: String, val list: CheckList) : Route
@Serializable internal data class PulseCheckRoute(val scanId: String, val checkId: String) : Route
@Serializable internal data class PulseChangesRoute(val scanId: String) : Route

private const val SCENE = "pulse"

/** The pages this area draws. On a wide screen the scans and a report sit side by side. */
fun EntryProviderScope<NavKey>.pulseEntries() {
    entry<PulseRoute>(metadata = ListDetailSceneStrategy.listPane(SCENE) { EmptyState("Choose a scan") }) { PulseScreen() }
    entry<PulseReportRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { ReportScreen(it.scanId) }
    entry<PulseAreasRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { AreasScreen(it.scanId) }
    entry<PulseChecksRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { ChecksScreen(it.scanId, it.list) }
    entry<PulseCheckRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { CheckScreen(it.scanId, it.checkId) }
    entry<PulseChangesRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { ChangesScreen(it.scanId) }
}
