package uk.co.gitwork.foundry

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Test
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.shell.BackstageArea
import uk.co.gitwork.foundry.shell.BackstageRoute
import uk.co.gitwork.foundry.shell.CalendarRoute
import uk.co.gitwork.foundry.shell.ClientsRoute
import uk.co.gitwork.foundry.shell.DispatchRoute
import uk.co.gitwork.foundry.shell.DocumentsRoute
import uk.co.gitwork.foundry.shell.HomeRoute
import uk.co.gitwork.foundry.shell.NotesRoute
import uk.co.gitwork.foundry.shell.PeopleRoute
import uk.co.gitwork.foundry.shell.PulseRoute
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.shell.WikiRoute

/** An unfolded phone or a tablet, on every page a phone fills edge to edge. */
@Config(application = TestApp::class, qualifiers = "w1000dp-h800dp-xhdpi")
class WideShots(look: Look) : ScreenshotTest(look) {
    private fun wide(name: String, route: Route, tab: Tab = Tab.HOME, open: String? = null) = shot("wide-$name", route, tab) {
        open?.let {
            // A row below the fold can exist without being on screen, and a tap on it does nothing.
            compose.onAllNodes(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst().performScrollToNode(hasText(it))
            compose.onAllNodes(hasText(it)).onFirst().performClick()
        }
    }

    @Test fun home() = wide("home", HomeRoute)
    @Test fun dispatch() = wide("dispatch", DispatchRoute, Tab.DISPATCH)
    @Test fun notes() = wide("notes", NotesRoute, Tab.NOTES, open = "Booking app check-in")
    @Test fun backstage() = wide("backstage", BackstageRoute())
    @Test fun calendar() = wide("team-calendar", BackstageRoute(BackstageArea.CALENDAR))
    @Test fun agenda() = wide("agenda", CalendarRoute)
    @Test fun people() = wide("people", PeopleRoute)
    @Test fun documents() = wide("documents", DocumentsRoute, open = "Booking app proposal")
    @Test fun pulse() = wide("pulse", PulseRoute, open = "Harbour Health")
    @Test fun clients() = wide("clients", ClientsRoute, Tab.CLIENTS)
    @Test fun client() = wide("client", ClientsRoute, Tab.CLIENTS, open = "Tidewater")
    @Test fun wikiStart() = wide("wiki-start", WikiRoute("tidewater", name = "Tidewater"), Tab.CLIENTS)
    @Test fun wiki() = wide("wiki", WikiRoute("tidewater", name = "Tidewater"), Tab.CLIENTS, open = "Requests")
}
