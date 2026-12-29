package uk.co.gitwork.foundry

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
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
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.DocumentRemark
import uk.co.gitwork.foundry.core.model.FoundryDocument.Status
import uk.co.gitwork.foundry.core.model.WikiMonitorDraft
import uk.co.gitwork.foundry.core.model.WikiRelease
import uk.co.gitwork.foundry.documents.CommentTarget
import uk.co.gitwork.foundry.documents.DocumentCommentsRoute
import uk.co.gitwork.foundry.documents.DocumentLibrary
import uk.co.gitwork.foundry.documents.NEW_COMMENT
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.Tab
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.SnackbarMessage
import uk.co.gitwork.foundry.wiki.ReplyBar
import uk.co.gitwork.foundry.wiki.WikiModel
import uk.co.gitwork.foundry.wiki.savedForm
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What someone has typed or can see outlives a turned phone, a slow answer and a failed one. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class KeptWorkTests {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app by lazy { AppModel(ApplicationProvider.getApplicationContext()) }
    private val gate = CountDownLatch(1)

    @Before fun signIn() = runBlocking {
        app.prefs.set(Prefs.WELCOMED, true)
        Samples.signIn!!(app)
    }

    @After fun usual() { gate.countDown(); Samples.onRequest = {}; Samples.failing = emptySet() }

    private fun until(isTrue: () -> Boolean) = compose.waitUntil(20_000) { compose.waitForIdle(); isTrue() }
    private fun waitFor(text: String) = until { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** Coming back as a new comment, it would show on the page the client reads. */
    @Test fun `a reply is still a reply once the phone is turned`() {
        val sent = CopyOnWriteArrayList<String>()
        Samples.onRequest = { if (it.method == "POST" && it.path.endsWith("/comments")) sent += it.body }
        val screen = StateRestorationTester(compose)
        screen.setContent { Foundry(app) }
        compose.waitForIdle()
        app.pending = AppRequest.Page(DocumentCommentsRoute("d1"), Tab.HOME)
        waitFor("Reply")
        compose.onAllNodes(hasText("Reply")).onFirst().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Between us")
        screen.emulateSavedInstanceStateRestore()
        waitFor("Reply to Mia Hart")
        compose.onNode(hasText("Add")).assertIsEnabled().performClick()
        until { sent.isNotEmpty() }
        assertTrue(sent.single(), "\"parentId\":\"c1\"" in sent.single())
    }

    @Test fun `a reply to a comment that can't be found isn't offered as a comment`() {
        val thread = FoundryJson.decodeFromString<DocumentRemark>(
            """{"id":"c1","authorKind":"PUBLIC","authorName":"Mia Hart","body":"Later?","status":"OPEN","createdAt":"2026-12-20T09:30:00.000Z"}""",
        )
        assertEquals(CommentTarget("c1", thread), CommentTarget.of("c1", listOf(thread)))
        listOf<List<DocumentRemark>?>(null, emptyList()).forEach { threads ->
            val lost = CommentTarget.of("c1", threads)
            assertTrue(lost.isReply && lost.parentId == "c1" && !lost.canAdd)
        }
        assertTrue(CommentTarget.of(NEW_COMMENT, null).let { it.canAdd && !it.isReply })
    }

    @Test fun `only what was sent leaves the reply box`() {
        val model = WikiModel(app, "tidewater")
        Samples.onRequest = { if (it.method == "POST" && it.path.endsWith("/comments")) gate.await(20, TimeUnit.SECONDS) }
        compose.setContent { FoundryTheme { CompositionLocalProvider(LocalApp provides app) { ReplyBar(model, "r1") {} } } }
        compose.onNode(hasSetTextAction()).performTextInput("On it")
        compose.onNodeWithContentDescription("Send").performClick()
        until { model.sendingTo.isNotEmpty() }
        compose.onNode(hasSetTextAction()).performTextInput(", back soon")
        gate.countDown()
        until { model.sendingTo.isEmpty() && model.sentReply == null }
        assertNull(model.error)
        compose.onNode(hasSetTextAction() and hasText(", back soon")).assertExists()
        assertTrue(compose.onAllNodes(hasText("On it", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    /** A heartbeat has no type and no address, which aren't what a new monitor starts with. */
    @Test fun `a half-filled form comes back as it was`() {
        fun <T> again(saver: Saver<T, String>, value: T): T? = saver.restore(with(saver) { SaverScope { true }.save(value)!! })
        val heartbeat = WikiMonitorDraft("Nightly", type = null, target = null)
        assertEquals(heartbeat, again(savedForm<WikiMonitorDraft>(), heartbeat))
        assertNull(again(savedForm<WikiRelease?>(), null))
    }

    @Test fun `a message stays up long enough to read`() {
        val host = SnackbarHostState()
        var text by mutableStateOf<String?>("You\u2019re offline.")
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalSnackbar provides host) { SnackbarMessage(text) { text = null } } }
        repeat(20) { compose.mainClock.advanceTimeByFrame() }
        assertEquals("You\u2019re offline.", host.currentSnackbarData?.visuals?.message)
    }

    @Test fun `a refresh the person asked for says when it fails`() = runBlocking {
        val library = DocumentLibrary(ApplicationProvider.getApplicationContext())
        library.refresh()
        Samples.failing = setOf("api/proposals")
        library.refresh()
        assertNull(library.message)
        library.refresh(asked = true)
        assertNotNull(library.message)
        assertTrue(library.documents.valueOrNull!!.isNotEmpty())
    }

    @Test fun `a document's own page puts the list right`() = runBlocking {
        val library = DocumentLibrary(ApplicationProvider.getApplicationContext())
        library.refresh()
        library.setStatus("d1", Status.ACCEPTED)
        library.page("d1").load()
        assertEquals(Status.SENT, library.find("d1")?.status)
    }

    @Test fun `invoices stay when they can't be read just now`() = runBlocking {
        val model = WikiModel(app, "tidewater")
        model.load()
        assertNotNull(model.invoices)
        Samples.failing = setOf("api/clients/tidewater/wiki/invoices")
        model.load()
        assertNotNull(model.invoices)
        assertNotNull(model.error)
        assertFalse(model.sections.isEmpty())
    }
}
