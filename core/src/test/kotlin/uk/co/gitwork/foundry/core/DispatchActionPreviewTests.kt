package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.DispatchActionCard
import uk.co.gitwork.foundry.core.model.DispatchActionEdits
import uk.co.gitwork.foundry.core.model.DispatchActionPreview
import uk.co.gitwork.foundry.core.model.DispatchActionPreview.Assignee
import uk.co.gitwork.foundry.core.model.DispatchActionPreview.Style
import uk.co.gitwork.foundry.core.model.DispatchActionPreview.Warning
import uk.co.gitwork.foundry.core.model.DispatchApi
import java.time.LocalDate
import java.util.Locale

/** A proposed Dispatch action reads as a preview. */
class DispatchActionPreviewTests {
    private val today = LocalDate.of(2026, 12, 22)
    private fun preview(kind: String, title: String, vararg lines: String) =
        DispatchActionPreview.of(DispatchActionCard("a", kind, title, lines.toList()), today, Locale.UK)

    @Test fun `one new task - its owner and due date come out of the line, and the button says what it does`() {
        val preview = preview("create_tasks", "Create 1 task on Northwind", "Ask for sandbox keys · you (suggested: Sam) · due 2027-01-05")
        assertEquals(Style.CREATE, preview.style)
        assertEquals("New task", preview.kind)
        val item = preview.items.single()
        assertEquals("Ask for sandbox keys", item.title)
        assertEquals(Assignee.YOU, item.assignee)
        assertEquals("Sam", item.suggested)
        assertEquals("You, Sam suggested", item.owner)
        assertEquals("Tue 5 Jan 2027", item.due)
        assertEquals(LocalDate.of(2027, 1, 5), item.dueDate)
        assertEquals("Create task", preview.confirmTitle)
        assertFalse(preview.isDestructive)
    }

    @Test fun `several tasks, some unassigned with no date`() {
        val preview = preview("create_tasks", "Create 2 tasks on Northwind", "Fix login · unassigned", "Write tests · you")
        assertEquals(listOf("Unassigned", "You"), preview.items.map { it.owner })
        assertEquals(listOf(null, null), preview.items.map { it.due })
        assertEquals("Create 2 tasks", preview.confirmTitle)
        assertEquals("New tasks", preview.kind)
    }

    @Test fun `a title that itself has a separator in it isn't cut short`() {
        val preview = preview("create_tasks", "t", "Checkout · Apple Pay · you")
        assertEquals(listOf("Checkout · Apple Pay"), preview.items.map { it.title })
        assertEquals("You", preview.items.first().owner)
        // Something newer than this app knows is kept, not lost.
        assertEquals(listOf("Checkout · you · urgent"), preview("create_tasks", "t", "Checkout · you · urgent").items.map { it.title })
    }

    @Test fun `how long a task should take is read, and doesn't break the rest of the line`() {
        val items = preview("create_tasks", "t", "Fix login · you (suggested: Sam (QA)) · due 2027-01-05 · 2.5h", "Write tests · unassigned · 3h", "Call · 3h · you").items
        assertEquals(listOf("Fix login", "Write tests", "Call · 3h"), items.map { it.title })
        assertEquals(listOf("2.5h", "3h", null), items.map { it.estimate })
        assertEquals("Sam (QA)", items[0].suggested)
        assertEquals("Tue 5 Jan 2027", items[0].due)
        assertEquals(listOf(Assignee.YOU, Assignee.UNASSIGNED, Assignee.YOU), items.map { it.assignee })
    }

    /** What Foundry has sent since it started naming changes in words. */
    @Test fun `a change named in words is the same change`() {
        val long = "x".repeat(120)
        for ((words, status) in listOf("Backlog" to "BACKLOG", "To Do" to "TODO", "Doing" to "DOING", "In Review" to "IN_REVIEW", "UI Done" to "UI_DONE", "Done" to "DONE")) {
            val fields = preview("update_task", "Update “Checkout”", "Status: $words", "Due: 2027-01-05", "Title: Pay: by card", "Acceptance criteria: $long", "Assign it to you").fields
            assertEquals(listOf("status", "dueDate", "title", "acceptanceCriteria", "assignee"), fields.map { it.key })
            assertEquals(listOf("Status", "Due date", "Title", "Acceptance criteria", "Assignee"), fields.map { it.label })
            assertEquals(listOf(status, "2027-01-05", "Pay: by card", long, ""), fields.map { it.raw })
            assertEquals(LocalDate.of(2027, 1, 5), fields[1].date)
            assertEquals(listOf(false, false, false, true, false), fields.map { it.isCut })
        }
    }

    @Test fun `a change reads as labelled fields`() {
        val preview = preview("update_task", "Update “Checkout”", "status: DOING", "dueDate: 2027-01-05", "Assign it to you", "acceptanceCriteria: Works on iPad")
        val fields = preview.fields
        assertEquals(listOf("Status", "Due date", "Assignee", "Acceptance criteria"), fields.map { it.label })
        assertEquals(listOf("Doing", "Tue 5 Jan 2027", "You", "Works on iPad"), fields.map { it.value })
        assertEquals(listOf("DOING", "2027-01-05", "", "Works on iPad"), fields.map { it.raw })
        assertTrue(preview.isEditable)
        assertEquals(listOf("status", "dueDate", "assignee", "acceptanceCriteria"), fields.map { it.key })
        assertEquals(LocalDate.of(2027, 1, 5), fields[1].date)
        assertNull(fields[0].date)
        assertEquals("Save changes", preview.confirmTitle)
    }

    @Test fun `the warnings become warnings, and an irreversible change is destructive`() {
        val preview = preview("foundry", "Delete release · Northwind", "releaseId: r1", "This can't be undone.", "Your client will see this.")
        assertEquals(listOf(Warning.IRREVERSIBLE, Warning.CLIENT_VISIBLE), preview.warnings)
        assertTrue(preview.isDestructive)
        assertEquals("Delete", preview.confirmTitle)
        assertEquals(listOf("Release"), preview.fields.map { it.label })
        assertEquals(listOf("r1"), preview.fields.map { it.value })
    }

    @Test fun `comments and Slack posts show their text`() {
        assertEquals("Same as #12", preview("comment", "Comment on “X”", "Same as #12").message)
        val slack = preview("slack_post", "Post in #northwind", "Keys are in")
        assertEquals(Style.POST, slack.style)
        assertEquals("Keys are in", slack.message)
        assertEquals("Post", slack.confirmTitle)
    }

    @Test fun `clearing a flag says so`() {
        assertEquals("Clear flag", preview("flag", "Clear the flag on “X”").confirmTitle)
        assertEquals("Flag task", preview("flag", "Flag “X”", "Blocked").confirmTitle)
    }

    @Test fun `this year's dates leave the year off`() {
        assertEquals("Wed 23 Dec", DispatchActionPreview.formatDate("2026-12-23", today, Locale.UK))
        assertEquals("soon", DispatchActionPreview.formatDate("soon", today, Locale.UK))
    }

    @Test fun `a line that isn't a key and a value is shown as it came`() {
        val fields = preview("foundry", "t", "Something odd here").fields
        assertEquals(listOf(""), fields.map { it.label })
        assertEquals(listOf("Something odd here"), fields.map { it.value })
    }
}

/** Changes made before confirming are sent the way the server reads them. */
class DispatchActionEditsTests {
    @Test fun `confirm with task edits - a cleared date is null, an untouched one is left out`() {
        val edits = DispatchActionEdits(
            tasks = listOf(
                DispatchActionEdits.TaskEdit("Email Northwind", dueDate = FieldChange.clear, assignToMe = false),
                DispatchActionEdits.TaskEdit(dueDate = FieldChange("2027-01-05")),
            ),
        )
        val body = DispatchApi.decide("a1", confirm = true, edits).sent
        assertEquals("confirm", body.text("decision"))
        val (first, second) = body.getValue("edits").jsonObject.getValue("tasks").jsonArray.map { it.jsonObject }
        assertEquals("Email Northwind", first.text("title"))
        assertEquals(JsonNull, first["dueDate"])
        assertEquals("false", first.text("assignToMe"))
        assertEquals("2027-01-05", second.text("dueDate"))
        assertEquals(setOf("dueDate"), second.keys)
    }

    @Test fun `cancel never sends edits, and plain confirm sends only the decision`() {
        assertEquals(setOf("decision"), DispatchApi.decide("a", confirm = false, DispatchActionEdits(status = "DONE")).sent.keys)
        assertEquals(setOf("decision"), DispatchApi.decide("a", confirm = true).sent.keys)
    }

    @Test fun `an update's status and date`() {
        val edits = DispatchActionEdits(dueDate = FieldChange("2027-02-01"), status = "IN_REVIEW")
        val sent = DispatchApi.decide("a", confirm = true, edits).sent.getValue("edits").jsonObject
        assertEquals("IN_REVIEW", sent.text("status"))
        assertEquals("2027-02-01", sent.text("dueDate"))
        assertNull(sent["tasks"])
    }
}
