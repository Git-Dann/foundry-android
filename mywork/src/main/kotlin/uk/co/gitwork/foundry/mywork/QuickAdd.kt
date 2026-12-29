package uk.co.gitwork.foundry.mywork

import java.util.Locale

/**
 * My work's quick add, from the web's `src/lib/my-work/quick-add.ts`: one line of plain text in, a
 * title plus a day, a time and a list out. "Call Harry fri 3pm #Hiring" is "Call Harry", Friday,
 * 15:00, the Hiring list.
 *
 * Rule-based and on the device. No model reads what was typed (playbook, section 0).
 *
 * Understood anywhere in the line:
 * - today, tod, tomorrow, tmr, tmrw, next week (the coming Monday)
 * - mon to sun, monday to sunday (the next one; today if it is that day)
 * - 12 dec, dec 12, 12 december (this year, or next if it has passed)
 * - 3pm, 3:30pm, 15:00, at 9am (a time with no day means today)
 * - #List (one of your lists, by name, ignoring case and spaces)
 *
 * Anything not understood stays in the title.
 */
object QuickAdd {
    data class Result(val title: String, val dueDate: String? = null, val dueTime: String? = null, val listId: String? = null)

    private val days = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")
    private val months = listOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
    )
    /** The words that name a month, whole: matching the first three letters read "3 marketing" as 3 March. */
    private val monthWords: Map<String, Int> =
        months.flatMapIndexed { index, month -> listOf(month to index, month.take(3) to index) }.toMap() + ("sept" to 8)
    private val dayWords: Map<String, Int> =
        days.flatMapIndexed { index, day -> listOf(day to index, day.take(3) to index) }.toMap() +
            mapOf("tues" to 2, "weds" to 3, "thur" to 4, "thurs" to 4)

    private val space = Regex("[\\s\\p{Z}]+")
    private val number = Regex("[0-9]{1,2}")
    private val twelveHour = Regex("([0-9]{1,2})(?::([0-9]{2}))?(am|pm)")
    private val twentyFourHour = Regex("([01]?[0-9]|2[0-3]):([0-5][0-9])")

    /** 0 = January, or null when the word isn't a month. */
    private fun month(word: String): Int? = monthWords[word.lowercase()]

    /** A real day this year, or next year if it has passed; null for 31 Feb and friends. */
    private fun date(day: Int, month: Int, today: String): String? {
        val year = CalendarDay.parse(today)?.year ?: return null
        // Next year's must be real too: 29 Feb may not be.
        fun real(year: Int) = "%04d-%02d-%02d".format(Locale.ROOT, year, month + 1, day).takeIf { CalendarDay.parse(it) != null }
        val candidate = real(year) ?: return null
        return if (candidate < today) real(year + 1) else candidate
    }

    /** "3pm" is "15:00", "3:30pm" is "15:30", "15:00" is itself; null if it isn't a time. */
    fun parseTime(token: String): String? {
        val text = token.lowercase()
        fun time(hours: Int, minutes: Int) = "%02d:%02d".format(Locale.ROOT, hours, minutes)
        twelveHour.matchEntire(text)?.let { match ->
            val (h, m, half) = match.destructured
            val hours = h.toInt()
            val minutes = m.ifEmpty { "0" }.toInt()
            if (hours !in 1..12 || minutes > 59) return null
            return time(hours % 12 + if (half == "pm") 12 else 0, minutes)
        }
        return twentyFourHour.matchEntire(text)?.destructured?.let { (h, m) -> time(h.toInt(), m.toInt()) }
    }

    private fun squash(name: String) = name.lowercase().replace(space, "")

    fun parse(text: String, today: String, lists: List<MyWorkList> = emptyList()): Result {
        val words = text.split(space).filter { it.isNotEmpty() }
        val keep = BooleanArray(words.size) { true }
        var dueDate: String? = null
        var dueTime: String? = null
        var listId: String? = null

        /** Drops the small word before a day or a time: "on fri", "at 3pm". */
        fun dropBefore(i: Int, word: String) {
            if (i > 0 && words[i - 1].lowercase() == word) keep[i - 1] = false
        }

        for (i in words.indices) {
            if (!keep[i]) continue
            val word = words[i]
            val lower = word.lowercase()
            val next = words.getOrNull(i + 1)

            if (word.startsWith("#") && word.length > 1 && listId == null) {
                lists.firstOrNull { squash(it.name) == squash(word.drop(1)) }?.let {
                    listId = it.id
                    keep[i] = false
                }
                continue
            }

            if (dueDate == null) {
                val weekday = dayWords[lower]
                if (lower == "today" || lower == "tod") {
                    dueDate = today
                } else if (lower == "tomorrow" || lower == "tmr" || lower == "tmrw") {
                    dueDate = CalendarDay.adding(1, today)
                } else if (lower == "next" && next?.lowercase() == "week") {
                    val ahead = (8 - CalendarDay.weekday(today)) % 7
                    dueDate = CalendarDay.adding(if (ahead == 0) 7 else ahead, today)
                    keep[i + 1] = false
                } else if (weekday != null) {
                    dueDate = CalendarDay.adding((weekday - CalendarDay.weekday(today) + 7) % 7, today)
                    dropBefore(i, "on")
                } else if (next != null) {
                    // "12 dec", "12 december" or "dec 12"
                    val (day, name) = if (number.matches(word)) word to next else next to word
                    val month = month(name)
                    if (month != null && number.matches(day)) dueDate = date(day.toInt(), month, today)
                    if (dueDate != null) keep[i + 1] = false
                }
                if (dueDate != null) {
                    keep[i] = false
                    continue
                }
            }

            if (dueTime == null) {
                parseTime(lower)?.let {
                    dueTime = it
                    keep[i] = false
                    dropBefore(i, "at")
                }
            }
        }

        if (dueTime != null && dueDate == null) dueDate = today
        val title = words.filterIndexed { i, _ -> keep[i] }.joinToString(" ")
        // Never lose what was typed: if every word was a date or a list, they stay as the title.
        return Result(title.ifEmpty { text.trim() }, dueDate, dueTime, listId)
    }
}
