package uk.co.gitwork.foundry.mywork

import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.TimestampSerializer
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskStatus
import java.time.ZoneId

/**
 * Where in My work a person is looking. The rules for each come from the web's
 * `src/lib/my-work/views.ts`, so the phones, the web and the Mac always agree:
 *
 * - Unsorted: their items with no day and no list
 * - Today: items for today or earlier (an unfinished day rolls forward), plus their client tasks due
 *   by today or that they're on now
 * - Upcoming: everything with a day after today, grouped by day
 * - A list: that list's items, whatever their day
 */
@Serializable
sealed interface MyWorkPlace {
    @Serializable data object Unsorted : MyWorkPlace
    @Serializable data object Today : MyWorkPlace
    @Serializable data object Upcoming : MyWorkPlace
    @Serializable data class InList(val id: String) : MyWorkPlace

    val includesTasks: Boolean get() = this == Today || this == Upcoming
}

/** A row: one of the person's own items, or a client task assigned to them (shown, never stored). */
sealed interface MyWorkRow {
    val id: String
    val day: String?
    val time: String?
    val orderKey: Double

    data class Item(val item: MyWorkItem) : MyWorkRow {
        override val id: String get() = "i:${item.id}"
        override val day: String? get() = item.dueDate
        override val time: String? get() = item.dueTime
        override val orderKey: Double get() = item.orderKey
    }

    data class Task(val task: ClientTask) : MyWorkRow {
        override val id: String get() = "t:${task.id}"
        override val day: String? get() = task.dueDay
        override val time: String? get() = null
        override val orderKey: Double get() = task.orderKey
    }
}

data class MyWorkPlaceRows(val open: List<MyWorkRow>, val done: List<MyWorkRow>)

/** One day of Upcoming. */
data class MyWorkDayRows(val day: String, val rows: List<MyWorkRow>)

object MyWorkRules {
    /** Earliest day first, then timed before untimed, then by time, then the person's own order. */
    val order: Comparator<MyWorkRow> = compareBy({ it.day ?: "9999-99-99" }, { it.time == null }, { it.time.orEmpty() }, { it.orderKey })

    private fun contains(item: MyWorkItem, place: MyWorkPlace, today: String): Boolean = when (place) {
        MyWorkPlace.Unsorted -> item.dueDate == null && item.listId == null
        MyWorkPlace.Today -> item.dueDate != null && item.dueDate <= today
        MyWorkPlace.Upcoming -> item.dueDate != null && item.dueDate > today
        is MyWorkPlace.InList -> item.listId == place.id
    }

    private fun contains(task: ClientTask, place: MyWorkPlace, today: String): Boolean {
        if (task.status == TaskStatus.DONE || task.archivedAt != null) return false
        val day = task.dueDay
        return when (place) {
            MyWorkPlace.Today -> (day != null && day <= today) || task.status.isActive
            MyWorkPlace.Upcoming -> day != null && day > today && !task.status.isActive
            else -> false
        }
    }

    /** The person's own day, not UTC's: near midnight they differ. */
    private fun finishedOn(item: MyWorkItem, zone: ZoneId): String =
        item.completedAt?.let(TimestampSerializer::parse)?.let { CalendarDay.today(it, zone) }.orEmpty()

    fun rows(
        place: MyWorkPlace, items: List<MyWorkItem>, tasks: List<ClientTask>, today: String, includeTasks: Boolean = true, zone: ZoneId = ZoneId.systemDefault(),
    ): MyWorkPlaceRows {
        val (finished, open) = items.filter { contains(it, place, today) }.partition { it.isDone }
        // Done rows: in Today, only what was finished today, so yesterday's ticks don't linger.
        val done = finished
            .filter { place != MyWorkPlace.Today || finishedOn(it, zone) >= today || it.dueDate == today }
            .sortedByDescending { it.completedAt.orEmpty() }
        val theirs = if (includeTasks) tasks.filter { contains(it, place, today) } else emptyList()
        return MyWorkPlaceRows(
            open = (open.map { MyWorkRow.Item(it) } + theirs.map { MyWorkRow.Task(it) }).sortedWith(order),
            done = done.map { MyWorkRow.Item(it) },
        )
    }

    /** The open count beside each place. Client tasks count only in Today. */
    fun count(place: MyWorkPlace, items: List<MyWorkItem>, tasks: List<ClientTask>, today: String): Int =
        rows(place, items, tasks, today, includeTasks = place == MyWorkPlace.Today).open.size

    /** Upcoming's rows under the day they're for, in day order. */
    fun groupedByDay(rows: List<MyWorkRow>): List<MyWorkDayRows> =
        rows.groupBy { it.day.orEmpty() }.toSortedMap().map { (day, rows) -> MyWorkDayRows(day, rows) }

    /**
     * The calendar's rows for a span of days (inclusive), from every list: the person's items with a
     * day in the span (done ones too) and their open client tasks due in it.
     */
    fun calendarRows(items: List<MyWorkItem>, tasks: List<ClientTask>, from: String, to: String, includeTasks: Boolean = true): List<MyWorkRow> {
        fun inSpan(day: String?) = day != null && day in from..to
        val mine = items.filter { inSpan(it.dueDate) }.map { MyWorkRow.Item(it) }
        val theirs = if (includeTasks) tasks.filter { it.status != TaskStatus.DONE && it.archivedAt == null && inSpan(it.dueDay) } else emptyList()
        return (mine + theirs.map { MyWorkRow.Task(it) }).sortedWith(order)
    }
}
