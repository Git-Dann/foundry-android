package uk.co.gitwork.foundry

import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.core.model.LeaveType
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.functions.AssistantFunctions
import uk.co.gitwork.foundry.functions.FoundryTools
import uk.co.gitwork.foundry.samples.SampleRequest
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import java.time.LocalDate

/** What an assistant can do, given the sort of thing a model sends. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class FoundryToolsTests {
    private val phone get() = ApplicationProvider.getApplicationContext<FoundryApp>()
    private val tools by lazy { FoundryTools(phone.api) }
    private val sent = mutableListOf<SampleRequest>()

    @Before fun signIn() {
        onMain { Samples.signIn!!(AppModel(phone)) }
        Samples.onRequest = { if (it.method != "GET") synchronized(sent) { sent += it } }
    }
    @After fun done() { Samples.onRequest = {} }

    private fun unclear(work: suspend FoundryTools.() -> Any?): FoundryTools.Unclear {
        try { onMain { tools.work() } } catch (error: FoundryTools.Unclear) { return error }
        fail("It should have asked"); error("")
    }

    @Test fun `a task said out loud lands on the client's board`() {
        val task = onMain { tools.createTask("Fix the checkout button ", "northwind", "On phones", LocalDate.of(2027, 1, 8), "HIGH", assignToMe = true) }
        assertEquals("Northwind Outdoors", task.client.name)
        assertEquals("https://foundry.gitwork.co.uk/app/portal/northwind-outdoors/tasks?task=${task.id}", tools.link(task))
        val body = Json.parseToJsonElement(sent.single().body).jsonObject
        assertEquals("api/tasks", sent.single().path)
        assertEquals("Fix the checkout button", body["title"]!!.jsonPrimitive.content)
        assertEquals("c-northwind", body["clientId"]!!.jsonPrimitive.content)
        assertEquals("2027-01-08", body["dueDate"]!!.jsonPrimitive.content)
        assertEquals("""["me"]""", body["assigneeIds"].toString())
    }

    @Test fun `with no client it asks for one, and nothing is made anywhere`() {
        val asked = unclear { createTask("Buy milk", " ", null, null, null, false) }
        assertFalse(asked.isMissing)
        assertTrue(asked.message, "Which client is it for?" in asked.message && "Harbour Health" in asked.message)
        assertTrue(unclear { createTask("Buy milk", "Zephyr", null, null, null, false) }.isMissing)
        assertTrue("Did you mean" in unclear { createTask("Buy milk", "Northwynd", null, null, null, false) }.message)
        assertEquals(emptyList<Any>(), sent)
    }

    @Test fun `a status in somebody's own words`() {
        assertEquals(TaskStatus.DONE, onMain { tools.setStatus("t2", "completed") }.status)
        assertEquals(TaskStatus.DOING, onMain { tools.setStatus("t2", "in progress") }.status)
        assertTrue("Backlog" in unclear { setStatus("t2", "purple") }.message)
    }

    @Test fun `an id that was made up changes nothing`() {
        assertTrue(unclear { comment("t-nothing", "Hello") }.isMissing)
        unclear { setStatus("../clients/harbour-health", "done") }
        assertEquals(emptyList<Any>(), sent)
    }

    @Test fun `finding tasks`() {
        assertTrue(onMain { tools.tasks("harbour health", null, null) }.let { all -> all.isNotEmpty() && all.all { it.client.slug == "harbour-health" && it.status != TaskStatus.DONE } })
        assertTrue(onMain { tools.tasks(null, null, null) }.all { task -> task.assignees.any { it.id == "me" } })
        assertTrue(onMain { tools.tasks(null, "checkout", null) }.any { it.id == "t1" })
    }

    @Test fun `leave and expenses, checked before they're sent`() {
        val day = LocalDate.of(2027, 1, 11)
        assertEquals(LeaveType.ANNUAL, onMain { tools.requestLeave(day, null, "holiday", null, today = day) }.type)
        assertEquals("GBP", onMain { tools.logExpense(24.5, "pounds", "meals", "Corner Caf\u00E9", null, null, today = day) }.currency)
        sent.clear()
        unclear { requestLeave(day, day.minusDays(1), null, null, today = day) }
        unclear { requestLeave(day.plusYears(9), null, null, null, today = day) }
        unclear { logExpense(0.0, null, null, null, null, null) }
        unclear { logExpense(5.0, "beans", null, null, null, null) }
        unclear { logExpense(5.0, null, null, null, day.plusDays(1), null, today = day) }
        assertEquals(emptyList<Any>(), sent)
    }

    @Test fun `what's read from the person's own messages isn't passed on`() =
        assertTrue(onMain { tools.needsMe() }.let { all -> all.isNotEmpty() && all.none { it.source == "commitments" || it.source == "slack" } })

    @Test fun `a role without a product isn't offered it`() {
        val hr = AssistantFunctions.allowed(AssistantFunctions.Access(clients = false, backstage = true, monitors = false, team = true))
        assertFalse("createTask" in hr || "checkServices" in hr)
        assertTrue("requestLeave" in hr)
        assertEquals(emptySet<String>(), AssistantFunctions.allowed(AssistantFunctions.Access(clients = false, backstage = false, monitors = false, team = false)))
    }
}
