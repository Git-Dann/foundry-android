package uk.co.gitwork.foundry.mywork

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.TaskStatus

private const val TODAY = "2026-12-10"

/** My work places (web views.ts). */
class MyWorkRulesTests {
    private val client = TaskClientRef("c1", "Bright Harbour", "bright-harbour")

    private fun item(id: String, due: String? = null, time: String? = null, list: String? = null, completed: String? = null) =
        MyWorkItem(id, id, listId = list, dueDate = due, dueTime = time, status = if (completed == null) MyWorkStatus.TODO else MyWorkStatus.DONE, completedAt = completed)

    private val items = listOf(
        item("unsorted"),
        item("listed", list = "l1"),
        item("overdue", due = "2026-12-08"),
        item("today-3pm", due = TODAY, time = "15:00"),
        item("today-9am", due = TODAY, time = "09:00"),
        item("today-untimed", due = TODAY),
        item("later", due = "2026-12-14", list = "l1"),
        item("done-today", due = "2026-12-09", completed = "2026-12-10T08:00:00.000Z"),
        item("done-yesterday", due = "2026-12-09", completed = "2026-12-09T08:00:00.000Z"),
    )
    private val tasks = listOf(
        ClientTask("t-due", client, "Due", TaskStatus.TODO, orderKey = 5.0, dueDate = "2026-12-10T00:00:00.000Z"),
        ClientTask("t-doing", client, "Doing", TaskStatus.DOING, dueDate = "2026-12-20T00:00:00.000Z"),
        ClientTask("t-later", client, "Later", TaskStatus.TODO, dueDate = "2026-12-20T00:00:00.000Z"),
        ClientTask("t-done", client, "Done", TaskStatus.DONE, dueDate = "2026-12-10T00:00:00.000Z"),
    )

    private fun rows(place: MyWorkPlace) = MyWorkRules.rows(place, items, tasks, TODAY)

    @Test fun `unsorted is no day and no list`() {
        assertEquals(listOf("i:unsorted"), rows(MyWorkPlace.Unsorted).open.map { it.id })
    }

    @Test fun `today rolls overdue forward and orders timed first`() {
        val rows = rows(MyWorkPlace.Today)
        assertEquals(listOf("i:overdue", "i:today-9am", "i:today-3pm", "i:today-untimed", "t:t-due", "t:t-doing"), rows.open.map { it.id })
        // Only what was finished today lingers.
        assertEquals(listOf("i:done-today"), rows.done.map { it.id })
    }

    @Test fun `finished today is by the person's own day, not UTC's`() {
        // Half past midnight on the 10th in London is 7.30pm on the 9th in New York.
        val late = listOf(item("late", due = "2026-12-01", completed = "2026-12-10T00:30:00.000Z"))
        fun done(zone: String, today: String) =
            MyWorkRules.rows(MyWorkPlace.Today, late, emptyList(), today, zone = ZoneId.of(zone)).done.size
        assertEquals(1, done("Europe/London", "2026-12-10"))
        assertEquals(0, done("America/New_York", "2026-12-10"))
        assertEquals(1, done("America/New_York", "2026-12-09"))
        // Early on the 11th in Karachi is still the 10th in UTC.
        val early = listOf(item("early", due = "2026-12-01", completed = "2026-12-10T20:30:00.000Z"))
        assertEquals(1, MyWorkRules.rows(MyWorkPlace.Today, early, emptyList(), "2026-12-11", zone = ZoneId.of("Asia/Karachi")).done.size)
    }

    @Test fun `an active task shows in Today, not Upcoming`() {
        val upcoming = rows(MyWorkPlace.Upcoming).open
        assertEquals(listOf("i:later", "t:t-later"), upcoming.map { it.id })
        assertEquals(listOf("2026-12-14", "2026-12-20"), MyWorkRules.groupedByDay(upcoming).map { it.day })
    }

    @Test fun `a list is its items, whatever the day`() {
        assertEquals(listOf("i:later", "i:listed"), rows(MyWorkPlace.InList("l1")).open.map { it.id })
    }

    @Test fun `tasks count only in Today`() {
        assertEquals(6, MyWorkRules.count(MyWorkPlace.Today, items, tasks, TODAY))
        assertEquals(1, MyWorkRules.count(MyWorkPlace.Upcoming, items, tasks, TODAY))
    }

    @Test fun `the calendar shows every list's days, done ones too`() {
        val rows = MyWorkRules.calendarRows(items, tasks, from = "2026-12-09", to = "2026-12-14")
        assertEquals(
            listOf("i:done-today", "i:done-yesterday", "i:today-9am", "i:today-3pm", "i:today-untimed", "t:t-due", "i:later"),
            rows.map { it.id },
        )
    }

    @Test fun `a place survives being saved with the screen`() {
        val place: MyWorkPlace = MyWorkPlace.InList("l1")
        assertEquals(place, FoundryJson.decodeFromString<MyWorkPlace>(FoundryJson.encodeToString(place)))
    }
}

class MyWorkPatchTests {
    @Test fun `left out is not sent and cleared is null`() {
        val body = MyWorkPatch(dueDate = FieldChange.clear, status = MyWorkStatus.DONE).toJson()
        assertEquals(setOf("dueDate", "status"), body.keys)
        assertEquals(JsonNull, body["dueDate"])
        assertEquals(JsonPrimitive("DONE"), body["status"])
    }

    @Test fun `repeat uses the server's key`() {
        assertEquals(JsonPrimitive("WEEKLY"), MyWorkPatch(repeats = FieldChange(MyWorkRepeat.WEEKLY)).toJson()["repeat"])
    }

    @Test fun `clearing the day clears time and repeat`() {
        val item = MyWorkItem("a", "a", dueDate = TODAY, dueTime = "09:00", repeats = MyWorkRepeat.DAILY)
        val changed = MyWorkPatch(dueDate = FieldChange.clear).applied(item)
        assertNull(changed.dueDate)
        assertNull(changed.dueTime)
        assertNull(changed.repeats)
    }

    @Test fun `decodes the server's item`() {
        val snapshot = FoundryJson.decodeFromString<MyWorkSnapshot>("""{"items":[{"id":"x","title":"Call","note":null,"listId":null,"dueDate":"2026-12-10","dueTime":"15:00","repeat":"WEEKDAYS","status":"TODO","orderKey":1765370000000.5,"completedAt":null,"source":"SLACK","createdAt":"2026-12-10T09:00:00.000Z"}],"lists":[{"id":"l","name":"Hiring","orderKey":1}]}""")
        assertEquals(MyWorkRepeat.WEEKDAYS, snapshot.items.first().repeats)
        assertEquals("Hiring", snapshot.lists.first().name)
    }
}
