package uk.co.gitwork.foundry

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import uk.co.gitwork.foundry.backstage.BackstageModel
import uk.co.gitwork.foundry.clients.ClientFactsRoute
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.Prefs
import uk.co.gitwork.foundry.shell.AppRequest
import uk.co.gitwork.foundry.shell.BackstageRoute
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.shell.Tab
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** What someone typed or changed in Clients and Backstage is still there after a turn of the phone, a slip or a refusal. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class KeptTests {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app by lazy { AppModel(ApplicationProvider.getApplicationContext<FoundryApp>()) }

    @After fun usual() { Samples.failing = emptySet(); Samples.onRequest = {} }

    private fun signIn() = runBlocking {
        app.prefs.set(Prefs.WELCOMED, true)
        Samples.signIn!!(app)
    }

    private fun open(route: Route, tab: Tab): StateRestorationTester {
        signIn()
        val phone = StateRestorationTester(compose)
        phone.setContent { Foundry(app) }
        settle()
        app.pending = AppRequest.Page(route, tab)
        settle()
        return phone
    }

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

    private fun tap(text: String) { compose.onAllNodes(hasText(text) and hasClickAction()).onLast().performClick(); settle() }
    private fun press(description: String) { compose.onAllNodes(hasContentDescription(description, substring = true)).onFirst().performClick(); settle() }
    /** The phone's Back, in the sheet's own window. */
    private fun back() { compose.runOnUiThread { (ShadowDialog.getShownDialogs().last { it.isShowing } as ComponentDialog).onBackPressedDispatcher.onBackPressed() }; settle() }
    private fun shows(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun type(field: String, words: String) { compose.onNode(hasSetTextAction() and hasText(field)).performTextInput(words); settle() }

    @Test fun `an expense being typed is still there after the phone is turned`() {
        val phone = open(BackstageRoute(), Tab.HOME)
        press("New")
        tap("Add expense")
        type("Amount", "12.50")
        phone.emulateSavedInstanceStateRestore()
        settle()
        assertTrue(shows("Add expense"))
        assertTrue(shows("12.50"))
    }

    @Test fun `back asks before it throws away why a client is being paused`() {
        open(ClientRoute("harbour-health", "Harbour Health"), Tab.CLIENTS)
        press("More")
        tap("Pause client")
        type("Why (optional)", "Budget on hold")
        back()
        assertTrue(shows("Discard your changes?"))
        tap("Keep editing")
        assertTrue(shows("Budget on hold"))
        back()
        tap("Discard")
        assertTrue(!shows("Budget on hold"))
    }

    @Test fun `a refused pause keeps the reason and says why`() {
        open(ClientRoute("harbour-health", "Harbour Health"), Tab.CLIENTS)
        press("More")
        tap("Pause client")
        type("Why (optional)", "Budget on hold")
        Samples.failing = setOf("api/clients/harbour-health/status")
        tap("Pause")
        assertTrue(shows("Couldn\u2019t pause it"))
        assertTrue(shows("Budget on hold"))
    }

    @Test fun `a client the list knows still says when its page did not load`() {
        Samples.failing = setOf("api/clients/harbour-health")
        open(ClientRoute("harbour-health", "Harbour Health"), Tab.CLIENTS)
        assertTrue(shows("Couldn\u2019t load this client"))
        Samples.failing = emptySet()
        tap("Try again")
        assertTrue(!shows("Couldn\u2019t load this client"))
    }

    @Test fun `a fact marked wrong on its own page is gone from the client`() {
        open(ClientRoute("harbour-health", "Harbour Health"), Tab.CLIENTS)
        val reads = AtomicInteger()
        Samples.onRequest = { if (it.method == "GET" && it.path == "api/clients/harbour-health/facts") reads.incrementAndGet() }
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Facts and decisions"))
        settle()
        tap("See all")
        val onItsPage = reads.get()
        press("Back")
        assertEquals(onItsPage + 1, reads.get())
    }

    @Test fun `a fact swiped away comes back and stays when Foundry refuses`() {
        open(ClientFactsRoute("harbour-health", "Harbour Health"), Tab.CLIENTS)
        val fact = "Reminders go by text message"
        val sent = AtomicInteger()
        Samples.onRequest = { if (it.method != "GET" && "/facts" in it.path) { sent.incrementAndGet(); Samples.failing = setOf(it.path) } }
        compose.onAllNodes(hasText(fact, substring = true)).onFirst().performTouchInput { swipeLeft() }
        settle()
        assertEquals(1, sent.get())
        compose.onAllNodes(hasText(fact, substring = true)).onFirst().assertIsDisplayed()
    }

    @Test fun `the Clients tab has leads and paused ones, and the pickers do not`() {
        signIn()
        runBlocking { app.clientBook.refreshAll() }
        val book = app.clientBook
        assertTrue(book.clients!!.isNotEmpty() && book.clients!!.all { it.status == "ACTIVE" })
        assertTrue(book.menu.all { it.status == "ACTIVE" })
        assertEquals(listOf("LEAD", "LEAD", "INACTIVE"), book.others!!.map { it.status })
        assertNotNull(book.find("atlas-freight"))
        assertNull(book.othersFailure)
    }

    @Test fun `a list read before a change is thrown away and read again`() {
        signIn()
        val model = BackstageModel(app).apply { reload() }
        settleUntil("the first read") { model.state.valueOrNull != null && Samples.asked.get() == Samples.answered.get() }
        val reads = AtomicInteger()
        val gate = CountDownLatch(1)
        Samples.onRequest = { request ->
            if (request.method == "GET" && request.path == "api/backstage/leave" && request.query["scope"] == "me" && reads.incrementAndGet() == 1) gate.await(20, TimeUnit.SECONDS)
        }
        model.reload()
        settleUntil("the read to start") { reads.get() == 1 }
        model.cancel(model.leave("l3")!!)
        gate.countDown()
        settleUntil("a second read") { reads.get() >= 2 }
    }

    private fun settleUntil(what: String, isTrue: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!isTrue()) {
            check(System.nanoTime() < end) { "Waited too long for: $what" }
            compose.waitForIdle()
            Thread.sleep(5)
        }
    }
}
