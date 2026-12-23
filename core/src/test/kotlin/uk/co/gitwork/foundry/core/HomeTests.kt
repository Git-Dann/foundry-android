package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.model.ExpenseClaim
import uk.co.gitwork.foundry.core.model.HomeBlock
import uk.co.gitwork.foundry.core.model.LeaveRequest
import uk.co.gitwork.foundry.core.model.MyDay
import uk.co.gitwork.foundry.core.model.NeedsYou
import uk.co.gitwork.foundry.core.model.NeedsYouAction
import uk.co.gitwork.foundry.core.model.NeedsYouApi
import uk.co.gitwork.foundry.core.model.NeedsYouHold
import uk.co.gitwork.foundry.core.model.NeedsYouItem
import uk.co.gitwork.foundry.core.model.NeedsYouItem.Severity
import uk.co.gitwork.foundry.core.model.NeedsYouUpdate
import uk.co.gitwork.foundry.core.model.PulseStats
import uk.co.gitwork.foundry.core.model.SnoozePreset
import uk.co.gitwork.foundry.core.model.StandupRoster
import uk.co.gitwork.foundry.core.model.TaskAttention
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class HomeBlockTests {
    @Test fun `ids keep their order, and unknown ids and repeats are dropped`() {
        val blocks = HomeBlock.parse(listOf("today", "needs-you", "sparkles", "desk", "today", "team-leave"))
        assertEquals(listOf(HomeBlock.TODAY, HomeBlock.NEEDS_YOU, HomeBlock.DESK, HomeBlock.TEAM_LEAVE), blocks)
    }

    @Test fun `Care is never shown while its screens are hidden`() {
        assertTrue(HomeBlock.CARE.isHidden)
        assertFalse(HomeBlock.PULSE.isHidden)
    }
}

class NeedsYouTests {
    private val inbox = read<NeedsYou>(
        """
        {
          "items": [
            {"id":"monitors:m1","source":"monitors","severity":"critical","title":"Bright Harbour API is down",
             "detail":"Production, 12 minutes","why":"A production monitor is down","clientName":"Bright Harbour",
             "href":"/app/monitors","action":"Open","since":"2026-12-22T09:30:00.000Z","fingerprint":"down",
             "actions":[{"kind":"acknowledge","clientSlug":"bright-harbour","incidentId":"i1"},
                        {"kind":"post-update","clientSlug":"bright-harbour","incidentId":"i1"}],
             "hold":null},
            {"id":"commitments:c1","source":"commitments","severity":"info","title":"Send Sam the brief",
             "detail":"","why":"You said you would","clientName":null,"href":"/app/backstage/commitments",
             "action":"Review","since":null,"fingerprint":"suggested",
             "actions":[{"kind":"accept-commitment","commitmentId":"c1"},{"kind":"teleport","to":"mars"}],
             "hold":{"state":"snoozed","until":"2026-12-23T08:00:00.000Z"}},
            {"id":"slack:bright:1","source":"slack","severity":"loud","title":"Reply to Ana",
             "why":"","clientName":"Bright Harbour","href":"https://gitwork.slack.com/x","action":"Reply in Slack",
             "since":null,"fingerprint":"1","actions":[],"hold":null}
          ],
          "checked": ["monitors","commitments","slack"],
          "failed": ["pulse"],
          "readAt": "2026-12-22T10:00:00.000Z"
        }
        """,
    )

    @Test fun `decodes the inbox, keeping unknown severities and dropping unknown actions`() {
        val (monitor, commitment, slack) = inbox.items
        assertEquals(Severity.CRITICAL, monitor.severity)
        val acknowledge = NeedsYouAction.Acknowledge("bright-harbour", "i1")
        assertEquals(listOf(acknowledge, NeedsYouAction.PostUpdate("bright-harbour", "i1")), monitor.actions)
        assertEquals(acknowledge, monitor.primaryAction)
        assertFalse(monitor.canHold)

        assertEquals(listOf(NeedsYouAction.AcceptCommitment("c1")), commitment.actions)
        assertEquals(NeedsYouItem.Hold.State.SNOOZED, commitment.hold?.state)
        assertFalse(commitment.canDismiss)

        assertEquals(Severity.INFO, slack.severity)
        assertEquals("", slack.detail)
        assertNull(slack.nativeRoute)
    }

    @Test fun `open leaves out held items, and a failed source is never all clear`() {
        assertEquals(listOf("monitors:m1", "slack:bright:1"), inbox.open.map { it.id })
        assertEquals(listOf("commitments:c1"), inbox.snoozed.map { it.id })
        assertFalse(inbox.copy(items = emptyList()).isAllClear)
        assertTrue(inbox.copy(items = emptyList(), failed = emptyList()).isAllClear)
    }

    @Test fun `a hold sends only the keys its action takes`() {
        val item = NeedsYouItem("requests:r1", "requests", Severity.WARN, "x", fingerprint = "new")
        val snooze = NeedsYouApi.hold(NeedsYouHold.Snooze(Instant.parse("2026-12-23T08:00:00Z")), item).sent
        assertEquals(
            mapOf("action" to "snooze", "itemKey" to "requests:r1", "fingerprint" to "new", "until" to "2026-12-23T08:00:00.000Z"),
            snooze.mapValues { snooze.text(it.key) },
        )
        val clear = NeedsYouApi.hold(NeedsYouHold.Clear, item).sent
        assertEquals(mapOf("action" to "clear", "itemKey" to "requests:r1"), clear.mapValues { clear.text(it.key) })
    }

    @Test fun `each action goes to its source's own route`() {
        val ack = NeedsYouApi.run(NeedsYouAction.Acknowledge("bright-harbour", "i1"))!!
        assertEquals(HttpMethod.POST, ack.method)
        assertEquals("api/clients/bright-harbour/wiki/monitors/incidents/i1", ack.path)
        val dealt = NeedsYouApi.run(NeedsYouAction.MarkDealtWith("acme", "r9"))!!
        assertEquals(HttpMethod.PATCH, dealt.method)
        assertEquals("api/clients/acme/wiki/intake-items/r9", dealt.path)
        // An update needs a message, so there's no one-tap call for it.
        val update = NeedsYouAction.PostUpdate("a", "b")
        assertNull(NeedsYouApi.run(update))
        val sent = NeedsYouApi.run(update, NeedsYouUpdate("monitoring", "Back up", isPublic = false))!!.sent
        assertEquals(setOf("action", "status", "message", "isPublic"), sent.keys)
    }

    @Test fun `snooze presets match the web - 3 hours, 8am tomorrow, 8am next Monday`() {
        val london = ZoneId.of("Europe/London")
        fun at(text: String) = LocalDateTime.parse(text).atZone(london).toInstant()
        val monday = at("2026-12-21T15:00")
        assertEquals(monday + Duration.ofHours(3), SnoozePreset.THREE_HOURS.until(monday, london))
        assertEquals(at("2026-12-22T08:00"), SnoozePreset.TOMORROW_MORNING.until(monday, london))
        // On a Monday, "next week" is the Monday after, not today.
        assertEquals(at("2026-12-28T08:00"), SnoozePreset.NEXT_WEEK.until(monday, london))
        assertEquals(at("2026-12-28T08:00"), SnoozePreset.NEXT_WEEK.until(at("2026-12-26T09:00"), london))
    }
}

class HomeDataTests {
    private val task = """
        {"id":"t1","workspaceId":"w","client":{"id":"c1","name":"Bright Harbour","slug":"bright-harbour"},"assignees":[],
         "title":"Fix the booking calendar","description":null,"status":"DOING","priority":"HIGH",
         "dueDate":"2026-12-20T00:00:00.000Z","commentCount":2,"metadata":null}
    """

    @Test fun `task attention decodes the list variant of a task`() {
        val attention = read<TaskAttention>("""{"overdue":[$task],"overdueCount":4,"doing":[],"dueSoonCount":2,"doingCount":3}""")
        assertEquals(4, attention.overdueCount)
        val task = attention.overdue.first()
        assertEquals("bright-harbour", task.client.slug)
        assertEquals("In progress", task.statusLabel)
        assertTrue(task.isOverdue(Instant.parse("2026-12-22T10:00:00Z")))
        assertFalse(task.isOverdue(Instant.parse("2026-12-20T23:00:00Z")))
        assertEquals("/app/portal/bright-harbour/tasks?task=t1", task.webPath)
    }

    @Test fun `my day reads the standup and the work lists`() {
        val day = read<MyDay>(
            """
            {"date":"2026-12-22T00:00:00.000Z","isMonday":false,
             "update":{"id":null,"workDate":"2026-12-22T00:00:00.000Z","amPushedAt":"2026-12-22T09:01:00.000Z","pmPushedAt":null,"weekPlan":null,"note":null},
             "suggestedWeekPlan":"","doing":[$task],"done":[],"upcoming":null,"fromPlan":[],"fromPlanTotal":7}
            """,
        )
        assertNotNull(day.update.amPushedAt)
        assertNull(day.update.pmPushedAt)
        assertEquals(1, day.doing.size)
        assertEquals(7, day.fromPlanTotal)
    }

    @Test fun `standups count who has sent each update`() {
        val roster = read<StandupRoster>(
            """
            {"date":"2026-12-22","allPushed":false,"devs":[
              {"user":{"id":"u1","name":"Sam","avatarUrl":null},"amPushedAt":"2026-12-22T09:00:00.000Z","pmPushedAt":"2026-12-22T17:00:00.000Z","doingCount":2,"doneCount":1},
              {"user":{"id":"u2","name":"Ana","avatarUrl":"/api/avatars/u2"},"amPushedAt":"2026-12-22T09:30:00.000Z","pmPushedAt":null,"doingCount":1,"doneCount":0}]}
            """,
        )
        assertEquals(2, roster.morningCount)
        assertEquals(1, roster.eveningCount)
    }

    @Test fun `Pulse stats allow no average yet`() {
        val stats = read<PulseStats>(
            """
            {"totalScans":0,"completedScans":0,"avgHealthScore":null,"awaitingFollowUp":0,"totalCriticalGaps":0,
             "healthTiers":{"green":0,"amber":0,"red":0},"recentScans":[]}
            """,
        )
        assertNull(stats.avgHealthScore)
        assertEquals(0, stats.healthTiers.total)
    }

    @Test fun `leave and expenses decode, date-only days included`() {
        val leave = read<List<LeaveRequest>>(
            """
            [{"id":"l1","workspaceId":"w","user":{"id":"u1","name":"Sam Lee","avatarUrl":null},"type":"ANNUAL",
              "startDate":"2027-01-04","endDate":"2027-01-06T00:00:00.000Z","halfDayStart":false,"halfDayEnd":true,
              "countsToAllowance":true,"workingDays":2.5,"reason":null,"status":"PENDING","approvedBy":null,
              "approvedAt":null,"rejectionNote":null,"createdAt":"2026-12-20T10:00:00.000Z","updatedAt":"2026-12-20T10:00:00.000Z"}]
            """,
        ).first()
        assertEquals(2.5, leave.workingDays, 0.0)
        assertEquals("Annual leave", leave.typeLabel)

        val expense = read<List<ExpenseClaim>>(
            """
            [{"id":"e1","workspaceId":"w","user":{"id":"u1","name":"Sam Lee","avatarUrl":null},"amount":42.5,
              "currency":"GBP","category":"TRAVEL","vendor":"  ","occurredOn":"2026-12-18","notes":null,"hasReceipt":true,
              "receiptResolved":false,"status":"SUBMITTED","reviewedBy":null,"reviewedAt":null,"reviewNote":null,
              "createdAt":"2026-12-18T10:00:00.000Z","updatedAt":"2026-12-18T10:00:00.000Z"}]
            """,
        ).first()
        assertEquals("Travel", expense.title)
        assertEquals(42.5, expense.amount, 0.0)
    }
}
