package uk.co.gitwork.foundry.core.text

import kotlin.math.abs
import java.time.LocalTime
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Dates as people say them, in British English. */
object Dates {
    private fun format(pattern: String) = DateTimeFormatter.ofPattern(pattern, Locale.UK)
    private val dayMonth = format("d MMM")
    private val dayMonthYear = format("d MMM yyyy")
    private val weekday = format("EEEE")
    private val weekdayDay = format("EEE d MMM")
    private val fullDay = format("EEEE d MMMM")
    private val fullDayYear = format("EEEE d MMMM yyyy")
    private val weekdayDayYear = format("EEE d MMM yyyy")
    private val clock = format("HH:mm")
    private val twelveHour = format("h:mma")

    /** The phone's own setting, which the app keeps up to date. */
    @Volatile var is24Hour: Boolean = true
    private val monthYear = format("MMMM yyyy")

    /** Today, Tomorrow, Yesterday, the weekday within a week ahead, else 12 Nov (with the year when it's a way off). */
    fun day(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (ChronoUnit.DAYS.between(today, date)) {
        0L -> "Today"
        1L -> "Tomorrow"
        -1L -> "Yesterday"
        in 2L..6L -> date.format(weekday)
        else -> short(date, today)
    }

    /** Next month needs no year, even when that's January; a date half a year off or more in another one does. */
    private fun needsYear(date: LocalDate, today: LocalDate) =
        date.year != today.year && abs(ChronoUnit.DAYS.between(today, date)) > 180

    fun short(date: LocalDate, today: LocalDate = LocalDate.now()): String =
        date.format(if (needsYear(date, today)) dayMonthYear else dayMonth)

    /** Thu 24 Dec */
    fun weekdayDay(date: LocalDate, today: LocalDate = LocalDate.now()): String =
        date.format(if (needsYear(date, today)) weekdayDayYear else weekdayDay)

    /** Thursday 24 December */
    fun full(date: LocalDate, today: LocalDate = LocalDate.now()): String = date.format(if (needsYear(date, today)) fullDayYear else fullDay)

    /** December 2026 */
    fun month(date: LocalDate): String = date.format(monthYear)

    /** 14:05, or 2:05pm on a phone set to the 12-hour clock. */
    fun time(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String = time(at.atZone(zone).toLocalTime())
    fun time(at: LocalTime): String = if (is24Hour) at.format(clock) else at.format(twelveHour).lowercase(Locale.UK).replace(":00", "")

    /** Today at 14:05, 12 Nov at 09:00 */
    fun dayAndTime(at: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String =
        "${day(at.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())} at ${time(at, zone)}"

    /** How long ago: "Just now", "5 min ago", "3 hr ago", then the day. */
    fun ago(at: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val gap = Duration.between(at, now)
        return when {
            gap.toMinutes() < 1 -> "Just now"
            gap.toMinutes() < 60 -> "${gap.toMinutes()} min ago"
            gap.toHours() < 12 -> "${gap.toHours()} hr ago"
            else -> day(at.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())
        }
    }

    /** 12–16 Nov, 28 Nov – 2 Dec, or one day. */
    fun range(from: LocalDate, to: LocalDate, today: LocalDate = LocalDate.now()): String = when {
        from == to -> short(from, today)
        from.month == to.month && from.year == to.year -> "${from.dayOfMonth}–${short(to, today)}"
        else -> "${short(from, today)} – ${short(to, today)}"
    }
}
