package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.*
import java.time.LocalDate
import java.time.ZoneId

// JSON here is shaped as the server writes it: src/types/backstage.ts, and the mappers in
// src/server/backstage.ts and src/server/absences.ts.

private inline fun <reified T> decode(json: String): T = FoundryJson.decodeFromString(json)
private fun body(endpoint: Endpoint<*>): JsonObject = FoundryJson.parseToJsonElement(endpoint.body!!.decodeToString()).jsonObject
private fun JsonObject.text(key: String): String? = get(key)?.jsonPrimitive?.content
private fun day(text: String): LocalDate = LocalDate.parse(text)

/** Backstage: what the server sends. */
class BackstageDecodingTests {
    @Test fun `a leave request`() {
        val leave = decode<List<BackstageLeave>>("""
        [{"id":"l1","workspaceId":"w1","user":{"id":"u1","name":"Priya Shah","avatarUrl":"/api/avatars/u1"},
          "type":"ANNUAL","startDate":"2026-12-28T00:00:00.000Z","endDate":"2026-12-31T00:00:00.000Z",
          "halfDayStart":false,"halfDayEnd":true,"countsToAllowance":true,"workingDays":2.5,"reason":null,
          "status":"REJECTED","approvedBy":{"id":"u2","name":"Dan"},"approvedAt":"2026-12-20T09:12:44.120Z",
          "rejectionNote":"Two others are off","createdAt":"2026-12-19T10:00:00.000Z","updatedAt":"2026-12-20T09:12:44.120Z"}]
        """)
        assertEquals(2.5, leave[0].workingDays, 0.0)
        assertEquals(LeaveStatus.REJECTED, leave[0].status)
        assertEquals("Two others are off", leave[0].rejectionNote)
        assertEquals(day("2026-12-28"), leave[0].startDate)
        assertEquals(day("2026-12-20"), leave[0].approvedAt)
    }

    @Test fun `a reviewed expense keeps only a small receipt`() {
        val expense = decode<BackstageExpense>("""
        {"id":"e1","workspaceId":"w1","user":{"id":"u1","name":"Tom","avatarUrl":null},"amount":42.8,"currency":"GBP",
         "category":"TRAVEL","vendor":"GWR","occurredOn":"2026-12-22T00:00:00.000Z","notes":null,"hasReceipt":true,
         "receiptResolved":true,"status":"APPROVED","reviewedBy":{"id":"u2","name":"Dan"},
         "reviewedAt":"2026-12-22T12:00:00.000Z","reviewNote":null,"createdAt":"2026-12-22T09:00:00.000Z",
         "updatedAt":"2026-12-22T12:00:00.000Z"}
        """)
        assertEquals(true, expense.receiptResolved)
        assertEquals(ExpenseStatus.APPROVED, expense.status)
        assertEquals("/api/backstage/expenses/e1/receipt", expense.receiptPath)
    }

    @Test fun `an allowance, whole numbers and halves alike`() {
        val allowance = decode<LeaveAllowance>("""
        {"year":2026,"periodStart":"2026-04-06","periodEnd":"2027-04-05","fromStartDate":true,"isDefaultAllowance":false,
         "allocated":28,"used":10.5,"pending":0,"remaining":17.5}
        """)
        assertEquals(28.0, allowance.allocated, 0.0)
        assertEquals(false, allowance.isDefaultAllowance)
    }

    @Test fun `an absence with a cover, and a kind the app doesn't know reads as Away`() {
        val absences = decode<List<BackstageAbsence>>("""
        [{"id":"a1","userId":"u1","userName":"Tom","userAvatarUrl":null,"date":"2026-12-23T00:00:00.000Z",
          "endDate":"2026-12-24T00:00:00.000Z","kind":"ILL","note":"Flu","createdById":"u2","createdByName":"Dan",
          "slackChannelName":"#team","slackPosted":true,"coverUserId":"u3","coverUserName":"Priya","coverClientId":"c1",
          "coverClientName":"Halden","coverActive":true,"createdAt":"2026-12-23T08:01:00.000Z"},
         {"id":"a2","userId":"u4","userName":"Sam","userAvatarUrl":null,"date":"2026-12-23T00:00:00.000Z","endDate":null,
          "kind":"JURY","note":null,"createdById":null,"createdByName":null,"slackChannelName":null,"slackPosted":false,
          "coverUserId":null,"coverUserName":null,"coverClientId":null,"coverClientName":null,"coverActive":false,
          "createdAt":"2026-12-23T08:01:00.000Z"}]
        """)
        assertEquals("Priya is covering Halden", absences[0].cover)
        assertTrue(absences[0].end > absences[0].start)
        assertEquals(BackstageAbsence.Kind.AWAY, absences[1].what)
        assertEquals(absences[1].start, absences[1].end)
        assertNull(absences[1].cover)
    }

    @Test fun `the team calendar's days, bars, holidays and countries`() {
        val month = decode<TeamCalendarMonth>("""
        {"year":2026,"month":12,"holidayCountries":["GB","PK"],
         "members":[{"id":"u1","name":"Tom","email":"tom@example.com","avatarUrl":null,"role":"DEVELOPER","countryCode":"PK","assignedClientIds":[]}],
         "weeks":[[{"date":"2026-12-25","isCurrentMonth":true,"isToday":false,"isWeekend":false,
           "holidays":[{"date":"2026-12-25","name":"Christmas Day","type":"public","country":"GB"}],
           "leave":[{"leaveRequestId":"l1","userId":"u1","userName":"Tom","type":"OTHER","halfDayStart":false,"halfDayEnd":false,
                     "isStartOfLeave":true,"isEndOfLeave":false,"isHalfDayHere":false}]}]]}
        """)
        assertEquals(listOf("GB", "PK"), month.holidayCountries)
        assertTrue(month.weeks[0][0].holidays[0].isDayOff)
        assertEquals(LeaveType.OTHER, month.weeks[0][0].leave[0].type)
    }

    @Test fun `the team, where a client's login isn't one of them`() {
        val team = decode<List<BackstageMember>>("""
        [{"id":"u1","name":"Tom","email":"t@example.com","avatarUrl":null,"role":"DEVELOPER","countryCode":"PK","assignedClientIds":["c1"]},
         {"id":"g1","name":"Ana","email":"a@example.com","avatarUrl":null,"role":"GUEST","countryCode":"GB","assignedClientIds":[]}]
        """)
        assertEquals(listOf("u1"), team.filter { !it.isExternal }.map { it.id })
    }

    @Test fun `staffing alerts of each kind, and a kind it doesn't know is left out`() {
        val alerts = decode<StaffingAlerts>("""
        {"windowDays":30,"generatedAt":"2026-12-23T10:00:00.000Z","alerts":[
          {"kind":"leave","startDate":"2026-12-28T00:00:00.000Z","endDate":"2026-12-31T00:00:00.000Z","type":"ANNUAL","user":{"id":"u1","name":"Tom"}},
          {"kind":"holiday","date":"2027-01-01T00:00:00.000Z","name":"New Year's Day","country":"GB","affectedMembers":[{"id":"u1","name":"Tom"}]},
          {"kind":"conflict","date":"2026-12-29T00:00:00.000Z","users":[{"id":"u1","name":"Tom"},{"id":"u2","name":"Priya"}]},
          {"kind":"eclipse","date":"2027-08-02T00:00:00.000Z"}]}
        """).alerts
        assertEquals(3, alerts.size)
        val people = listOf(StaffingAlert.Person("u1", "Tom"), StaffingAlert.Person("u2", "Priya"))
        assertEquals(StaffingAlert.Clash(day("2026-12-29"), people), alerts[2])
        assertEquals("leave-u1-2026-12-28-2026-12-31", alerts[0].id)
        assertEquals(day("2027-01-01"), (alerts[1] as StaffingAlert.Holiday).date)
    }

    @Test fun `cover options, Slack channels, connected calendars and client work`() {
        val clients = decode<List<CoverableClient>>("""[{"clientId":"c1","clientName":"Halden","taskCount":4,"assignedUserIds":["u2"]}]""")
        assertEquals(listOf("u2"), clients[0].assignedUserIds)
        val channels = decode<BackstageChannels>("""{"channels":[{"id":"C1","name":"team","isPrivate":false,"isMember":true,"memberCount":9}]}""")
        assertEquals("team", channels.channels[0].name)
        val people = decode<CalendarConnections>("""{"selfConnected":true,"members":[{"id":"u1","name":"Tom","isSelf":true,"isEmployee":false}]}""")
        assertTrue(people.members[0].isSelf)
        val work = decode<ClientTimeline>("""
        {"blocks":[{"id":"b1","clientId":"c1","clientName":"Halden","clientSlug":"halden","name":"Checkout","color":null,
                    "startDate":"2026-12-14T00:00:00.000Z","endDate":"2026-12-24T00:00:00.000Z","progress":40}],
         "milestones":[{"id":"m1","clientId":"c1","clientName":"Halden","clientSlug":"halden","name":"Beta","date":"2026-12-24T00:00:00.000Z","color":"rose"}]}
        """)
        assertTrue(work.blocks[0].covers(day("2026-12-24")))
        assertFalse(work.blocks[0].covers(day("2026-12-25")))
    }

    @Test fun `an event is on the days it touches, where Google's all-day end is the day after and midnight isn't tomorrow`() {
        val events = decode<TeamEvents>("""
        {"events":[
          {"id":"u1:a","userId":"u1","userName":"Tom","summary":"Conference","start":"2026-12-22","end":"2026-12-24","allDay":true,"meetLink":null,"outOfOffice":false},
          {"id":"u1:b","userId":"u1","userName":"Tom","summary":"Standup","start":"2026-12-22T09:30:00Z","end":"2026-12-22T09:45:00Z","allDay":false,"meetLink":"https://meet.google.com/x","outOfOffice":false},
          {"id":"u1:c","userId":"u1","userName":"Tom","summary":"Party","start":"2026-12-22T19:00:00Z","end":"2026-12-23T00:00:00Z","allDay":false,"meetLink":null,"outOfOffice":false}]}
        """).events
        val london = ZoneId.of("Europe/London")
        assertEquals(listOf(day("2026-12-22")), events[1].days(london))
        assertEquals(listOf(day("2026-12-22")), events[2].days(london))
        assertEquals(2, events[0].days().size)
        // An all-day event is on its own days wherever the phone is.
        assertEquals(listOf(day("2026-12-22"), day("2026-12-23")), events[0].days(ZoneId.of("America/Los_Angeles")))
    }

    @Test fun `a day that can't be read doesn't fail the list`() {
        val holiday = decode<BackstageHoliday>("""{"date":"soon","name":"Eid","type":"public","country":"PK"}""")
        assertEquals(BackstageDay.UNREADABLE, holiday.date)
    }
}

/** Backstage: what the app sends. */
class BackstageRequestTests {
    @Test fun `going back to the default allowance sends null, not nothing`() {
        assertEquals(JsonNull, body(BackstageApi.setLeaveAllowance("u1", null))["annualLeaveDays"])
        assertEquals(30, body(BackstageApi.setLeaveAllowance("u1", 30))["annualLeaveDays"]?.jsonPrimitive?.int)
        assertEquals("api/backstage/members/u1/allowance", BackstageApi.setLeaveAllowance("u1", 30).path)
        assertTrue(BackstageApi.leaveAllowance().query.isEmpty())
    }

    @Test fun `an absence leaves out what wasn't chosen`() {
        val sent = body(BackstageApi.markAbsence(AbsenceDraft(userId = "u1", kind = BackstageAbsence.Kind.WFH, date = day("2026-12-23"))))
        assertEquals(setOf("userId", "kind", "date"), sent.keys)
        assertEquals("WFH", sent.text("kind"))
        assertEquals("2026-12-23", sent.text("date"))
    }

    private val draft = LeaveDraft(
        type = LeaveType.ANNUAL, startDate = day("2026-12-28"), endDate = day("2026-12-28"), halfDayStart = false, halfDayEnd = false,
        reason = null, countsToAllowance = true,
    )

    @Test fun `someone's own leave names nobody, leave filed for someone names them, and a reason goes with a refusal`() {
        assertNull(body(BackstageApi.requestLeave(draft))["userId"])
        assertEquals("u9", body(BackstageApi.requestLeave(draft.copy(userId = "u9"))).text("userId"))
        assertEquals("Too close", body(BackstageApi.rejectLeave("l1", "Too close")).text("note"))
        assertTrue(body(BackstageApi.approveLeave("l1")).isEmpty())
        assertEquals("REIMBURSED", body(BackstageApi.reviewExpense("e1", ExpenseStatus.REIMBURSED)).text("status"))
    }

    @Test fun `a changed span goes up whole, and only what changed goes with it`() {
        assertTrue(LeavePatch.between(draft, draft).isEmpty)
        val longer = body(BackstageApi.editLeave("l1", LeavePatch.between(draft, draft.copy(endDate = day("2026-12-29")))))
        assertEquals(setOf("startDate", "endDate", "halfDayStart", "halfDayEnd"), longer.keys)
        val cleared = body(BackstageApi.editLeave("l1", LeavePatch.between(draft.copy(reason = "Skiing"), draft)))
        assertEquals(setOf("reason"), cleared.keys)
        assertEquals("", cleared.text("reason"))

        val expense = ExpenseDraft(42.8, "GBP", ExpenseCategory.TRAVEL, "GWR", day("2026-12-22"), null)
        assertTrue(ExpensePatch.between(expense, expense).isEmpty)
        val changed = body(BackstageApi.editExpense("e1", ExpensePatch.between(expense, expense.copy(amount = 50.0, vendor = null))))
        assertEquals(setOf("amount", "vendor"), changed.keys)
        assertEquals("", changed.text("vendor"))
    }

    @Test fun `queries, and an id that can't lead to another route`() {
        assertEquals(listOf("scope" to "team", "limit" to "100", "status" to "PENDING"), BackstageApi.leaveRequests("team", LeaveStatus.PENDING).query)
        assertEquals("a,b", BackstageApi.teamEvents(2026, 12, listOf("b", "a")).query.last().second)
        assertEquals("api/backstage/leave/a%2Fb%C3%A9", BackstageApi.leaveRequest("a/bé").path)
    }
}

/** Backstage: working out days. */
class BackstageDayTests {
    private val christmas = setOf(day("2026-12-25"), day("2026-12-28"))

    @Test fun `working days leave out weekends, days off and half days`() {
        fun count(from: String, to: String, start: Boolean = false, end: Boolean = false) =
            BackstageDay.workingDays(day(from), day(to), start, end, christmas)
        assertEquals(3.0, count("2026-12-24", "2026-12-30"), 0.0)
        assertEquals(2.0, count("2026-12-24", "2026-12-30", start = true, end = true), 0.0)
        assertEquals(0.5, count("2026-12-24", "2026-12-24", start = true, end = true), 0.0)
        assertEquals(1.0, count("2026-12-24", "2026-12-25", end = true), 0.0) // the half day is one already off
        assertEquals(0.0, count("2026-12-25", "2026-12-27", start = true), 0.0)
        assertEquals(0.0, count("2026-12-30", "2026-12-24"), 0.0)
        assertEquals(day("2026-12-29"), BackstageDay.nextWorkingDay(day("2026-12-24"), christmas))
    }

    @Test fun `days as people say them`() {
        assertEquals(listOf("0", "½", "3", "2½", "−1½"), listOf(0.0, 0.5, 3.0, 2.5, -1.5).map { it.daysText })
    }
}
