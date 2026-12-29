package uk.co.gitwork.foundry

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import org.junit.After
import org.junit.Test
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.samples.portalSections
import uk.co.gitwork.foundry.samples.portalWikis
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.welcome.ClientWelcome

/** The app a client signs in to, reached the way they'd reach it. */
class PortalShots(look: Look) : ScreenshotTest(look) {
    @After fun reset() { portalWikis = 1; portalSections = null }

    private fun client(name: String, then: () -> Unit = {}) {
        onMain {
            app.prefs.set(Prefs.CLIENT_WELCOMED, true)
            app.prefs.set(Prefs.WALLPAPER, false)
            Samples.clientSignIn!!(app)
        }
        compose.setContent { Foundry(app) }
        settle()
        then()
        settle()
        save(name)
    }

    private fun tap(text: String, substring: Boolean = false) {
        val row = hasText(text, substring = substring) and hasClickAction()
        // The one in the page rather than in the bar, scrolled to if it's further down.
        if (compose.onAllNodes(row).fetchSemanticsNodes().isEmpty()) compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(row)
        compose.onAllNodes(row).onFirst().performClick()
        settle()
    }

    private fun describe(text: String) { compose.onAllNodes(hasContentDescription(text)).onFirst().performClick(); settle() }

    /** The menu's own row, which is over the page: Home can have a card by the same name. */
    private fun menu(section: String) { describe("Menu"); compose.onAllNodes(hasText(section) and hasClickAction()).onLast().performClick(); settle() }

    @Test fun home() = client("portal-home")
    @Test fun menu() = client("portal-menu") { describe("Menu") }
    @Test fun chooser() { portalWikis = 3; client("portal-chooser") }
    @Test fun account() = client("portal-account") { describe("Menu"); tap("ana@tidewater.example") }
    @Test fun plan() = client("portal-plan") { tap("Plan") }
    @Test fun board() = client("portal-board") { tap("Plan"); describe("Board") }
    @Test fun card() = client("portal-card") { tap("Fix the blank map", substring = true) }
    @Test fun cardChanges() = client("portal-card-changes") { tap("Fix the blank map", substring = true); tap("Changes needed") }
    @Test fun requests() = client("portal-requests") { tap("Requests") }
    @Test fun answer() = client("portal-answer") { tap("Requests"); tap("Which countries", substring = true) }
    @Test fun newRequest() = client("portal-request-new") { tap("Requests"); describe("New request") }
    @Test fun request() = client("portal-request") { tap("Requests"); tap("Bigger buttons", substring = true) }
    @Test fun changelog() = client("portal-changelog") { compose.onAllNodes(hasText("Changelog") and hasClickAction()).onLast().performClick(); settle(); compose.onAllNodes(hasText("Approve all")).onFirst().assertExists() }
    @Test fun pages() = client("portal-pages") { menu("Pages") }
    @Test fun newPage() = client("portal-page-new") {
        menu("Pages"); describe("New page")
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("What we agreed")
        describe("Heading")
    }
    @Test fun launchpad() = client("portal-launchpad") { menu("Launchpad") }
    @Test fun document() = client("portal-document") { menu("Launchpad"); tap("Privacy policy") }
    @Test fun documentEdit() = client("portal-document-edit") { menu("Launchpad"); tap("Privacy policy"); describe("Edit") }
    @Test fun cardMenu() = client("portal-card-menu") { tap("Fix the blank map", substring = true); describe("More") }
    @Test fun onlyRequests() { portalSections = listOf("intake"); client("portal-only-section") }
    @Test fun welcome0() = shot("portal-welcome0") { ClientWelcome("Tidewater", 0) {} }
    @Test fun welcome1() = shot("portal-welcome1") { ClientWelcome("Tidewater", 1) {} }
}
