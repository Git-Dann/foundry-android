package uk.co.gitwork.foundry

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.BackstageArea
import uk.co.gitwork.foundry.shell.BackstageRoute
import uk.co.gitwork.foundry.shell.HomeRoute
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.shell.WorkRoute

/** What someone in HR sees: Backstage and approving leave, and none of Portal, as their role says on the web. */
class RoleShots(look: Look) : ScreenshotTest(look) {
    @Before fun asHr() { Samples.asHr = true }
    @After fun back() { Samples.asHr = false }

    private fun none(text: String) = compose.onAllNodesWithText(text).assertCountEquals(0)

    @Test fun menu() = shot("role-hr-menu", HomeRoute) {
        none("Clients")
        none("Dispatch")
        // A link to a client goes nowhere, rather than to a tab they don't have.
        onMain { app.pending = AppRequest.Open(NotificationRoute.Client("harbour-health")) }
        settle()
        compose.onAllNodes(hasContentDescription("Menu", substring = true)).onFirst().performClick()
        settle()
        none("Your clients")
        none("Documents")
        none("Monitors")
    }

    @Test fun work() = shot("role-hr-work", WorkRoute, Tab.WORK) { none("Boards") }

    @Test fun approvals() = shot("role-hr-approvals", BackstageRoute(BackstageArea.TEAM_LEAVE)) {
        assertEquals(true, app.can("backstage.approve"))
        assertEquals(false, app.canOpenClients)
    }
}
