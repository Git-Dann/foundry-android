package uk.co.gitwork.foundry

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import org.junit.Test
import uk.co.gitwork.foundry.pulse.CheckList
import uk.co.gitwork.foundry.pulse.PulseAreasRoute
import uk.co.gitwork.foundry.pulse.PulseChangesRoute
import uk.co.gitwork.foundry.pulse.PulseCheckRoute
import uk.co.gitwork.foundry.pulse.PulseChecksRoute
import uk.co.gitwork.foundry.shell.PulseReportRoute
import uk.co.gitwork.foundry.shell.PulseRoute

class PulseShots(look: Look) : ScreenshotTest(look) {
    private val harbour = PulseReportRoute("s-harbour")
    private fun text(text: String) = compose.onAllNodes(hasText(text)).onLast()
    private fun reveal(text: String) = compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(text, substring = true))

    @Test fun list() = shot("pulse-list", PulseRoute)

    @Test fun nothingFound() = shot("pulse-search", PulseRoute) { compose.onNode(hasSetTextAction()).performTextInput("lighthouse") }

    @Test fun newScan() = shot("pulse-new", PulseRoute) { compose.onNode(hasContentDescription("New scan")).performClick() }

    @Test fun newScanFilled() = shot("pulse-new-filled", PulseRoute) {
        compose.onNode(hasContentDescription("New scan")).performClick()
        settle()
        compose.onNode(hasSetTextAction() and hasText("Website or GitHub repository")).performTextInput("tidewater/tidewater-api")
    }

    @Test fun describing() = shot("pulse-new-described", PulseRoute) {
        compose.onNode(hasContentDescription("New scan")).performClick()
        settle()
        text("Description").performClick()
    }

    @Test fun running() = shot("pulse-running", PulseReportRoute("s-running"))

    @Test fun failed() = shot("pulse-failed", PulseReportRoute("s-failed"))

    @Test fun report() = shot("pulse-report", harbour)

    @Test fun findings() = shot("pulse-report-findings", harbour) { reveal("Worth fixing (") }

    @Test fun areas() = shot("pulse-report-areas", harbour) { reveal("A check Pulse couldn\u2019t finish") }

    @Test fun foot() = shot("pulse-report-foot", harbour) { reveal("Scanned") }

    @Test fun noWriteUp() = shot("pulse-report-no-write-up", PulseReportRoute("s-juniper"))

    @Test fun nothingToFix() = shot("pulse-report-good", PulseReportRoute("s-beacon"))

    @Test fun menu() = shot("pulse-menu", harbour) { compose.onAllNodes(hasContentDescription("More", substring = true)).onLast().performClick() }

    @Test fun allAreas() = shot("pulse-areas", PulseAreasRoute("s-harbour"))

    @Test fun changes() = shot("pulse-changes", harbour) {
        reveal("Two things were fixed")
        text("Two things were fixed and one is new since last time.").performClick()
    }

    @Test fun worthFixing() = shot("pulse-checks", PulseChecksRoute("s-harbour", CheckList.WORTH_FIXING))

    @Test fun unchecked() = shot("pulse-unchecked", PulseChecksRoute("s-harbour", CheckList.UNCHECKED))

    @Test fun check() = shot("pulse-check", PulseCheckRoute("s-harbour", "backup"))

    @Test fun checkFoot() = shot("pulse-check-foot", PulseCheckRoute("s-harbour", "backup")) { reveal("GET /backup.sql") }

    @Test fun setAside() = shot("pulse-check-set-aside", PulseCheckRoute("s-harbour", "hreflang"))

    @Test fun accept() = shot("pulse-accept", PulseCheckRoute("s-harbour", "backup")) {
        reveal("Accept the risk")
        text("Accept the risk").performClick()
    }
}
