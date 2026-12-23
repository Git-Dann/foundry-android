package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.co.gitwork.foundry.core.model.BoardColumn
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskBoard
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.TaskDetail
import uk.co.gitwork.foundry.core.model.TaskStatus

/** Task board lanes (web board-columns.ts). */
class TaskBoardTests {
    private val client = TaskClientRef("c1", "Bright Harbour", "bright-harbour")
    private val columns = listOf(
        BoardColumn("col_qa000001", "QA", TaskStatus.IN_REVIEW),
        BoardColumn("col_ready001", "Ready", TaskStatus.TODO, isDefault = true),
    )

    @Test fun `statuses in order, each followed by its lanes`() {
        assertEquals(listOf("Backlog", "Ready", "Doing", "In review", "QA", "Done"), TaskBoard.lanes(columns).map { it.label })
        assertEquals(listOf("BACKLOG", "TODO", "DOING", "IN_REVIEW", "DONE"), TaskBoard.lanes(emptyList()).map { it.id })
    }

    @Test fun `a task falls back when its column is gone or wrong`() {
        val task = ClientTask("t", client, "t", TaskStatus.IN_REVIEW, boardColumnId = "col_qa000001")
        assertEquals("col_qa000001", TaskBoard.laneId(task, columns))
        assertEquals("DOING", TaskBoard.laneId(task.copy(status = TaskStatus.DOING), columns))
        assertEquals("col_ready001", TaskBoard.laneId(task.copy(status = TaskStatus.TODO, boardColumnId = null), columns))
    }

    @Test fun `drop placement is the midpoint`() {
        val lane = listOf(1.0, 2.0, 4.0).mapIndexed { i, key -> ClientTask("t$i", client, "", orderKey = key) }
        fun place(id: String, before: String?, tasks: List<ClientTask> = lane) = TaskBoard.placement(id, tasks, before)
        assertEquals(3.0, place("x", before = "t2"), 0.0)
        assertEquals(1.0 - 1024, place("x", before = "t0"), 0.0)
        assertEquals(4.0 + 1024, place("x", before = null), 0.0)
        // Moving a card within its own lane ignores its own old place.
        assertEquals(2.5, place("t1", before = "t2"), 0.0)
        assertEquals(1024.0, place("x", before = null, tasks = emptyList()), 0.0)
    }

    @Test fun `decodes the list shape tolerantly`() {
        val task = read<List<ClientTask>>("""[{"id":"t1","workspaceId":"w","client":{"id":"c1","name":"Bright Harbour","slug":"bright-harbour"},"assignees":[{"id":"u","name":"Dan","avatarUrl":null}],"createdBy":null,"featureBlock":null,"release":{"id":"r","version":"1.2","name":null,"displayVersion":"v1.2"},"parentId":null,"title":"Fix login","description":null,"acceptanceCriteria":null,"status":"UI_DONE","boardColumnId":null,"priority":"HIGH","label":"FRONTEND","orderKey":10.5,"dueDate":"2026-12-12T00:00:00.000Z","startedAt":null,"completedAt":null,"archivedAt":null,"blockedReason":null,"blockedAt":null,"blockedResponse":null,"blockedResponseAt":null,"flag":null,"commentCount":2,"subtaskCount":1,"subtaskDoneCount":0,"attachmentCount":0,"metadata":null,"scribeSource":null,"itemType":"weird","tier":null,"area":null,"estimateHours":null,"externalRef":null,"boardList":null,"projectId":null,"productCard":null,"cardProgress":null,"clientSignOff":null,"createdAt":"2026-12-01T00:00:00.000Z","updatedAt":"2026-12-01T00:00:00.000Z"}]""").first()
        assertEquals(TaskStatus.IN_REVIEW, task.status)
        assertEquals("2026-12-12", task.dueDay)
        assertEquals("v1.2", task.release?.displayVersion)
    }

    @Test fun `detail carries comments and subtasks with raw metadata`() {
        val detail = read<TaskDetail>("""{"id":"t1","client":{"id":"c1","name":"B","slug":"b"},"assignees":[],"title":"T","status":"TODO","orderKey":1,"comments":[{"id":"m","taskId":"t1","author":null,"body":"Thanks @[Zoë](u2)!","mentions":["u2"],"createdAt":"2026-12-01T00:00:00.000Z"}],"subtasks":[{"id":"s","client":{"id":"c1","name":"B","slug":"b"},"assignees":[],"title":"S","status":"DONE","orderKey":1,"metadata":{"x":1}}],"attachments":null}""")
        assertEquals("Thanks @Zoë!", detail.comments.first().displayBody)
        assertEquals(TaskStatus.DONE, detail.subtasks.first().status)
        assertEquals(0, detail.attachments.size)
    }
}
