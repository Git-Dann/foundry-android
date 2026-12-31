package uk.co.gitwork.foundry

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.core.lock.LockAfter
import uk.co.gitwork.foundry.lock.AppLock
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.shell.AccountRoute
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.Tab
import java.nio.IntBuffer

/** The app lock, by what's shown when the phone says yes, says no, or has no screen lock. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class LockTests {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val phone get() = ApplicationProvider.getApplicationContext<FoundryApp>()
    private val app by lazy { AppModel(phone) }
    private val asked = mutableListOf<String>()
    private var says: AppLock.Answer = AppLock.Answer.Yes

    /** See `PortalTests.draw`. */
    @Before fun draw() { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(IntBuffer.allocate(1)) }

    /** The phone's settings outlive a test. */
    @After fun reset() = onMain { app.prefs.set(Prefs.LOCK, null); app.prefs.set(Prefs.LOCK_AFTER, null); app.signOut() }

    private fun until(isTrue: () -> Boolean) = compose.waitUntil(20_000) { compose.waitForIdle(); isTrue() }
    private fun has(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    private fun see(text: String) = until { has(text) }
    private fun tap(text: String) { see(text); compose.onAllNodes(hasText(text) and hasClickAction()).onLast().performClick() }
    private fun leaveAndReturn() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun open(isOn: Boolean, after: LockAfter = LockAfter.IMMEDIATELY) {
        onMain {
            app.prefs.set(Prefs.WELCOMED, true)
            Samples.signIn!!(app)
            app.prefs.set(Prefs.LOCK, isOn)
            app.prefs.set(Prefs.LOCK_AFTER, after.name)
            app.lock.open(isSignedIn = false)
            app.lock.prompt = { _, title -> asked += title; says }
        }
        compose.setContent { Foundry(app) }
        see("Home")
    }

    private fun assertLocked() { see("Foundry is locked"); assertFalse("the app can still be read", has("Home")) }

    @Test fun `it's turned on and off only by the person whose phone it is`() {
        open(isOn = false)
        says = AppLock.Answer.Closed
        onMain { app.lock.set(true, compose.activity) }
        assertFalse(app.lock.isOn)
        says = AppLock.Answer.Yes
        onMain { app.lock.set(true, compose.activity) }
        assertTrue(app.lock.isOn)
        says = AppLock.Answer.Closed
        onMain { app.lock.set(false, compose.activity) }
        assertTrue("someone else turned it off", app.lock.isOn)
        assertEquals(listOf("Lock Foundry", "Lock Foundry", "Turn off the lock"), asked)
    }

    @Test fun `off, leaving the app changes nothing`() {
        open(isOn = false)
        leaveAndReturn()
        see("Home")
        assertEquals(emptyList<String>(), asked)
    }

    @Test fun `coming back asks once by itself, then waits for the button`() {
        open(isOn = true)
        says = AppLock.Answer.Closed
        leaveAndReturn()
        assertLocked()
        until { asked.size == 1 }
        repeat(3) { compose.waitForIdle() }
        assertEquals("it kept asking", 1, asked.size)
        says = AppLock.Answer.Yes
        tap("Unlock")
        see("Home")
        assertFalse(has("Foundry is locked"))
        assertEquals(List(2) { "Unlock Foundry" }, asked)
    }

    @Test fun `within the time they chose it stays open`() {
        open(isOn = true, after = LockAfter.HOUR)
        leaveAndReturn()
        see("Home")
        assertFalse(app.lock.isLocked)
    }

    @Test fun `choosing a photo doesn't lock it`() {
        open(isOn = true)
        app.lock.expectAnswer()
        leaveAndReturn()
        assertFalse(app.lock.isLocked)
        leaveAndReturn()
        until { asked.isNotEmpty() }
    }

    @Test fun `opened afresh, nothing shows until it's unlocked`() {
        open(isOn = true)
        val again = AppModel(phone)
        until { again.phase is AppModel.Phase.SignedIn }
        assertTrue(again.lock.isLocked)
    }

    @Test fun `what a notification asks for waits until it's unlocked`() {
        open(isOn = true)
        says = AppLock.Answer.Closed
        leaveAndReturn()
        assertLocked()
        app.pending = AppRequest.Page(AccountRoute, Tab.HOME)
        compose.waitForIdle()
        assertNotNull(app.pending)
        says = AppLock.Answer.Yes
        tap("Unlock")
        see("Your business")
        assertNull(app.pending)
    }

    @Test fun `with the phone's own lock gone, they can set one up or sign out`() {
        open(isOn = true)
        says = AppLock.Answer.NoScreenLock
        leaveAndReturn()
        assertLocked()
        see("Set up a screen lock")
        tap("Sign out")
        until { app.phase == AppModel.Phase.SignedOut }
        assertFalse(app.lock.isLocked)
        assertTrue("the choice went with them", app.lock.isOn)
    }
}
