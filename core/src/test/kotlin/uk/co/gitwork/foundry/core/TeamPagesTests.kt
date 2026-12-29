package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.model.Agenda
import uk.co.gitwork.foundry.core.model.AgendaApi
import uk.co.gitwork.foundry.core.model.FoundryNotification
import uk.co.gitwork.foundry.core.model.HomeApi
import uk.co.gitwork.foundry.core.model.HomeTask
import uk.co.gitwork.foundry.core.model.MyDay
import uk.co.gitwork.foundry.core.model.NotificationRoute
import uk.co.gitwork.foundry.core.model.NotificationTab
import uk.co.gitwork.foundry.core.model.StaffDirectory
import uk.co.gitwork.foundry.core.model.StandupPhase
import uk.co.gitwork.foundry.core.model.StandupResult
import uk.co.gitwork.foundry.core.model.TeamMessagePage
import uk.co.gitwork.foundry.core.model.UnreadCounts
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Notifications, messages, calendar, people and standups, as Foundry sends them. */
class TeamPagesTests {
    @Test fun `a notification, with the fields the app doesn't use left alone`() {
        val notification = read<List<FoundryNotification>>(
            """
            [{"id":"n1","event":"tasks.mentioned","tab":"for-you","title":"Priya mentioned you","body":null,"count":2,"read":false,"readAt":null,
              "actionUrl":"/app/portal/northwind/tasks?task=t1","clientId":null,"metadata":{"urgent":true},
              "createdAt":"2026-12-23T09:00:00.000Z","updatedAt":"2026-12-23T09:30:00.000Z"}]
            """,
        ).first()
        assertEquals(NotificationRoute.Task("t1", "northwind"), notification.route)
        assertEquals(2, notification.count)
        // Slack's coloured circle goes, and nothing else does.
        assertEquals("Booking API is down", notification.copy(title = "\uD83D\uDD34 Booking API is down").words)
        assertEquals("Slow", notification.copy(title = "\u26A0\uFE0F Slow").words)
        for (title in listOf("3 tasks for you", "Priya mentioned you", "")) assertEquals(title, notification.copy(title = title).words)
        val counts = read<UnreadCounts>("""{"unread":3,"byTab":{"for-you":3,"clients":1}}""")
        assertEquals(listOf(3, 1, 0), NotificationTab.entries.map { counts[it] })
    }

    @Test fun `Google's times - UTC, an offset, and a whole day`() {
        val (call, offset, closed) = read<Agenda>(
            """
            {"connected":true,"connectedAs":"a@b.c","events":[
              {"id":"1","title":"Call","start":"2026-12-23T09:30:00Z","end":"2026-12-23T10:00:00Z","allDay":false,"location":null,"meetLink":"https://meet.google.com/x","htmlLink":null,"attendees":2},
              {"id":"2","title":"Offset","start":"2026-12-23T10:30:00+01:00","end":"2026-12-23T11:00:00+01:00","allDay":false,"location":"Room 4, https://zoom.us/j/1","meetLink":null,"htmlLink":null,"attendees":null},
              {"id":"3","title":"Closed","start":"2026-12-25","end":"2026-12-27","allDay":true,"location":"Studio","meetLink":null,"htmlLink":null,"attendees":0}]}
            """,
        ).events
        assertEquals(call.start, offset.start)
        assertEquals("https://meet.google.com/x", call.joinUrl)
        assertEquals("https://zoom.us/j/1", offset.joinUrl)
        assertNull(offset.place)
        assertEquals("Studio", closed.place)
        assertEquals(listOf(25, 26), (24..27).filter { closed.isOn(LocalDate.of(2026, 12, it)) })
        assertEquals(
            listOf("from" to "2026-12-23T09:30:00Z", "to" to "2026-12-23T10:00:00Z"),
            AgendaApi.events(call.start + Duration.ofMillis(5), Instant.parse("2026-12-23T10:00:00Z")).query,
        )
    }

    @Test fun `a calendar that isn't connected says why`() {
        val agenda = read<Agenda>("""{"connected":false,"reason":"Google sign-in has expired.","events":[]}""")
        assertFalse(agenda.connected)
        assertEquals("Google sign-in has expired.", agenda.reason)
    }

    @Test fun `a message and who's read it`() {
        val message = read<TeamMessagePage>(
            """
            {"messages":[{"id":"m","subject":"Hi","body":"There","createdAt":"2026-12-23T09:00:00.000Z","author":{"id":"u1","name":null,"email":"a@b.c"},
              "recipients":[{"userId":"u2","name":"Leo","email":"l@b.c","readAt":"2026-12-23T09:01:00.000Z"},{"userId":"u3","name":"Tom","email":"t@b.c","readAt":null}],
              "readAt":null,"isAuthor":true}],"nextCursor":null}
            """,
        ).messages.first()
        assertEquals(1, message.readCount)
        assertEquals("a@b.c", message.author.displayName)
    }

    @Test fun `someone on the team, and searching for them by client`() {
        val person = read<StaffDirectory>(
            """
            {"people":[{"key":"m:1","memberId":"1","recordId":null,"name":"Leo Grant","preferredName":null,"pronouns":null,"email":"l@b.c","avatarUrl":null,
              "role":"STAFF","jobTitle":"Lead","department":null,"employmentType":"DIRECTOR","startDate":"2024-03-04","managerRecordId":null,"managerName":null,
              "isDeveloper":false,"hasGithubHandle":false,"primaryStack":null,"currentClients":[{"name":"Northwind","slug":"northwind"}],"archivedAt":null}],"departments":[]}
            """,
        ).people.first()
        assertEquals("Director", person.employmentLabel)
        assertNotNull(person.startDate)
        assertTrue(person.matches("northw"))
        assertFalse(person.matches("priya"))
    }

    @Test fun `an update is grouped as the server posts it`() {
        val north = HomeTask.ClientRef("n", "Northwind", "northwind")
        val acme = HomeTask.ClientRef("a", "Acme", "acme")
        val day = MyDay(
            MyDay.Update(),
            doing = listOf(HomeTask("1", "A", "DOING", client = north), HomeTask("2", "B", "IN_REVIEW", client = north)),
            done = listOf(HomeTask("3", "C", "DONE", client = acme)),
        )
        assertEquals(listOf("In progress", "In review"), day.groups(StandupPhase.MORNING).map { it.title })
        assertEquals(listOf("Done today", "In review", "Still in progress"), day.groups(StandupPhase.EVENING).map { it.title })
        assertEquals(listOf("Northwind"), day.clients(StandupPhase.MORNING).map { it.name })
        assertEquals(listOf("Acme", "Northwind"), day.clients(StandupPhase.EVENING).map { it.name })
    }

    /** The server posts subtasks and leaves them out of the day's own lists. */
    @Test fun `the preview is what will be posted, subtasks and all`() {
        val day = read<MyDay>(
            """
            {"update":{},"isMonday":false,"doing":[],"done":[],
             "posting":{"doing":[{"id":"s","title":"A subtask","status":"DOING","client":{"id":"n","name":"Northwind","slug":"northwind"}}],"done":[]}}
            """,
        )
        assertEquals(listOf("A subtask"), day.groups(StandupPhase.MORNING).flatMap { it.tasks }.map { it.title })
        assertEquals(listOf("Northwind"), day.clients(StandupPhase.MORNING).map { it.name })
        assertTrue(day.canSend(StandupPhase.MORNING, emptySet(), null))
    }

    /** Foundry reads an empty list of clients as every client, so it's never sent. */
    @Test fun `an update with every client left out can't be sent, plan or no plan`() {
        val north = HomeTask.ClientRef("n", "Northwind", "northwind")
        val acme = HomeTask.ClientRef("a", "Acme", "acme")
        val day = MyDay(MyDay.Update(), isMonday = true, doing = listOf(HomeTask("1", "A", "DOING", client = north), HomeTask("2", "B", "DOING", client = acme)))
        assertFalse(day.canSend(StandupPhase.MORNING, setOf("n", "a"), "The plan"))
        assertTrue(day.canSend(StandupPhase.MORNING, setOf("n"), null))
        val quiet = MyDay(MyDay.Update(), isMonday = true)
        assertTrue(quiet.canSend(StandupPhase.MORNING, emptySet(), "The plan"))
        assertFalse(quiet.canSend(StandupPhase.MORNING, emptySet(), " "))
    }

    @Test fun `posting nowhere isn't called sent`() {
        val nowhere = read<StandupResult>("""{"id":"x","workDate":"2026-12-23T00:00:00.000Z","amPushedAt":"2026-12-23T09:00:00.000Z","pmPushedAt":null,"weekPlan":null,"note":null,"posted":0}""")
        assertFalse(nowhere.isClean)
        val refused = read<StandupResult>("""{"amPushedAt":null,"pmPushedAt":null,"weekPlan":null,"note":null,"posted":1,"slackFailures":["external: not_in_channel"]}""")
        assertFalse(refused.isClean)
        assertTrue("not_in_channel" in refused.summary)
    }

    @Test fun `only what was filled in is sent`() {
        val endpoint = HomeApi.sendStandup(StandupPhase.MORNING, note = null, weekPlan = null, clientIds = null)
        assertEquals("""{"phase":"AM"}""", endpoint.body!!.decodeToString())
    }
}
