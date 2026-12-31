package uk.co.gitwork.foundry

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.co.gitwork.foundry.shell.opensMenu
import java.nio.IntBuffer

/** A swipe to the right opens the menu, and a carousel is asked first. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, qualifiers = "w411dp-h891dp-xhdpi")
class MenuSwipeTests {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val drawer = DrawerState(DrawerValue.Closed)
    private val shelf = ScrollState(0)

    @Before fun draw() {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(IntBuffer.allocate(1))
        compose.setContent {
            ModalNavigationDrawer({ ModalDrawerSheet(drawer) { Text("Menu") } }, drawerState = drawer) {
                Box(Modifier.fillMaxSize().opensMenu(drawer, isOn = true)) {
                    Column(Modifier.fillMaxSize().testTag("page").verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(300.dp))
                        Row(Modifier.testTag("shelf").horizontalScroll(shelf)) { repeat(4) { Box(Modifier.width(320.dp).height(200.dp)) } }
                        Box(Modifier.fillMaxWidth().height(1200.dp))
                    }
                }
            }
        }
    }

    private fun swipe(tag: String, from: Float, to: Float, y: Float) {
        compose.onNodeWithTag(tag).performTouchInput { swipe(Offset(width * from, height * y), Offset(width * to, height * y), 250) }
        compose.waitForIdle()
    }

    @Test fun `a swipe on the page opens it`() {
        swipe("page", 0.2f, 0.8f, 0.2f)
        assertTrue(drawer.isOpen)
    }

    @Test fun `a carousel at its first card gives the swipe up`() {
        swipe("shelf", 0.2f, 0.8f, 0.5f)
        assertTrue(drawer.isOpen)
        assertEquals(0, shelf.value)
    }

    @Test fun `a carousel part-way along scrolls back, and only then gives it up`() {
        swipe("shelf", 0.7f, 0.4f, 0.5f)
        assertTrue(shelf.value > 0)
        assertTrue(drawer.isClosed)
        swipe("shelf", 0.1f, 0.95f, 0.5f)
        assertEquals(0, shelf.value)
        assertTrue("it opened as the carousel came back", drawer.isClosed)
        swipe("shelf", 0.2f, 0.8f, 0.5f)
        assertTrue(drawer.isOpen)
    }

    @Test fun `scrolling the page leaves it shut`() {
        compose.onNodeWithTag("page").performTouchInput { swipe(Offset(width * 0.4f, height * 0.7f), Offset(width * 0.5f, height * 0.2f), 250) }
        compose.waitForIdle()
        assertTrue(drawer.isClosed)
    }
}
