package uk.co.gitwork.foundry

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.TaskPriority
import uk.co.gitwork.foundry.core.model.TaskUserRef
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.samples.WorkSamples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.BoardRoute
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.WorkRoute
import uk.co.gitwork.foundry.work.tasks.TaskFormMode
import uk.co.gitwork.foundry.work.tasks.TaskFormState
import java.time.LocalDate

/**
 * What's written in Work's forms is what's kept and what's sent. Turning the phone or changing the
 * theme makes the whole screen again, and it must still be there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class WorkFormTests {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app: AppModel by lazy { AppModel(ApplicationProvider.getApplicationContext()) }

    @Before fun fresh() = WorkSamples.reset()

    private fun settle() {
        var quiet = 0
        var seen = -1
        repeat(240) {
            Thread.sleep(25)
            compose.waitForIdle()
            val answered = Samples.answered.get()
            quiet = if (answered == seen && answered == Samples.asked.get()) quiet + 1 else 0
            seen = answered
            if (quiet >= 12) return
        }
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent { Foundry(app) } }
        settle()
    }

    private fun open(route: Route) {
        runBlocking {
            app.prefs.set(Prefs.WELCOMED, true)
            app.prefs.set(Prefs.WORK_AS_BOARD, false)
            Samples.signIn!!(app)
        }
        show()
        app.pending = AppRequest.Page(route, Tab.WORK)
        settle()
    }

    private fun turn() {
        compose.activityRule.scenario.recreate()
        show()
    }

    private fun tap(text: String) =
        compose.onAllNodes(hasText(text, substring = true) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick).let { settle() }
    private fun press(description: String) =
        compose.onAllNodes(hasContentDescription(description, substring = true)).onLast().performSemanticsAction(SemanticsActions.OnClick).let { settle() }
    /** The page's own search bar can be typed in too, so say which box by its label. */
    private fun type(text: String, into: String) =
        compose.onAllNodes(hasSetTextAction() and hasText(into, substring = true)).onLast().performTextInput(text).let { settle() }
    private fun assertStillWritten(text: String) = compose.onAllNodes(hasSetTextAction() and hasText(text, substring = true)).assertCountEquals(1)

    @Test fun `a to-do being changed`() {
        open(WorkRoute)
        tap("Call the accountant")
        type("Before lunch: ", into = "Title")
        turn()
        assertStillWritten("Before lunch: ")
    }

    @Test fun `a new to-do begun in quick add`() {
        open(WorkRoute)
        tap("New to-do")
        type("Water the plants", into = "New to-do")
        tap("Add details")
        turn()
        assertStillWritten("Water the plants")
    }

    @Test fun `a new task on a board`() {
        open(BoardRoute("harbour-health", "Harbour Health"))
        tap("New task")
        type("Check the forms", into = "Title")
        turn()
        assertStillWritten("Check the forms")
    }

    @Test fun `a task being changed, and what a client is being asked`() {
        open(TaskRoute("t1", "harbour-health", "Checkout fails on saved cards"))
        press("Edit task")
        type("Urgent: ", into = "Title")
        turn()
        assertStillWritten("Urgent: ")
        press("Close")
        tap("Discard")
        press("More")
        tap("Mark blocked")
        type("A test card", into = "What do we need")
        turn()
        assertStillWritten("A test card")
    }

    /** A private line taken out a moment ago must not reach the team. */
    @Test fun `a to-do goes to a client's board as it reads now`() {
        open(WorkRoute)
        tap("Call the accountant")
        compose.onAllNodes(hasSetTextAction() and hasText("Title")).onLast().performTextReplacement("Ask for the lease")
        settle()
        tap("Make it a client task")
        tap("Northwind")
        compose.onNode(hasText("Move") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        tap("Assigned")
        compose.onAllNodes(hasText("Ask for the lease", substring = true)).assertCountEquals(1)
        compose.onAllNodes(hasText("Call the accountant", substring = true)).assertCountEquals(0)
    }

    /** The app closed in the background: only what was saved comes back, into a form made from nothing. */
    @Test fun `everything a task form holds`() {
        val mode = TaskFormMode.New(null, "BACKLOG")
        val before = TaskFormState(mode).apply {
            title = "Check the forms"
            details = "All of them"
            criteria = "None left"
            client = TaskClientRef("c1", "Harbour Health", "harbour-health")
            laneId = "col_qa"
            assignees = listOf(TaskUserRef("u1", "Alex"))
            due = null
            priority = TaskPriority.HIGH
            label = null
            releaseId = "r1"
            categoryId = "b1"
            estimate = "2.5"
        }
        fun held(state: TaskFormState) = listOf(
            state.title, state.details, state.criteria, state.client, state.laneId, state.assignees, state.due, state.priority, state.label,
            state.releaseId, state.categoryId, state.estimate,
        )
        val saver: Saver<TaskFormState, String> = TaskFormState.saver(mode)
        val text = with(saver) { SaverScope { true }.save(before) }!!
        val after = saver.restore(text)!!
        assertEquals(held(before), held(after))
        after.due = LocalDate.of(2026, 12, 24)
        assertEquals(after.due, saver.restore(with(saver) { SaverScope { true }.save(after) }!!)!!.due)
        // The lists haven't loaded yet: what was chosen from them stays.
        after.settle(isFresh = false)
        assertEquals(held(before).drop(9), held(after).drop(9))
        assertEquals("col_qa", after.laneId)
        assertNull(saver.restore("not a form"))
    }
}
