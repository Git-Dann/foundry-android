package uk.co.gitwork.foundry

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.SwipeRow

@RunWith(RobolectricTestRunner::class)
class SwipeTests {
    @get:Rule val compose = createComposeRule()

    /** A page redrawing while the row slides back, as a busy phone's does, once asked Foundry for the same thing three times. */
    @Test fun `one swipe does its action once, however often the page redraws, and a second swipe does it again`() {
        var done by mutableIntStateOf(0)
        compose.setContent {
            FoundryTheme {
                var frame by remember { mutableIntStateOf(0) }
                // The redrawing starts with the action, so it's under way while the row slides back.
                LaunchedEffect(done) { if (done in 1..5) repeat(90) { withFrameNanos { frame++ } } }
                SwipeRow(RowPosition(0, 1), end = SwipeAction("Remove $frame", Icons.Rounded.Delete) { done++ }) { Text("A fact") }
            }
        }
        compose.onNodeWithText("A fact").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(1, done)
        compose.onNodeWithText("A fact").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(2, done)
    }
}
