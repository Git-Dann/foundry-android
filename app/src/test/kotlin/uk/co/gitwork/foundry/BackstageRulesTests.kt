package uk.co.gitwork.foundry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import uk.co.gitwork.foundry.backstage.BackstageModel
import uk.co.gitwork.foundry.backstage.CalendarChoices
import uk.co.gitwork.foundry.backstage.CalendarMark
import uk.co.gitwork.foundry.backstage.CalendarMonth
import uk.co.gitwork.foundry.backstage.awayDetail
import uk.co.gitwork.foundry.backstage.calendarDays
import uk.co.gitwork.foundry.backstage.expenseTotals
import uk.co.gitwork.foundry.backstage.leaveSections
import uk.co.gitwork.foundry.backstage.leaveSummary
import uk.co.gitwork.foundry.backstage.sentence
import uk.co.gitwork.foundry.backstage.take
import uk.co.gitwork.foundry.core.model.BackstageAbsence
import uk.co.gitwork.foundry.core.model.BackstageExpense
import uk.co.gitwork.foundry.core.model.BackstageHoliday
import uk.co.gitwork.foundry.core.model.BackstageLeave
import uk.co.gitwork.foundry.core.model.BackstagePerson
import uk.co.gitwork.foundry.core.model.ClientTimeline
import uk.co.gitwork.foundry.core.model.ExpenseCategory
import uk.co.gitwork.foundry.core.model.ExpenseStatus
import uk.co.gitwork.foundry.core.model.LeaveStatus
import uk.co.gitwork.foundry.core.model.LeaveType
import uk.co.gitwork.foundry.core.model.TeamCalendarMonth
import uk.co.gitwork.foundry.core.model.TeamEvent
import java.time.LocalDate
import java.time.YearMonth

/** What Backstage works out for itself. */
class BackstageRulesTests {
    private val today = LocalDate.of(2026, 12, 24)
    private val ana = BackstagePerson("ana", "Ana")

    private fun leave(id: String, from: LocalDate, to: LocalDate = from) =
        BackstageLeave(id, ana, LeaveType.ANNUAL, from, to, halfDayStart = false, halfDayEnd = false, countsToAllowance = true, workingDays = 1.0, status = LeaveStatus.APPROVED, createdAt = "")

    private fun expense(amount: Double, currency: String = "GBP", status: ExpenseStatus = ExpenseStatus.SUBMITTED) =
        BackstageExpense("$amount$currency$status", ana, amount, currency, ExpenseCategory.MEALS, occurredOn = today, hasReceipt = false, status = status, createdAt = "")

    @Test fun `a fresh read drops only what it should have held`() {
        val held = mutableMapOf("mine" to "me", "gone" to "me", "theirs" to "them")
        held.take(listOf("mine", "new"), { it }) { it == "me" }
        assertEquals(setOf("mine", "new", "theirs"), held.keys)
    }

    @Test fun `leave under way counts as coming up, and the past goes by year`() {
        val sections = leaveSections(
            listOf(leave("old", LocalDate.of(2025, 5, 1)), leave("next", today.plusDays(9)), leave("now", today.minusDays(3), today), leave("spring", LocalDate.of(2026, 4, 1)), leave("summer", LocalDate.of(2026, 7, 1))), today,
        )
        assertEquals(listOf("Now and coming up", "2026", "2025"), sections.map { it.first })
        assertEquals(listOf(listOf("now", "next"), listOf("summer", "spring"), listOf("old")), sections.map { section -> section.second.map { it.id } })
    }

    @Test fun `currencies are never added together and rejected ones aren't owed`() {
        assertEquals("\u00A330.50 and US$12.00", expenseTotals(listOf(expense(10.5), expense(20.0), expense(12.0, "USD"), expense(99.0, status = ExpenseStatus.REJECTED))))
        assertEquals("\u00A30.00", expenseTotals(listOf(expense(99.0, status = ExpenseStatus.REJECTED))))
    }

    @Test fun `the leave form says what's left`() {
        assertEquals("3 days off work. Leaves 15\u00BD days.", leaveSummary(3.0, 15.5, isMine = true))
        assertEquals("\u00BD day off work.", leaveSummary(0.5, null, isMine = true))
        assertEquals("5 days off work. That\u2019s 2 more than they have left.", leaveSummary(5.0, -2.0, isMine = false))
        assertEquals("Those days are all weekends or bank holidays, so there\u2019s nothing to book.", leaveSummary(0.0, 4.0, isMine = true))
    }

    @Test fun `who's off says when they're back, and keeps a private kind private`() {
        fun away(first: LocalDate, last: LocalDate, type: LeaveType = LeaveType.OTHER, half: Boolean = false) = awayDetail(BackstageModel.Away("1", ana, type, first, last, half), today)
        assertEquals("Today, half day", away(today, today, half = true))
        assertEquals("Annual leave \u00B7 Back after Mon 28 Dec", away(today.minusDays(1), today.plusDays(4), LeaveType.ANNUAL))
        assertEquals("Fri 25 Dec", away(today.plusDays(1), today.plusDays(1)))
    }

    @Test fun `lists read as a sentence`() {
        assertEquals(listOf("", "one", "one and two", "one, two and three"), listOf(emptyList(), listOf("one"), listOf("one", "two"), listOf("one", "two", "three")).map { it.sentence() })
    }

    // The team calendar

    private val month = YearMonth.of(2026, 12)
    private val content = CalendarMonth(
        TeamCalendarMonth(2026, 12, listOf(listOf(TeamCalendarMonth.CalendarDay(
            today, listOf(BackstageHoliday(today, "A day", "bank", "GB"), BackstageHoliday(today, "Another", "public", "PT")),
            listOf(bar("me"), bar("ana")),
        ))), emptyList()),
        listOf(BackstageAbsence("x", "ana", "Ana", date = today, endDate = today.plusDays(1), kind = "ILL", coverUserId = "me", coverUserName = "Me", coverActive = true)),
        listOf(event("mine", "me"), event("hers", "ana")),
        ClientTimeline(
            listOf(ClientTimeline.Block("b", "c", "Client", "Build", LocalDate.of(2026, 10, 1), LocalDate.of(2027, 3, 1), 50.0)),
            listOf(ClientTimeline.Milestone("m", "c", "Client", "Launch", today)),
        ),
    )
    private fun bar(who: String) = TeamCalendarMonth.Bar("l-$who", who, who, LeaveType.OTHER, halfDayStart = false, halfDayEnd = false)
    private fun event(id: String, who: String) = TeamEvent(id, who, who, id, "2026-12-24T10:00:00Z", "2026-12-24T11:00:00Z", allDay = false, outOfOffice = false)
    private fun days(choices: CalendarChoices) = calendarDays(month, content, choices, "me", "GB")

    @Test fun `everyone's leave and holidays show, and nobody's meetings until they're chosen`() {
        val day = days(CalendarChoices()).getValue(today)
        assertEquals(listOf(2, 2, 1, 0, 0), listOf(day.leave.size, day.holidays.size, day.absences.size, day.events.size, day.work.size))
        assertEquals(listOf(CalendarMark.LEAVE, CalendarMark.OUT, CalendarMark.HOLIDAY), day.marks)
    }

    @Test fun `just you keeps your leave, your country, your meetings and what you're covering`() {
        val day = days(CalendarChoices(justMe = true, people = setOf("me", "ana"))).getValue(today)
        assertEquals(listOf("me"), day.leave.map { it.userId })
        assertEquals(listOf("GB"), day.holidays.map { it.country })
        assertEquals(listOf("mine"), day.events.map { it.id })
        assertEquals(1, day.absences.size)
    }

    @Test fun `client work stays inside the month and hides by client`() {
        val shown = days(CalendarChoices(showsWork = true))
        assertEquals(31, shown.count { it.value.work.isNotEmpty() })
        assertEquals(listOf(today), shown.filter { it.value.milestones.isNotEmpty() }.keys.toList())
        assertFalse(days(CalendarChoices(showsWork = true, hiddenClients = setOf("c"))).any { it.value.work.isNotEmpty() })
    }

    @Test fun `a hidden country's holidays go`() = assertEquals(listOf("PT"), days(CalendarChoices(hiddenCountries = setOf("GB"))).getValue(today).holidays.map { it.country })
}
