package uk.co.gitwork.foundry.mywork

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Repeating to-dos, from the web's `src/lib/my-work/repeat.ts`. The server makes the next one when a
 * repeating item is ticked off; the phone uses this to say when it will come back.
 *
 * The next day is the first in the pattern after BOTH the day it was due and today: a daily to-do due
 * Monday and ticked off on Thursday comes back on Friday, not as three overdue copies.
 */
object MyWorkRepeatRule {
    fun nextOccurrence(after: String, repeats: MyWorkRepeat, today: String): String {
        val floor = maxOf(after, today)
        val due = CalendarDay.parse(after) ?: return CalendarDay.adding(1, floor)
        return steps(due, repeats).take(2000).map { it.toString() }.firstOrNull { it > floor } ?: CalendarDay.adding(1, floor)
    }

    private fun steps(due: LocalDate, repeats: MyWorkRepeat): Sequence<LocalDate> = when (repeats) {
        MyWorkRepeat.DAILY -> generateSequence(due.plusDays(1)) { it.plusDays(1) }
        MyWorkRepeat.WEEKDAYS -> generateSequence(due.plusDays(1)) { it.plusDays(1) }
            .filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }
        MyWorkRepeat.WEEKLY -> generateSequence(due.plusWeeks(1)) { it.plusWeeks(1) }
        // Always counted from the first day, so the 31st becomes a short month's last day and then the 31st again.
        MyWorkRepeat.MONTHLY -> generateSequence(1L) { it + 1 }.map { due.plusMonths(it) }
    }
}
