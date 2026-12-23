package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.WikiPlan
import uk.co.gitwork.foundry.core.model.WikiPlanApi
import uk.co.gitwork.foundry.core.model.WikiReleaseDraft
import uk.co.gitwork.foundry.core.model.WikiReleaseDraft.Day

class WikiPlanTests {
    private val plan = read<WikiPlan>(
        """
        {"lanes":[
          {"key":"TODO","label":null,"stage":"TODO","canAdd":true,"groups":[{"cards":[
            {"id":"a","title":"A","status":"TODO","release":{"id":"r1"}},{"id":"broken"},{"id":"loose","title":"L","status":"DONE","release":{"id":"gone"}}]}]},
          {"key":"IN_REVIEW","label":"In review","stage":"IN_REVIEW","canAdd":"no","groups":[{"cards":[{"id":"b","title":"B","status":"IN_REVIEW","release":{"id":"r1"}}]}]},
          {"label":"No key"}],
         "releases":[{"id":"r1","label":"1.0","cards":60,"done":58},{"id":"empty","label":"2.0"},{"id":"dated","label":"3.0","startDate":"2027-01-04"}],
         "keyDates":null}
        """,
    )

    @Test fun `one bad card or lane doesn't lose the plan`() {
        assertEquals(listOf("TODO", "In review"), plan.lanes.map { it.label })
        assertEquals(listOf("a", "loose"), plan.lanes[0].groups[0].cards.map { it.id })
        assertEquals(listOf(true, false), plan.lanes.map { it.canAdd })
        assertTrue(plan.keyDates.isEmpty())
    }

    @Test fun `releases in order, the furthest along first, then what has no release`() {
        assertEquals(listOf("r1", "dated", "none"), plan.stages.map { it.id })
        assertEquals(listOf("b", "a"), plan.stages[0].cards.map { it.id })
        assertEquals(listOf(60, 0, 1), plan.stages.map { it.total })
        assertEquals(listOf(58, 0, 1), plan.stages.map { it.done })
        assertEquals(TaskStatus.DONE, plan.withStatus(TaskStatus.DONE, "a").lanes[0].groups[0].cards[0].status)
    }

    @Test fun `a release's date is sent, cleared or left alone`() {
        val sent = WikiPlanApi.editRelease("r 1", WikiReleaseDraft(version = "1.0", name = "", start = Day.Unchanged, end = Day.None))
        assertEquals("api/releases/r%201", sent.path)
        assertEquals(setOf("version", "name", "endDate"), sent.sent.keys)
        assertEquals(JsonNull, sent.sent["endDate"])
        val dated = WikiReleaseDraft("c1", "1.0", "", start = Day.On("2027-01-04"), end = Day.Unchanged)
        assertEquals("2027-01-04", WikiPlanApi.addRelease(dated).sent.text("startDate"))
    }
}
