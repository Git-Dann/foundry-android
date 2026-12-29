package uk.co.gitwork.foundry

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import uk.co.gitwork.foundry.core.model.NeedsYouHold
import uk.co.gitwork.foundry.home.HomeModel
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Home reads itself again all the time, and must never put back what the person has just cleared. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class HomeRefreshTests {
    private val reads = AtomicInteger()
    private val changes = AtomicInteger()
    private val gate = CountDownLatch(1)

    @After fun usual() { Samples.onRequest = {}; Samples.failing = emptySet(); gate.countDown() }

    private fun until(what: String, isTrue: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!isTrue()) {
            check(System.nanoTime() < end) { "Waited too long for: $what" }
            ShadowLooper.idleMainLooper()
            Thread.sleep(5)
        }
    }

    /** Home, read once, with the reads and changes after that counted and either one held at [gate]. */
    private fun home(holdsReads: Boolean): HomeModel {
        val app = AppModel(ApplicationProvider.getApplicationContext<FoundryApp>())
        val signedIn = CountDownLatch(1)
        Thread { runBlocking { Samples.signIn!!(app) }; signedIn.countDown() }.start()
        until("signing in") { signedIn.count == 0L && app.me != null }
        val model = HomeModel(app)
        model.reload()
        until("the first read") { model.needsYou.valueOrNull != null && !model.isRefreshing }
        Samples.onRequest = { request ->
            val isRead = request.method == "GET" && request.path == "api/hq/needs-you"
            val isChange = request.path == "api/hq/needs-you/state"
            if (if (holdsReads) isRead && reads.get() == 0 else isChange) { if (isRead) reads.incrementAndGet(); gate.await(20, TimeUnit.SECONDS) }
            else if (isRead) reads.incrementAndGet()
            if (isChange) changes.incrementAndGet()
        }
        return model
    }

    @Test fun `an answer older than a change is thrown away and asked for again at once`() {
        val model = home(holdsReads = true)
        val item = model.needsYou.valueOrNull!!.open.first { it.canHold }
        model.reload()
        until("the read to start") { reads.get() == 1 }
        model.hold(item, NeedsYouHold.Dismiss)
        until("the change to be sent") { changes.get() == 1 }
        ShadowLooper.idleMainLooper()
        gate.countDown()
        until("a second read") { reads.get() == 2 && !model.isRefreshing }
    }

    /** An alarm from an old copy isn't news: it may have cleared long ago. */
    @Test fun `the opening line only states what was read recently`() {
        val model = home(holdsReads = false)
        val now = Instant.now()
        assertTrue(model.brief(now, emptyList())!!.contains("is down"))
        assertFalse(model.brief(now.plusSeconds(16 * 60), emptyList()).orEmpty().contains("is down"))
        Samples.failing = setOf("api/hq/needs-you")
        model.reload()
        until("the failed read") { model.failing.isNotEmpty() && !model.isRefreshing }
        assertFalse(model.brief(now, emptyList()).orEmpty().contains("is down"))
    }

    @Test fun `an answer that lands while a change is still being sent does not undo it`() {
        val model = home(holdsReads = false)
        val item = model.needsYou.valueOrNull!!.open.first { it.canHold }
        model.hold(item, NeedsYouHold.Dismiss)
        model.reload()
        until("the read to finish") { reads.get() == 1 && !model.isRefreshing }
        assertTrue(model.needsYou.valueOrNull!!.open.none { it.id == item.id })
        gate.countDown()
        until("Home to be read again once it's in") { reads.get() == 2 && !model.isRefreshing }
        assertEquals(1, changes.get())
    }
}
