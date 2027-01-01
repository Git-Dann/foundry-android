package uk.co.gitwork.foundry

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Test
import uk.co.gitwork.foundry.core.model.HomeTask
import uk.co.gitwork.foundry.core.model.MyDay
import uk.co.gitwork.foundry.home.HomeCard
import uk.co.gitwork.foundry.home.HomeModel
import uk.co.gitwork.foundry.home.Waiting
import uk.co.gitwork.foundry.home.StandupForm
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.shell.CalendarRoute
import uk.co.gitwork.foundry.shell.HomeRoute
import uk.co.gitwork.foundry.shell.MessageRoute
import uk.co.gitwork.foundry.shell.MessagesRoute
import uk.co.gitwork.foundry.shell.MonitorsRoute
import uk.co.gitwork.foundry.shell.NeedsYouRoute
import uk.co.gitwork.foundry.shell.NotificationsRoute
import uk.co.gitwork.foundry.shell.YourTasksRoute
import uk.co.gitwork.foundry.shell.PeopleRoute
import uk.co.gitwork.foundry.shell.PersonRoute
import uk.co.gitwork.foundry.shell.StandupsRoute

class HomeShots(look: Look) : ScreenshotTest(look) {
    private fun scrollTo(text: String) = compose.onAllNodes(hasScrollAction() and androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).onFirst().performScrollToNode(hasText(text))
    private fun tap(text: String) = compose.onAllNodes(hasText(text)).onFirst().performClick()

    @Test fun home() = shot("home", HomeRoute)
    @Test fun homeTrouble() {
        Samples.failing = setOf("api/hq/needs-you", "api/tasks/attention")
        try { shot("home-trouble", HomeRoute) } finally { Samples.failing = emptySet() }
    }
    @Test fun homeNoCalendar() {
        Samples.failing = setOf("api/backstage/calendar/events")
        try { shot("home-no-calendar", HomeRoute) } finally { Samples.failing = emptySet() }
    }
    @Test fun homeWaiting() = shot("home-waiting") { HomeCard(androidx.compose.ui.Modifier) { Waiting("Checking your calendar\u2026") } }
    @Test fun homeMiddle() = shot("home-middle", HomeRoute) { scrollTo("Team") }
    @Test fun homeEnd() = shot("home-end", HomeRoute) { scrollTo("Launch readiness") }
    @Test fun needsYou() = shot("needs-you", NeedsYouRoute)
    @Test fun needsYouSheet() = shot("needs-you-sheet", NeedsYouRoute) { tap("Booking API is down") }
    @Test fun postUpdate() = shot("post-update-sheet", NeedsYouRoute) { tap("Booking API is down"); settle(); tap("Post update") }
    @Test fun standupSheet() {
        val model = HomeModel(app)
        fun task(title: String, client: String, status: String = "DOING") = HomeTask(title, title, status, client = HomeTask.ClientRef(client, client, client))
        val day = MyDay(
            MyDay.Update(), isMonday = true, suggestedWeekPlan = "Finish the saved cards fix",
            doing = listOf(task("Checkout fails on saved cards", "Harbour Health"), task("Route sharing for walkers", "Northwind Outdoors"), task("Settings on small phones", "Tidewater", "IN_REVIEW")),
        )
        shot("standup-sheet") { StandupForm(day, model) {} }
    }
    @Test fun yourTasks() = shot("your-tasks", YourTasksRoute)
    @Test fun standups() = shot("standups", StandupsRoute)
    @Test fun leaveSheet() = shot("leave-sheet", HomeRoute) { scrollTo("To approve"); compose.onAllNodes(hasText("Annual leave", substring = true)).onFirst().performClick() }
    @Test fun calendar() = shot("calendar", CalendarRoute)
    @Test fun eventSheet() = shot("event-sheet", CalendarRoute) { tap("Weekly catch-up with Harbour Health") }
    @Test fun notifications() = shot("notifications", NotificationsRoute)
    @Test fun messages() = shot("messages", MessagesRoute)
    @Test fun message() = shot("message", MessageRoute("m1"))
    @Test fun writeMessage() = shot("write-message", MessagesRoute) { compose.onNode(androidx.compose.ui.test.hasContentDescription("Write message")).performClick() }
    @Test fun people() = shot("people", PeopleRoute)
    @Test fun person() = shot("person", PersonRoute("s-priya"))
    @Test fun monitors() = shot("monitors", MonitorsRoute)
}
