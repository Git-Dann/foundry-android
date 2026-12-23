package uk.co.gitwork.foundry.mywork

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Calendar days as "YYYY-MM-DD", the form My work's server speaks: a day, not a moment, so nothing
 * drifts across a clock change. Only [today] reads the device's clock and time zone.
 */
object CalendarDay {
    fun parse(day: String): LocalDate? = runCatching { LocalDate.parse(day) }.getOrNull()

    /** "HH:MM", 24-hour. */
    fun parseTime(time: String): LocalTime? = runCatching { LocalTime.parse(time) }.getOrNull()

    /** The person's own calendar day. */
    fun today(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String = now.atZone(zone).toLocalDate().toString()

    fun adding(days: Int, day: String): String = parse(day)?.plusDays(days.toLong())?.toString() ?: day

    /** 0 = Sunday to 6 = Saturday. */
    fun weekday(day: String): Int = parse(day)?.let { it.dayOfWeek.value % 7 } ?: 0

    /** Monday of the week a day is in. */
    fun weekStart(day: String): String =
        parse(day)?.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))?.toString() ?: day

    /** The Monday-first weeks covering a month, as rows of seven days. */
    fun monthGrid(anyDay: String): List<List<String>> {
        val month = YearMonth.from(parse(anyDay) ?: return emptyList())
        val start = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return generateSequence(start) { it.plusWeeks(1) }.takeWhile { it <= month.atEndOfMonth() }
            .map { monday -> (0L..6L).map { monday.plusDays(it).toString() } }.toList()
    }

    /**
     * "Today", "Tomorrow", "Yesterday", a weekday within the week ahead, else "Wed 23 Dec" (with the
     * year when it isn't this year).
     */
    fun label(day: String, today: String = today(), locale: Locale = Locale.getDefault()): String {
        val date = parse(day) ?: return day
        return when {
            day == today -> "Today"
            day == adding(1, today) -> "Tomorrow"
            day == adding(-1, today) -> "Yesterday"
            else -> {
                val pattern = when {
                    day > today && day < adding(7, today) -> "EEEE"
                    day.take(4) == today.take(4) -> "EEE d MMM"
                    else -> "EEE d MMM yyyy"
                }
                DateTimeFormatter.ofPattern(pattern, locale).format(date)
            }
        }
    }

    /** "15:00" as "3pm", "09:30" as "9:30am", or left in the 24-hour form where the device uses it. */
    fun timeLabel(time: String, use24Hour: Boolean): String {
        val parsed = parseTime(time) ?: return time
        if (use24Hour) return time
        val hour = if (parsed.hour % 12 == 0) 12 else parsed.hour % 12
        val minutes = if (parsed.minute == 0) "" else ":%02d".format(Locale.ROOT, parsed.minute)
        return "$hour$minutes${if (parsed.hour < 12) "am" else "pm"}"
    }
}
