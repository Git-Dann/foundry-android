package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.model.BoardFilter
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.TaskDetail
import uk.co.gitwork.foundry.core.model.TaskDraft
import uk.co.gitwork.foundry.core.model.TaskFeedbackList
import uk.co.gitwork.foundry.core.model.TaskFlag
import uk.co.gitwork.foundry.core.model.TaskLabel
import uk.co.gitwork.foundry.core.model.TaskMentions
import uk.co.gitwork.foundry.core.model.TaskPatch
import uk.co.gitwork.foundry.core.model.TaskPerson
import uk.co.gitwork.foundry.core.model.TaskPriority
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.TaskUserRef
import uk.co.gitwork.foundry.core.model.TasksApi
import java.time.Instant

/**
 * What the phone sends when a client task is made, changed or moved, checked against the web's zod
 * schemas (`taskInputSchema`, `taskUpdateSchema`, `taskMoveSchema`).
 */
class TaskEditingTests {
    private val client = TaskClientRef("c1", "Harbour & Pine", "harbour-and-pine")
    private fun patch(patch: TaskPatch) = TasksApi.update("t", patch).sent

    @Test fun `a new task sends only what was filled in`() {
        val json = TasksApi.create(
            TaskDraft(
                "c1", "Fix login", status = TaskStatus.IN_REVIEW, priority = TaskPriority.HIGH, label = TaskLabel.UI_UX,
                assigneeIds = listOf("u1"), dueDate = "2026-12-24", estimateHours = 1.5,
            ),
        ).sent
        assertEquals(setOf("clientId", "title", "status", "priority", "label", "assigneeIds", "dueDate", "estimateHours"), json.keys)
        assertEquals("IN_REVIEW", json.text("status"))
        assertEquals("HIGH", json.text("priority"))
        assertEquals("UI_UX", json.text("label"))
        assertEquals("2026-12-24", json.text("dueDate"))
    }

    @Test fun `a change sends only that field and can clear one`() {
        assertEquals(setOf("title"), patch(TaskPatch(title = "New")).keys)
        val clear = FieldChange.clear
        val cleared = patch(TaskPatch(description = clear, dueDate = clear, blockedReason = clear, flag = clear))
        assertEquals(setOf("description", "dueDate", "blockedReason", "flag"), cleared.keys)
        assertTrue(cleared.values.all { it == JsonNull })
        assertEquals("Chase", patch(TaskPatch(flag = FieldChange(TaskPatch.Flag("Chase")))).getValue("flag").jsonObject.text("note"))
        // Flagged without a note is still a flag, not a clear.
        assertTrue(patch(TaskPatch(flag = FieldChange(TaskPatch.Flag())))["flag"] is JsonObject)
    }

    @Test fun `a move names the card it was dropped in front of`() {
        val json = TasksApi.move("t", TaskStatus.DOING, 2.5, boardColumnId = null, beforeId = "t2").sent
        assertEquals("t2", json.text("beforeId"))
        // Sent as null, which takes it out of a custom column.
        assertEquals(JsonNull, json["boardColumnId"])
        assertNull(TasksApi.move("t", TaskStatus.DOING, 1.0, boardColumnId = "col_qa000001").sent["beforeId"])
    }

    @Test fun `client feedback`() {
        val list = read<TaskFeedbackList>("""{"feedback":[{"id":"f","kind":"changes_requested","body":null,"authorName":"Helen","side":"client","createdAt":"2026-12-22T10:00:00.000Z","previous":{"title":"Old"}}]}""")
        assertTrue(list.feedback.first().isFromClient)
        // The server's schema is strict: these two keys and nothing else.
        assertEquals(setOf("kind", "body"), TasksApi.replyToClient("t", "Fixed").sent.keys)
    }

    @Test fun `paths and methods`() {
        assertEquals(HttpMethod.DELETE, TasksApi.delete("t1").method)
        assertEquals("api/tasks/t1", TasksApi.delete("t1").path)
        assertTrue("archived" to "true" in TasksApi.archived("c1").query)
        assertEquals("api/releases", TasksApi.releases("c1").path)
        assertEquals("api/feature-blocks", TasksApi.categories("c1").path)
    }

    @Test fun `reads the task's own route`() {
        val detail = read<TaskDetail>("""{"id":"t1","workspaceId":"w","client":{"id":"c1","name":"Harbour & Pine","slug":"harbour-and-pine"},"assignees":[],"createdBy":null,"featureBlock":{"id":"b1","name":"Checkout"},"release":{"id":"r1","version":"1.2","name":"Winter","displayVersion":"2.0"},"parentId":null,"title":"Fix login","description":"Notes","acceptanceCriteria":"Works","status":"DOING","boardColumnId":null,"priority":"LOW","label":"SUPPORT","orderKey":1,"dueDate":null,"startedAt":"2026-12-18T09:00:00.000Z","completedAt":null,"archivedAt":null,"blockedReason":"Need the logo","blockedAt":"2026-12-19T09:00:00.000Z","blockedResponse":"Sent","blockedResponseAt":null,"flag":{"at":"2026-12-19T09:00:00.000Z","by":{"id":"u1","name":"Priya","avatarUrl":null},"note":null},"commentCount":0,"subtaskCount":0,"subtaskDoneCount":0,"attachmentCount":1,"metadata":null,"itemType":"bug","estimateHours":2.5,"productCard":{"id":"p","title":"Planner","itemType":"feature"},"clientSignOff":"approved","createdAt":"2026-12-01T00:00:00.000Z","updatedAt":"2026-12-01T00:00:00.000Z","comments":[],"subtasks":[],"attachments":[{"id":"a1","taskId":"t1","mime":"image/png","filename":null,"createdAt":"2026-12-01T00:00:00.000Z","uploadedBy":null}]}""")
        val task = detail.task
        assertEquals("Checkout", task.featureBlock?.name)
        assertEquals("2.0", task.release?.number)
        assertEquals("Priya", task.flag?.by?.name)
        assertEquals("Sent", task.blockedResponse)
        assertEquals(2.5, task.estimateHours)
        assertEquals("Planner", task.productCard?.title)
        assertEquals(1, detail.attachments.size)
        val now = Instant.parse("2026-12-23T01:00:00Z")
        assertEquals(5, task.daysInProgress(now))
        assertTrue(task.isStuck(now))
    }

    @Test fun `a saved move keeps the subtask count the server leaves out`() {
        val before = ClientTask("t", client, "t", subtaskCount = 3, subtaskDoneCount = 2)
        val saved = ClientTask("t", client, "t", TaskStatus.DONE, subtaskCount = 3, subtaskDoneCount = 0)
        assertEquals(2, saved.keepingCounts(before).subtaskDoneCount)
        assertEquals(TaskStatus.DONE, saved.keepingCounts(before).status)
        // A move answers with the sign-off, so a cleared one stays cleared; an edit leaves it out.
        val approved = before.copy(clientSignOff = "approved")
        assertNull(saved.keepingCounts(approved).clientSignOff)
        assertEquals("approved", saved.keepingDetails(approved).clientSignOff)
    }

    @Test fun `offers the client's people, then admins, and keeps who is on it`() {
        val team = listOf(
            TaskPerson("a", "Zed", role = "ADMIN"),
            TaskPerson("b", "Bea", role = "DEVELOPER", assignedClientIds = listOf("c1")),
            TaskPerson("c", "Cal", role = "DEVELOPER", assignedClientIds = listOf("other")),
        )
        assertEquals(listOf("b", "a"), TaskPerson.assignable(team, "c1").map { it.id })
        assertEquals(listOf("gone", "b", "a"), TaskPerson.assignable(team, "c1", current = listOf(TaskUserRef("gone", "Gus"))).map { it.id })
    }

    @Test fun mentions() {
        assertEquals("Pri", TaskMentions.query("Hi @Pri"))
        assertEquals("", TaskMentions.query("Hi @"))
        assertNull(TaskMentions.query("me@example"))
        assertNull(TaskMentions.query("Hi @Tom Ellis can you"))
        assertEquals("Hi @Priya Shah ", TaskMentions.completing("Hi @Pri", "Priya Shah"))
        val people = listOf(TaskUserRef("1", "Tom"), TaskUserRef("2", "Tom Ellis"))
        assertEquals("@[Tom Ellis](2) and @[Tom](1)", TaskMentions.encode("@Tom Ellis and @Tom", people))
    }

    @Test fun filtering() {
        val task = ClientTask(
            "t", client, "Checkout fails", TaskStatus.DOING, listOf(TaskUserRef("u", "U")),
            priority = "HIGH", dueDate = "2026-12-20T00:00:00.000Z",
        )
        val late = BoardFilter(text = "CHECK", personId = "u", priority = TaskPriority.HIGH, overdue = true)
        assertTrue(late.matches(task, today = "2026-12-23"))
        assertFalse(late.matches(task, today = "2026-12-20"))
        val done = task.copy(status = TaskStatus.DONE)
        assertFalse(late.matches(done, today = "2026-12-23"))
        val flagged = BoardFilter(flagged = true)
        assertFalse(flagged.matches(done, today = "2026-12-23"))
        assertTrue(flagged.matches(done.copy(flag = TaskFlag("2026-12-19T09:00:00.000Z")), today = "2026-12-23"))
        assertTrue(flagged.isNarrowed)
        assertTrue(BoardFilter(text = "cafe").matches(task.copy(title = "The Café"), today = "2026-12-23"))
    }
}
