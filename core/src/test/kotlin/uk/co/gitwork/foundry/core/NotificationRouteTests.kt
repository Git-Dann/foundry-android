package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.core.model.NotificationRoute.Client
import uk.co.gitwork.foundry.core.model.NotificationRoute.Document
import uk.co.gitwork.foundry.core.model.NotificationRoute.Message
import uk.co.gitwork.foundry.core.model.NotificationRoute.PulseReport
import uk.co.gitwork.foundry.core.model.NotificationRoute.Web
import uk.co.gitwork.foundry.core.model.NotificationRoute.Wiki

/** Tapping a notification. */
class NotificationRouteTests {
    private fun opens(path: String, route: NotificationRoute) = assertEquals(route, NotificationRoute.of(path))

    @Test fun `a client's page opens in the app, under either address`() {
        opens("/app/portal/bright-harbour", Client("bright-harbour"))
        opens("/app/clients/bright-harbour?from=push", Client("bright-harbour"))
    }

    @Test fun `a task, a wiki section, a message and Backstage open in the app`() {
        opens("/app/portal/northwind/tasks?task=t1", NotificationRoute.Task("t1", "northwind"))
        opens("/app/portal/northwind/wiki#intake", Wiki("northwind", "intake"))
        opens("/app/portal/northwind/wiki", Wiki("northwind", null))
        opens("/app/messages/abc", Message("abc"))
        opens("/app/messages?open=abc", Message("abc"))
        opens("/app/backstage?area=approvals", NotificationRoute.Backstage)
        assertEquals(Client("northwind"), NotificationRoute.of(mapOf("kind" to "notification", "path" to "/app/portal/northwind")))
    }

    @Test fun `a page the app has no screen for opens on the web`() {
        opens("/app/portal/northwind/tasks", Web("/app/portal/northwind/tasks"))
        opens("/app/pulse/abc/report", Web("/app/pulse/abc/report"))
        val id = "cmabc123def456ghi789jkl01"
        opens("/app/pulse/$id/report", PulseReport(id))
        opens("/app/pulse/$id", PulseReport(id))
        opens("/app/docs/$id", Document(id))
        opens("/app/docs/press/$id", Document(id))
        opens("/app/docs/analytics", Web("/app/docs/analytics"))
        opens("/app/monitors", NotificationRoute.Monitors)
        opens("/app/staff/$id", NotificationRoute.Person(id))
        opens("/app/staff/hiring", Web("/app/staff/hiring"))
        opens("/app", Web("/app"))
    }

    @Test fun `a payload can't send the app off Foundry`() {
        assertNull(NotificationRoute.of("https://evil.example/x"))
        assertNull(NotificationRoute.of("//evil.example/x"))
        assertNull(NotificationRoute.of(mapOf("kind" to "notification")))
    }
}
