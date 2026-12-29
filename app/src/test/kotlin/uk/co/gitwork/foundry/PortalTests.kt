package uk.co.gitwork.foundry

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.portal.staysInWiki
import uk.co.gitwork.foundry.samples.SampleRequest
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.Prefs
import java.nio.IntBuffer
import java.util.concurrent.CopyOnWriteArrayList

/** What a client can do, by what each tap sends to Foundry. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class PortalTests {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val phone get() = ApplicationProvider.getApplicationContext<FoundryApp>()
    private val app by lazy { AppModel(phone) }
    private val sent = CopyOnWriteArrayList<SampleRequest>()

    /**
     * The first picture drawn decides which classes Android's own drawing code can find, and on a
     * background thread it finds none and stops the whole run. So one is drawn here first.
     */
    @Before fun draw() { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(IntBuffer.allocate(1)) }

    @After fun reset() { Samples.onRequest = {} }

    private fun open() {
        Samples.onRequest = { if (it.method != "GET") sent += it }
        onMain { app.prefs.set(Prefs.CLIENT_WELCOMED, true); Samples.clientSignIn!!(app) }
        sent.clear()
        compose.setContent { Foundry(app) }
        see("Needs you")
    }

    private fun until(isTrue: () -> Boolean) = compose.waitUntil(20_000) { compose.waitForIdle(); isTrue() }
    private fun see(text: String) = until { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String, last: Boolean = false) {
        val row = hasText(text, substring = true) and hasClickAction()
        fun isThere() = compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty()
        until { isThere() || runCatching { compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(row) }.isSuccess }
        compose.onAllNodes(row).run { if (last) onLast() else onFirst() }.also { runCatching { it.performScrollTo() } }.performClick()
    }
    private fun describe(text: String) {
        until { compose.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasContentDescription(text)).onFirst().performClick()
    }
    private fun type(words: String) = compose.onAllNodes(hasSetTextAction()).onLast().performTextInput(words)

    /** The one thing sent: where to, under their own wiki's address and never the team's. */
    private fun assertSent(method: String, path: String, vararg words: String) {
        until { sent.isNotEmpty() }
        val request = sent.single()
        assertEquals("$method api/wiki/sample-tidewater/$path", "${request.method} ${request.path}")
        words.forEach { assertTrue(request.body, it in request.body) }
    }

    @Test fun `a client's email and password open their wiki, and nothing of the team's`() {
        open()
        assertTrue(app.phase is AppModel.Phase.Client)
        assertNull(app.me)
        assertNull(app.api.credentials.current())
        assertEquals("tidewater", app.portalSession?.wiki?.slug)
    }

    @Test fun `opening the app again finds them still signed in, until they sign out`() {
        open()
        val again = AppModel(phone)
        until { again.phase is AppModel.Phase.Client }
        app.signOut()
        until { app.phase == AppModel.Phase.SignedOut && phone.portal.current() == null }
        val after = AppModel(phone)
        until { after.phase != AppModel.Phase.Opening }
        assertEquals(AppModel.Phase.SignedOut, after.phase)
    }

    @Test fun `approving a card says so`() {
        open(); tap("Fix the blank map"); tap("Approve")
        assertSent("POST", "board/tasks/t2/feedback", "\"approved\"")
    }

    @Test fun `asking for changes asks for the words first`() {
        open(); tap("Fix the blank map"); tap("Changes needed")
        assertEquals(emptyList<Any>(), sent.toList())
        type("Still grey on my tablet"); describe("Send")
        assertSent("POST", "board/tasks/t2/feedback", "\"changes_requested\"", "Still grey on my tablet")
    }

    @Test fun `answering what the team is waiting for`() {
        open(); tap("Which countries get the spring sale?"); type("UK and Ireland"); tap("Send", last = true)
        assertSent("POST", "blockers/b1", "UK and Ireland")
    }

    @Test fun `approving every change at once`() {
        open(); tap("changes to approve"); tap("Approve all"); tap("Approve all", last = true)
        assertSent("POST", "changelog/approve", "ch1", "ch2")
    }

    @Test fun `only a request nobody has picked up can be withdrawn`() {
        open(); tap("Requests"); tap("A darker map at night"); describe("More"); tap("Withdraw request"); tap("Withdraw", last = true)
        assertSent("DELETE", "intake-items/r9")
    }

    @Test fun `the page beside their sign-in stays in their wiki`() {
        val base = "https://foundry.gitwork.co.uk/".toHttpUrl()
        assertTrue(staysInWiki("https://foundry.gitwork.co.uk/wiki/tidewater/abc?tab=charts", base))
        listOf(
            "http://foundry.gitwork.co.uk/wiki/tidewater/abc", "https://foundry.gitwork.co.uk/app", "https://foundry.gitwork.co.uk/wiki/../app/portal", "https://foundry.gitwork.co.uk.example.com/wiki/a/b",
            "https://foundry.gitwork.co.uk:444/wiki/a/b", "https://example.com/wiki/a/b", "javascript:alert(1)", "file:///data/data/x", "intent://wiki/a/b#Intent;end", "https://foundry.gitwork.co.uk@example.com/wiki/a/b",
        ).forEach { assertFalse(it, staysInWiki(it, base)) }
    }
}
