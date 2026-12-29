package uk.co.gitwork.foundry

import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.core.model.Agenda
import uk.co.gitwork.foundry.core.model.MonitorsApi
import uk.co.gitwork.foundry.core.model.NeedsYouAction
import uk.co.gitwork.foundry.core.model.NeedsYouApi
import uk.co.gitwork.foundry.core.model.NeedsYouItem
import uk.co.gitwork.foundry.core.model.SignedInUser
import uk.co.gitwork.foundry.core.model.Me
import uk.co.gitwork.foundry.core.model.me
import uk.co.gitwork.foundry.mywork.MyWorkApi
import uk.co.gitwork.foundry.mywork.MyWorkItem
import uk.co.gitwork.foundry.mywork.MyWorkStatus
import uk.co.gitwork.foundry.notes.NoteNotices
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.tiles.QuickTile
import uk.co.gitwork.foundry.widgets.Today
import uk.co.gitwork.foundry.widgets.WidgetKind
import uk.co.gitwork.foundry.widgets.WidgetState
import uk.co.gitwork.foundry.widgets.Widgets
import uk.co.gitwork.foundry.widgets.widgetAction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class WidgetTests {
    private val phone get() = ApplicationProvider.getApplicationContext<FoundryApp>()

    @Test fun `a widget draws what the app kept, and nothing once they've signed out`() {
        val app = AppModel(phone)
        run {
            Samples.signIn!!(app)
            phone.api.me()
            phone.api.send(NeedsYouApi.inbox())
            phone.api.send(MyWorkApi.snapshot())
        }
        suspend fun needsYou() = Widgets.read(phone, WidgetKind.NEEDS_YOU) { Widgets.kept(phone, NeedsYouApi.inbox()) }
        suspend fun toDos() = Widgets.read(phone, WidgetKind.TODAY) { Widgets.kept(phone, MyWorkApi.snapshot()) }
        assertTrue(run { needsYou() } is WidgetState.Ready)
        assertTrue(run { toDos() } is WidgetState.Ready)

        app.signOut()
        until { phone.api.credentials.current() == null }

        assertEquals(WidgetState.SignedOut, run { needsYou() })
        assertEquals(WidgetState.SignedOut, run { toDos() })
        assertNull(run { phone.api.cached(MyWorkApi.snapshot()) })
        assertTrue(Widgets.steps.value.isEmpty())
    }

    @Test fun `nothing kept yet is loading, never empty`() {
        val app = AppModel(phone)
        run { Samples.signIn!!(app); phone.api.me() }
        assertEquals(WidgetState.Loading, run { Widgets.read(phone, WidgetKind.MONITORS) { Widgets.kept(phone, MonitorsApi.board()) } })
    }

    @Test fun `widgets and tiles follow the role`() {
        fun me(role: String, vararg permissions: String) = Me.provisional(SignedInUser(id = "u", email = "a@example.com", name = "A", role = role, permissions = permissions.toList()))
        assertEquals(WidgetKind.entries, WidgetKind.entries.filter { it.isFor(me("STAFF", "monitors", "clients")) })
        assertEquals(listOf(WidgetKind.NEEDS_YOU, WidgetKind.TODAY), WidgetKind.entries.filter { it.isFor(me("DEVELOPER", "clients")) })
        assertEquals(emptyList<WidgetKind>(), WidgetKind.entries.filter { it.isFor(me("GUEST", "monitors", "clients")) })
        assertEquals(listOf(QuickTile.RECORD), QuickTile.entries.filter { it.isFor(me("STAFF")) })
        assertEquals(QuickTile.entries, QuickTile.entries.filter { it.isFor(me("STAFF", "clients")) })
    }

    @Test fun `a button is offered only for what one tap can do`() {
        fun item(vararg actions: NeedsYouAction) = NeedsYouItem("1", "monitors", NeedsYouItem.Severity.WARN, "Down", actions = actions.toList())
        assertEquals(NeedsYouAction.Acknowledge("a", "b"), item(NeedsYouAction.PostUpdate("a", "b"), NeedsYouAction.Acknowledge("a", "b")).widgetAction)
        assertNull(item(NeedsYouAction.PostUpdate("a", "b")).widgetAction)
        assertNull(item(NeedsYouAction.ForemanDismiss("a")).widgetAction)
    }

    @Test fun `today is what's left of it`() {
        val day = LocalDate.of(2026, 11, 3)
        fun at(hour: Int) = day.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant()
        fun event(id: String, from: Int, to: Int, allDay: Boolean = false) = AgendaEvent(id, id, at(from), at(to), allDay)
        val agenda = Agenda(true, null, listOf(event("later", 15, 16), event("over", 9, 10), event("now", 11, 13), event("holiday", 0, 23, allDay = true)))
        val items = listOf(
            MyWorkItem("today", "today", dueDate = "2026-11-03"), MyWorkItem("late", "late", dueDate = "2026-11-01"), MyWorkItem("tomorrow", "tomorrow", dueDate = "2026-11-04"),
            MyWorkItem("done", "done", dueDate = "2026-11-03", status = MyWorkStatus.DONE, completedAt = at(10).toString()), MyWorkItem("some day", "some day"),
        )
        val today = Today.of(agenda, items, at(12), day)
        assertEquals(listOf("now", "later"), today.meetings.map { it.id })
        assertEquals(listOf("late", "today", "done"), today.toDos.map { it.id })
        assertFalse(Today.of(Agenda(false, "Connect Google", emptyList()), emptyList(), Instant.now(), day).isCalendarConnected)
    }

    @Test @Config(sdk = [36]) fun `a transcript's progress is a Live Update`() {
        NoteNotices.start(phone)
        val shown = NoteNotices.working(phone, NoteNotices.TRANSCRIBING, "Transcribing", "Weekly call", 42).notification
        assertEquals("android.app.Notification\$ProgressStyle", shown.extras.getString(NotificationCompat.EXTRA_TEMPLATE))
        assertEquals("42%", shown.shortCriticalText)
        assertTrue(shown.extras.getBoolean(NotificationCompat.EXTRA_REQUEST_PROMOTED_ONGOING))
        assertEquals(42, NotificationCompat.ProgressStyle.extractStyleFromNotification(shown).let { (it as NotificationCompat.ProgressStyle).progress })
        assertTrue(phone.getSystemService(NotificationManager::class.java).activeNotifications.isEmpty())
    }

    /** Lets the phone's main thread work while waiting for it, as it does outside a test. */
    private fun <T> run(work: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.Default).async { withContext(Dispatchers.Main) { work() } }
        until { result.isCompleted }
        return runBlocking { result.await() }
    }

    private fun until(done: () -> Boolean) {
        repeat(500) {
            ShadowLooper.idleMainLooper()
            if (done()) return
            Thread.sleep(10)
        }
        error("Still waiting after five seconds")
    }
}
