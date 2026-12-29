package uk.co.gitwork.foundry.core.model

import uk.co.gitwork.foundry.core.text.Dates
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Home's opening line: what matters now, in a sentence or two, worked out from what's already on the
 * page. No AI: it only says what Foundry said, and never "all clear" unless everything it would
 * mention was read.
 */
object HomeBrief {
    data class Meeting(val title: String, val start: Instant, val end: Instant)

    /** [isComplete]: every source behind this was read and none is failing. */
    fun text(now: Instant, needsYou: NeedsYou?, tasks: TaskAttention?, meetings: List<Meeting>, isComplete: Boolean, zone: ZoneId = ZoneId.systemDefault()): String? {
        val open = needsYou?.open.orEmpty()
        val urgent = open.filter { it.severity == NeedsYouItem.Severity.CRITICAL }
        val lines = buildList {
            if (urgent.size == 1) add(sentence(urgent[0].title + urgent[0].clientName?.let { " for $it" }.orEmpty()))
            else if (urgent.size > 1) add("${urgent.size} urgent things need you.")

            next(meetings, now)?.let { meeting ->
                if (meeting.start <= now) add("${meeting.title} is on until ${Dates.time(meeting.end, zone)}.")
                else {
                    val minutes = (Duration.between(now, meeting.start).seconds + 59) / 60
                    add("${meeting.title} starts in $minutes ${if (minutes == 1L) "minute" else "minutes"}.")
                }
            }

            val overdue = tasks?.overdueCount ?: 0
            if (overdue > 0) add(if (overdue == 1) "One of your tasks is overdue." else "$overdue of your tasks are overdue.")
        }
        return when {
            lines.isNotEmpty() -> lines.take(2).joinToString(" ")
            !isComplete -> null
            open.isNotEmpty() -> "Nothing urgent. ${open.size} ${if (open.size == 1) "thing" else "things"} can wait."
            else -> "Nothing needs you right now."
        }
    }

    /** One under way, else the first to start in the next hour. */
    internal fun next(meetings: List<Meeting>, now: Instant): Meeting? {
        val sorted = meetings.sortedBy { it.start }
        return sorted.firstOrNull { it.start <= now && it.end > now }
            ?: sorted.firstOrNull { it.start > now && Duration.between(now, it.start) <= Duration.ofHours(1) }
    }

    private fun sentence(text: String) = if (text.lastOrNull() in listOf('.', '!', '?')) text else "$text."
}
