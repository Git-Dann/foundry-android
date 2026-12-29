package uk.co.gitwork.foundry.mywork

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

// Thursday.
private const val TODAY = "2026-12-10"

/**
 * The web's own cases (src/lib/my-work/__tests__/quick-add.test.ts), one for one, so the phone and
 * the web read the same line the same way.
 */
class QuickAddTests {
    private val lists = listOf(MyWorkList("l-hiring", "Hiring"), MyWorkList("l-bright", "Bright Harbour"))
    private fun q(text: String) = QuickAdd.parse(text, TODAY, lists)

    @Test fun `knows today is a Thursday`() {
        assertEquals(4, CalendarDay.weekday(TODAY))
        assertEquals("2027-01-01", CalendarDay.adding(22, TODAY))
    }

    @Test fun `reads day, time and list`() {
        assertEquals(QuickAdd.Result("Call Harry", "2026-12-11", "15:00", "l-hiring"), q("Call Harry fri 3pm #Hiring"))
    }

    @Test fun `leaves plain text alone`() {
        assertEquals(QuickAdd.Result("Book the dentist"), q("Book the dentist"))
    }

    @Test fun `reads today and tomorrow`() {
        assertEquals(TODAY, q("Expenses today").dueDate)
        assertEquals(TODAY, q("Expenses tod").dueDate)
        assertEquals("2026-12-11", q("Expenses tomorrow").dueDate)
        assertEquals("Expenses", q("Expenses tmrw").title)
    }

    @Test fun `a weekday is the next one, and today's is today`() {
        assertEquals(TODAY, q("Standup thu").dueDate)
        assertEquals(TODAY, q("Standup thursday").dueDate)
        assertEquals("2026-12-14", q("Standup mon").dueDate)
        assertEquals("2026-12-16", q("Standup on wed").dueDate)
        assertEquals("Standup", q("Standup on wed").title)
    }

    @Test fun `next week is the coming Monday`() {
        assertEquals("2026-12-14", q("Plan Q1 next week").dueDate)
        assertEquals("Plan Q1", q("Plan Q1 next week").title)
    }

    @Test fun `day and month either way round, rolling into next year`() {
        assertEquals("2026-12-12", q("Renew domain 12 dec").dueDate)
        assertEquals("2026-12-12", q("Renew domain dec 12").dueDate)
        assertEquals("2027-03-03", q("Renew domain 3 march").dueDate)
        assertEquals("2027-12-01", q("Renew domain 1 dec").dueDate)
    }

    @Test fun `a month is a whole word, not the start of another`() {
        for (line in listOf("Send 3 marketing emails", "Plan 2 decks", "Book 4 seats", "Buy 2 marbles", "Order 10 junction boxes")) {
            assertEquals(QuickAdd.Result(line), q(line))
        }
        for (line in listOf("Renew 5 sep", "Renew 5 sept", "Renew september 5")) assertEquals("2027-09-05", q(line).dueDate)
    }

    @Test fun `29 February only when next year has one`() {
        assertNull(QuickAdd.parse("Party 29 feb", "2028-03-01").dueDate)
        assertEquals("Party 29 feb", QuickAdd.parse("Party 29 feb", "2028-03-01").title)
        assertEquals("2028-02-29", QuickAdd.parse("Party 29 feb", "2028-01-10").dueDate)
    }

    @Test fun `does not invent an impossible date`() {
        assertNull(q("Pay 31 feb").dueDate)
        assertEquals("Pay 31 feb", q("Pay 31 feb").title)
    }

    @Test fun `reads times, and a time alone means today`() {
        assertEquals("15:00", QuickAdd.parseTime("3pm"))
        assertEquals("00:00", QuickAdd.parseTime("12am"))
        assertEquals("12:00", QuickAdd.parseTime("12pm"))
        assertEquals("09:30", QuickAdd.parseTime("9:30am"))
        assertEquals("15:00", QuickAdd.parseTime("15:00"))
        assertNull(QuickAdd.parseTime("25:00"))
        assertNull(QuickAdd.parseTime("13pm"))
        assertEquals(QuickAdd.Result("Interview", TODAY, "11:00"), q("Interview at 11am"))
    }

    @Test fun `matches a list ignoring case and spaces`() {
        assertEquals("l-bright", q("Course data #brightharbour").listId)
        assertEquals("l-hiring", q("Course data #HIRING").listId)
        assertEquals(QuickAdd.Result("Fix #42 crash"), q("Fix #42 crash"))
    }

    @Test fun `never loses what was typed`() {
        assertEquals("tomorrow", q("tomorrow").title)
        assertEquals("2026-12-11", q("tomorrow").dueDate)
    }

    @Test fun `tolerates extra spaces`() {
        assertEquals(QuickAdd.Result("Call Harry", "2026-12-11"), q("  Call   Harry   fri "))
    }
}

/** My work repeats. */
class RepeatTests {
    private fun next(after: String, repeats: MyWorkRepeat, today: String) = MyWorkRepeatRule.nextOccurrence(after, repeats, today)

    @Test fun `daily comes back the day after today`() {
        // Due Monday 7th, ticked off Thursday 10th: back on Friday, not three overdue copies.
        assertEquals("2026-12-11", next("2026-12-07", MyWorkRepeat.DAILY, TODAY))
    }

    @Test fun `weekdays skip the weekend`() {
        assertEquals("2026-12-14", next("2026-12-11", MyWorkRepeat.WEEKDAYS, "2026-12-11"))
    }

    @Test fun `weekly and monthly`() {
        assertEquals("2026-12-17", next(TODAY, MyWorkRepeat.WEEKLY, TODAY))
        assertEquals("2027-02-28", next("2027-01-31", MyWorkRepeat.MONTHLY, "2027-01-31"))
        assertEquals("2027-03-31", next("2027-01-31", MyWorkRepeat.MONTHLY, "2027-03-01"))
        assertEquals("2027-01-15", next("2026-12-15", MyWorkRepeat.MONTHLY, TODAY))
    }
}

/** Calendar days. */
class CalendarDayTests {
    @Test fun `the month grid starts on Monday`() {
        val grid = CalendarDay.monthGrid(TODAY)
        assertEquals("2026-11-30", grid.first().first())
        assertEquals("2027-01-03", grid.last().last())
        assertTrue(grid.all { it.size == 7 })
    }

    @Test fun `the week starts on Monday`() {
        assertEquals("2026-12-07", CalendarDay.weekStart(TODAY))
        assertEquals("2026-12-07", CalendarDay.weekStart("2026-12-13"))
    }

    @Test fun `days and times in words`() {
        fun label(day: String) = CalendarDay.label(day, TODAY, Locale.UK)
        assertEquals(listOf("Yesterday", "Today", "Tomorrow", "Monday"), listOf("2026-12-09", TODAY, "2026-12-11", "2026-12-14").map(::label))
        assertEquals(listOf("Thu 17 Dec", "Tue 5 Jan 2027"), listOf("2026-12-17", "2027-01-05").map(::label))
        assertEquals(listOf("3pm", "9:30am", "12am"), listOf("15:00", "09:30", "00:00").map { CalendarDay.timeLabel(it, use24Hour = false) })
        assertEquals("15:00", CalendarDay.timeLabel("15:00", use24Hour = true))
    }
}
