package uk.co.gitwork.foundry

import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.News
import uk.co.gitwork.foundry.core.model.NoticeAction
import uk.co.gitwork.foundry.core.model.NoticeButton
import uk.co.gitwork.foundry.core.model.NoticeCategory
import uk.co.gitwork.foundry.core.model.PushConfig
import uk.co.gitwork.foundry.notifications.NoticeActions
import uk.co.gitwork.foundry.notifications.Notices
import uk.co.gitwork.foundry.notifications.Push
import uk.co.gitwork.foundry.samples.SampleRequest
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel
import java.time.Instant

/** What reaches the shade, and what its buttons do. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class NoticeTests {
    private val phone get() = ApplicationProvider.getApplicationContext<FoundryApp>()
    private val manager get() = phone.getSystemService(NotificationManager::class.java)
    private val shown get() = manager.activeNotifications.filter { it.id == Notices.ID }
    private val sent = mutableListOf<SampleRequest>()

    private fun push(category: String, type: String, id: String, vararg more: Pair<String, String>) = News.of(mapOf(
        "kind" to "x", "title" to "Something", "body" to "Words", "path" to "/app", "notificationId" to "row-$id", "event" to "x",
        "category" to category, "targetType" to type, "targetId" to id, "clientSlug" to "harbour-health",
    ) + more, Instant.now())!!

    @Before fun signIn() {
        onMain { Samples.signIn!!(AppModel(phone)) }
        Notices.start(phone, isClient = false)
        Samples.onRequest = { if (it.method != "GET") synchronized(sent) { sent += it } }
    }
    @After fun done() { Samples.onRequest = {}; Samples.failing = emptySet() }

    @Test fun `the same thing pushed and then found is shown once`() {
        val news = push("LEAVE", "leave", "l1")
        onMain { Notices.show(phone, news); Notices.cancel(phone, news.key); Notices.show(phone, news) }
        assertEquals(0, shown.size)
    }

    @Test fun `decisions need the phone unlocked, and a reply doesn't`() {
        onMain { Notices.show(phone, push("LEAVE", "leave", "l1")); Notices.show(phone, push("TASK", "task", "t1", "senderName" to "Priya Shah")) }
        val leave = shown.single { it.tag == "row-l1" }.notification
        assertEquals(listOf("Approve", "Decline"), leave.actions.map { it.title.toString() })
        assertTrue(leave.actions.all { it.isAuthenticationRequired })
        assertEquals("Reason", leave.actions[1].remoteInputs.single().label)
        val task = shown.single { it.tag == "row-t1" }.notification
        assertEquals(listOf(false, true), task.actions.map { it.isAuthenticationRequired })
        assertEquals(Notification.VISIBILITY_PRIVATE, task.visibility)
    }

    @Test fun `a message is a conversation, on its own channel`() {
        onMain { Notices.show(phone, push("MESSAGE", "message", "m1", "senderName" to "Priya Shah")) }
        val notification = shown.single().notification
        assertEquals("messages", notification.channelId)
        assertEquals("Priya Shah", NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)!!.messages.single().person!!.name)
        assertTrue(ShortcutManagerCompat.getDynamicShortcuts(phone).any { it.id == notification.shortcutId })
    }

    @Test fun `several fold into one, which goes only with the last of them`() {
        val summaries = { manager.activeNotifications.count { it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 } }
        onMain { Notices.show(phone, push("LEAVE", "leave", "l1")) }
        assertEquals(0, summaries())
        onMain { Notices.show(phone, push("LEAVE", "leave", "l2")) }
        assertEquals(1, summaries())
        // A phone cancels everything under a summary with it, which this test's Android doesn't do.
        Notices.cancel(phone, "row-l1")
        assertEquals(1, summaries())
        Notices.cancel(phone, "row-l2")
        assertEquals(0, summaries())
    }

    @Test fun `a button is sent as the person signed in, and says why when it's refused`() {
        val leave = NoticeAction(NoticeCategory.LEAVE, "l1")
        assertNull(onMain { NoticeActions.run(phone, leave, NoticeButton.DECLINE, "Launch week") })
        assertEquals("api/backstage/leave/l1/reject" to """{"note":"Launch week"}""", sent.single().let { it.path to it.body })
        Samples.failing = setOf("api/backstage/leave/l1/approve")
        assertNotNull(onMain { NoticeActions.run(phone, leave, NoticeButton.APPROVE, null) })
        assertEquals("A client's button without a client signed in", ApiError.SignedOut, onMain { NoticeActions.run(phone, NoticeAction(NoticeCategory.CLIENT_CARD, "c1", "harbour-health"), NoticeButton.APPROVE, null) })
    }

    @Test fun `a push for someone else is dropped`() {
        assertTrue(Push.isFor(phone, push("LEAVE", "leave", "l1"), "x"))
        assertFalse(Push.isFor(phone, push("CLIENT_REQUEST", "request", "r1"), "client-mention"))
        phone.api.credentials.clear()
        assertFalse(Push.isFor(phone, push("LEAVE", "leave", "l1"), "x"))
    }

    @Test fun `signing out tells Foundry to stop, and keeps nothing`() {
        Push.keep(phone, Push.Kept(PushConfig(true, "p", "a", "k", "s"), token = "address"))
        assertTrue(Push.isOn(phone))
        val goodbye = Push.farewell(phone)!!
        phone.api.credentials.clear()
        assertNull(Push.kept(phone))
        onMain { goodbye() }
        assertEquals(Triple("DELETE", "api/devices/me", """{"token":"address"}"""), sent.single().let { Triple(it.method, it.path, it.body) })
        assertNull(Push.farewell(phone))
    }
}
