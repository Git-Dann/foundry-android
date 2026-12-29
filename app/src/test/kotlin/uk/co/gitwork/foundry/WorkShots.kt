package uk.co.gitwork.foundry

import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import uk.co.gitwork.foundry.samples.WorkSamples
import uk.co.gitwork.foundry.shell.BoardRoute
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.ToDoRoute
import uk.co.gitwork.foundry.shell.WorkRoute
import java.nio.ByteBuffer

private val harbour = BoardRoute("harbour-health", "Harbour Health")
private val checkout = TaskRoute("t1", "harbour-health", "Checkout fails on saved cards")
private val isTab = SemanticsMatcher("is a tab") { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }

/** Work, a client's board and a task, on the invented business. */
class WorkShots(private val look: Look) : ScreenshotTest(look) {
    @Before fun fresh() {
        WorkSamples.reset()
        // Android looks up java.nio's classes once, from whichever thread is first. If that's Coil's, it can't find them and the test JVM dies.
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(ByteBuffer.allocateDirect(4))
    }

    private fun page(name: String, route: Route, then: () -> Unit) = shot(name, route, Tab.WORK, then)

    private fun tab(name: String) = compose.onAllNodes(isTab and hasText(name, substring = true)).onFirst().performSemanticsAction(SemanticsActions.OnClick).let { settle() }
    private fun tap(text: String) = compose.onAllNodes(hasText(text, substring = true) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick).let { settle() }
    private fun press(description: String) = compose.onAllNodes(hasContentDescription(description, substring = true)).onLast().performSemanticsAction(SemanticsActions.OnClick).let { settle() }
    private fun hold(text: String) = compose.onAllNodes(hasText(text, substring = true)).onFirst().performTouchInput { longClick() }.let { settle() }

    private fun work(name: String, then: () -> Unit = {}) = page("work-$name", WorkRoute, then)
    private fun board(name: String, then: () -> Unit = {}) = page("board-$name", harbour, then)
    private fun task(name: String, then: () -> Unit = {}) = page("task-$name", checkout, then)

    @Test fun today() = work("today")
    @Test fun upcoming() = work("upcoming") { tab("Upcoming") }
    @Test fun calendar() = work("calendar") { tab("Calendar") }
    @Test fun assigned() = work("assigned") { tab("Assigned") }
    @Test fun boards() = work("boards") { tab("Boards") }
    @Test fun unsorted() = work("unsorted") { tab("Unsorted") }
    @Test fun ownList() = work("list") { tab("Hiring"); tap("Show") }
    @Test fun ticked() = work("ticked") { compose.onAllNodes(hasContentDescription("Post the Friday", substring = true)).onFirst().performClick() }
    @Test fun nothing() { WorkSamples.reset(empty = true); work("empty") }
    @Test fun toDoMenu() = work("menu") { hold("Read Kofi") }
    @Test fun quickAdd() = work("quick-add") {
        press("New to-do")
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("Call Harry Fri 3pm #hiring")
    }
    @Test fun toDoForm() = work("todo-form") { tap("Call the accountant") }
    @Test fun newClientTask() = work("new-client-task") { tab("Assigned"); press("New client task") }
    @Test fun whoseTask() = work("whose-task") { tab("Assigned"); press("New client task"); tap("Choose") }
    @Test fun whoseBoard() = work("whose-board") { tap("Call the accountant"); tap("Make it a client task") }
    @Test fun moveToBoard() = work("move-to-board") { tap("Call the accountant"); tap("Make it a client task"); tap("Northwind") }
    @Test fun newList() = work("new-list") { compose.onNode(hasText("New list", substring = true)).performSemanticsAction(SemanticsActions.OnClick) }
    @Test fun toDoLink() = page("work-todo-link", ToDoRoute("m6")) {}

    @Test fun asBoard() = work("as-board") { press("Show as a board") }
    @Test fun listAsBoard() = work("list-as-board") { tab("Hiring"); press("Show as a board") }
    @Test fun asBoardMenu() = work("as-board-menu") { press("Show as a board"); hold("Read Kofi") }
    @Test fun asBoardMoved() = work("as-board-moved") {
        press("Show as a board")
        compose.onAllNodes(hasText("Doing  3")).assertCountEquals(1)
        hold("Read Kofi"); tap("Move to"); tap("Doing")
        compose.onAllNodes(hasText("Doing  4")).assertCountEquals(1)
    }
    /** Carried past the edge into the next column, it stays there. */
    @Test fun asBoardDragged() = work("as-board-dragged") {
        press("Show as a board")
        compose.onAllNodes(hasText("Read Kofi", substring = true)).onFirst().performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(Offset(width / 4f, 0f))
            moveBy(Offset(width / 4f, 0f))
        }
        // Otherwise every wait lets it turn again.
        compose.mainClock.autoAdvance = false
        val doing = { compose.onAllNodes(hasText("Doing", substring = true)).onFirst().fetchSemanticsNode().positionInRoot.x }
        val waiting = doing()
        repeat(40) { if (doing() > waiting / 2) compose.mainClock.advanceTimeBy(50) }
        compose.mainClock.advanceTimeBy(250)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        settle()
        compose.onAllNodes(hasText("Doing  4")).assertCountEquals(1)
    }
    @Test fun asBoardWide() {
        RuntimeEnvironment.setQualifiers("+w1280dp-h800dp-land")
        work("as-board-wide") { press("Show as a board") }
    }

    @Test fun board() = board("open")
    @Test fun boardFiltered() = board("filtered") { compose.onNode(hasText("Overdue") and hasClickAction()).performClick() }
    @Test fun boardNoMatch() = board("no-match") { press("Search this board"); compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("zebra") }
    @Test fun boardMenu() = board("menu") { hold("Move the image") }
    @Test fun boardMove() = board("move") { hold("Move the image"); tap("Move to") }
    @Test fun boardPeople() = board("people") { compose.onNode(hasText("Person") and hasClickAction()).performClick() }
    @Test fun boardDrag() = board("drag") {
        compose.onAllNodes(hasText("Move the image", substring = true)).onFirst().performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(Offset(0f, 30f))
            moveBy(Offset(20f, 90f))
        }
    }
    @Test fun boardDropped() = board("dropped") {
        compose.onAllNodes(hasText("Move the image", substring = true)).onFirst().performTouchInput {
            down(center)
            advanceEventTime(700)
            repeat(6) { moveBy(Offset(0f, height / 3f)) }
            up()
        }
        settle()
        val top = { title: String -> compose.onAllNodes(hasText(title, substring = true)).onFirst().fetchSemanticsNode().positionInRoot.y }
        assertTrue("The card should have moved down past the next one", top("Move the image") > top("Clinic photos"))
    }
    /** Held at the edge, the board turns to the next column, and the card lands there. */
    @Test fun boardTurned() = board("turned") {
        val card = compose.onAllNodes(hasText("Move the image", substring = true)).onFirst()
        card.performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(Offset(width / 4f, 0f))
            moveBy(Offset(width / 4f, 0f))
        }
        // Otherwise every wait lets it turn again.
        compose.mainClock.autoAdvance = false
        val doing = isTab and isSelected() and hasText("Doing", substring = true)
        repeat(40) { if (compose.onAllNodes(doing).fetchSemanticsNodes().isEmpty()) compose.mainClock.advanceTimeBy(50) }
        compose.mainClock.advanceTimeBy(250)
        save("board-turning")
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        settle()
        compose.onAllNodes(isTab and hasText("Doing  4")).assertCountEquals(1)
    }
    @Test fun boardMoved() = board("moved") {
        hold("Move the image")
        tap("Move to")
        tap("In review")
        compose.onAllNodes(isTab and hasText("In review  2")).assertCountEquals(1)
    }
    @Test fun swipedAway() = work("deleted") {
        compose.onAllNodes(hasText("Read Kofi", substring = true)).onFirst().performTouchInput { swipeLeft() }
        settle()
        compose.onAllNodes(hasText("Read Kofi", substring = true)).assertCountEquals(0)
    }
    @Test fun boardArchived() = board("archived") { press("More"); tap("Archived tasks") }
    @Test fun boardNew() = board("new-task") { press("New task") }
    @Test fun boardEmpty() { WorkSamples.reset(empty = true); board("empty") }
    @Test fun boardWide() {
        RuntimeEnvironment.setQualifiers("+w1280dp-h800dp-land")
        board("wide")
    }
    @Test fun workWideStart() {
        RuntimeEnvironment.setQualifiers("+w1280dp-h800dp-land")
        work("wide-start")
    }
    @Test fun workWide() {
        RuntimeEnvironment.setQualifiers("+w1280dp-h800dp-land")
        work("wide") { tab("Assigned"); tap("Checkout fails") }
    }

    @Test fun task() = task("top")
    private fun down(to: String) = compose.onAllNodes(hasScrollToNodeAction()).onLast().let { list ->
        list.performSemanticsAction(SemanticsActions.ScrollBy) { action -> action(0f, 0f); Unit }
        list.performTouchInput { repeat(if (to == "middle") 1 else 6) { down(Offset(centerX, height * 0.85f)); repeat(if (to == "middle") 5 else 8) { moveBy(Offset(0f, -height * 0.09f)) }; up() } }
        settle()
    }
    @Test fun taskMiddle() = task("middle") { down("middle") }
    @Test fun taskEnd() = task("end") { down("end") }
    @Test fun taskAddPicture() {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        task("add-picture") { down("end"); press("Add a picture"); compose.onNode(hasText("Take a photo")).assertExists() }
    }
    @Test fun taskMention() = task("mention") { compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("Thanks @a") }
    @Test fun taskStatus() = task("status") { compose.onNode(hasContentDescription("Change column", substring = true)).performClick() }
    @Test fun taskMenu() = task("menu") { press("More") }
    @Test fun taskEdit() = task("edit") { press("Edit task") }
    @Test fun taskPeople() = task("people") { press("Edit task"); compose.onAllNodes(hasText("Assigned") and hasClickAction()).onLast().performScrollTo().performClick() }
    @Test fun taskDraft() = task("draft") { press("Edit task"); tap("Improve with Dispatch") }
    @Test fun taskBlock() = task("block") { press("More"); tap("Mark blocked") }
    @Test fun taskDelete() = task("delete") { press("More"); tap("Delete") }
    @Test fun taskBlocked() = shot("task-blocked", TaskRoute("t7", "harbour-health"), Tab.WORK)
    @Test fun taskFlagged() = shot("task-flagged", TaskRoute("t8", "harbour-health"), Tab.WORK)
    @Test fun taskMissing() = shot("task-missing", TaskRoute("nope", "harbour-health"), Tab.WORK)
    @Test fun taskPicture() = task("picture") { down("end"); press("Checkout.png"); repeat(4) { settle(); compose.mainClock.advanceTimeBy(300) } }
}
