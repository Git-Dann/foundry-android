package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.model.DevicesApi
import uk.co.gitwork.foundry.core.model.FoundryNotification
import uk.co.gitwork.foundry.core.model.News
import uk.co.gitwork.foundry.core.model.NewsKind
import uk.co.gitwork.foundry.core.model.NoticeAction
import uk.co.gitwork.foundry.core.model.NoticeButton
import uk.co.gitwork.foundry.core.model.NoticeCategory
import uk.co.gitwork.foundry.core.model.PushConfig
import uk.co.gitwork.foundry.core.model.ShownNews
import java.time.Instant

/** What a notification says, and what its buttons send. */
class NoticeActionTests {
    private val portal = WikiDoor.Client("share-token")
    private fun action(category: NoticeCategory, slug: String? = "harbour") = NoticeAction(category, "id/1", slug)
    private fun sends(category: NoticeCategory, button: NoticeButton, words: String?, method: HttpMethod, path: String, vararg body: Pair<String, String>) {
        val request = action(category).request(button, words, portal)!!
        assertEquals("$category $button", method to path, request.method to request.path)
        assertEquals("$category $button", body.toMap(), request.sent.mapValues { (it.value as JsonPrimitive).content })
    }

    @Test fun `each button is the call the server expects`() {
        val post = HttpMethod.POST
        sends(NoticeCategory.LEAVE, NoticeButton.APPROVE, null, post, "api/backstage/leave/id%2F1/approve")
        sends(NoticeCategory.LEAVE, NoticeButton.DECLINE, " Too busy ", post, "api/backstage/leave/id%2F1/reject", "note" to "Too busy")
        sends(NoticeCategory.EXPENSE, NoticeButton.APPROVE, null, post, "api/backstage/expenses/id%2F1/review", "status" to "APPROVED", "onlyIfPending" to "true")
        sends(NoticeCategory.EXPENSE, NoticeButton.REJECT, "No receipt", post, "api/backstage/expenses/id%2F1/review", "status" to "REJECTED", "note" to "No receipt", "onlyIfPending" to "true")
        sends(NoticeCategory.TASK, NoticeButton.REPLY, "On it", post, "api/tasks/id%2F1/comments", "body" to "On it")
        sends(NoticeCategory.TASK, NoticeButton.DONE, null, HttpMethod.PATCH, "api/tasks/id%2F1", "status" to "DONE")
        sends(NoticeCategory.REQUEST, NoticeButton.REPLY, "Yes", post, "api/clients/harbour/wiki/intake-items/id%2F1/comments", "body" to "Yes")
        sends(NoticeCategory.REQUEST, NoticeButton.MAKE_TASK, null, post, "api/clients/harbour/wiki/intake-items/id%2F1/promote")
        sends(NoticeCategory.MESSAGE, NoticeButton.REPLY, "Yes", post, "api/messages/id%2F1/reply", "body" to "Yes")
        sends(NoticeCategory.MONITOR, NoticeButton.ACKNOWLEDGE, null, post, "api/clients/harbour/wiki/monitors/incidents/id%2F1", "action" to "acknowledge")
        sends(NoticeCategory.CLIENT_CARD, NoticeButton.APPROVE, null, post, "api/wiki/share-token/board/tasks/id%2F1/feedback", "kind" to "approved")
        sends(NoticeCategory.CLIENT_CARD, NoticeButton.REPLY, "Bigger", post, "api/wiki/share-token/board/tasks/id%2F1/feedback", "kind" to "comment", "body" to "Bigger")
        sends(NoticeCategory.CLIENT_REQUEST, NoticeButton.REPLY, "Yes", post, "api/wiki/share-token/intake-items/id%2F1/comments", "body" to "Yes")
        val release = action(NoticeCategory.CLIENT_RELEASE).request(NoticeButton.APPROVE, null, portal)!!
        assertEquals("api/wiki/share-token/changelog/approve", release.path)
        assertEquals("id/1", (release.sent.getValue("ids").jsonArray.single() as JsonPrimitive).content)
    }

    @Test fun `a button it hasn't got, or one with nothing typed, sends nothing`() {
        assertNull(action(NoticeCategory.LEAVE).request(NoticeButton.DECLINE, "  "))
        assertNull(action(NoticeCategory.MESSAGE).request(NoticeButton.APPROVE))
        assertNull(action(NoticeCategory.CLIENT_CARD).request(NoticeButton.APPROVE))
        assertEquals(emptyList<NoticeButton>(), action(NoticeCategory.MONITOR, slug = null).buttons)
        assertEquals(emptyList<NoticeButton>(), action(NoticeCategory.DISPATCH_WORK).buttons)
    }

    @Test fun `decisions need the phone unlocked`() {
        val open = NoticeButton.entries.filter { !it.needsUnlock }
        assertEquals(listOf(NoticeButton.REPLY, NoticeButton.ACKNOWLEDGE), open)
        assertFalse(NoticeButton.REPLY.isRepeatable)
    }

    private fun row(action: String) = read<FoundryNotification>(
        """{"id":"n1","event":"tasks.commented","title":"T","body":null,"count":1,"read":false,"actionUrl":"/app","updatedAt":"2027-01-04T09:00:00.000Z","action":$action}""",
    ).action

    @Test fun `the bell's action is read, and one it can't read is no action`() {
        assertEquals(NoticeAction(NoticeCategory.TASK, "t1"), row("""{"category":"TASK","target":{"type":"task","id":"t1"}}"""))
        assertEquals("harbour", row("""{"category":"MONITOR","target":{"type":"incident","id":"i1","clientSlug":"harbour"}}""")?.clientSlug)
        assertNull(row("null"))
        assertNull(row("""{"category":"LATER","target":{"type":"thing","id":"x"}}"""))
        assertNull(row("""{"category":"TASK","target":{"type":"leave","id":"x"}}"""))
        assertNull(row("\"TASK\""))
    }

    private val sent = Instant.parse("2027-01-04T09:00:00Z")
    private val push = mapOf(
        "kind" to "notification", "title" to "Mia commented", "body" to "Looks good", "path" to "/app/portal/harbour/tasks?task=t1", "notificationId" to "n1",
        "event" to "tasks.commented", "category" to "TASK", "targetType" to "task", "targetId" to "t1", "senderName" to "Mia", "senderAvatarUrl" to "https://example.com/a.png", "level" to "active",
    )

    @Test fun `a push is read from its words`() {
        val news = News.of(push, sent)!!
        assertEquals("n1", news.key)
        assertEquals(NoticeAction(NoticeCategory.TASK, "t1"), news.action)
        assertEquals("Mia" to "https://example.com/a.png", news.senderName to news.senderPhoto)
        assertEquals(NewsKind.FOR_YOU, news.kind)
        assertNull(News.of(push - "title", sent))
        // Neither of these could be trusted, so neither is kept.
        assertNull(News.of(push + ("senderAvatarUrl" to "http://example.com/a.png"), sent)!!.senderPhoto)
        assertNull(News.of(push + ("path" to "https://example.com"), sent)!!.path)
    }

    @Test fun `each arrives on the right channel`() {
        fun kind(vararg fields: Pair<String, String>) = News.of(push + fields, sent)!!.kind
        assertEquals(NewsKind.OUTAGE, kind("event" to "clients.monitor_alert", "level" to "time-sensitive"))
        assertEquals(NewsKind.FOR_YOU, kind("event" to "clients.monitor_alert", "level" to "active"))
        assertEquals(NewsKind.DIGEST, kind("event" to "hr.weekly_digest", "level" to "passive"))
        assertEquals(NewsKind.MESSAGE, kind("category" to "MESSAGE", "targetType" to "message"))
    }

    @Test fun `news without a bell row still has a name of its own`() {
        assertEquals("TASK:t1", News.of(push - "notificationId", sent)!!.key)
        assertEquals("request:r1", News.of(mapOf("kind" to "client-mention", "title" to "A reply", "requestId" to "r1"), sent)!!.key)
    }

    @Test fun `the same news isn't shown twice, and the same row happening again is`() {
        val news = News.of(push, sent)!!
        val shown = ShownNews.parse(ShownNews().adding(news, sent.plusSeconds(2)).toString())
        assertTrue(shown.covers(news))
        assertTrue(shown.covers(news.copy(at = sent.plusSeconds(1))))
        assertFalse(shown.covers(news.copy(at = sent.plusSeconds(60))))
        assertFalse(shown.covers(news.copy(id = "n2")))
        assertFalse(shown.covers(news.copy(id = null)))
    }

    @Test fun `a push with no bell row is still shown once, and the row that covers it isn't news`() {
        val news = News.of(push - "notificationId", sent)!!
        assertNull(news.id)
        val shown = ShownNews.parse(ShownNews().adding(news, sent.plusSeconds(2)).toString())
        assertTrue(shown.covers(news))
        assertFalse("The next one about the same thing", shown.covers(news.copy(at = sent.plusSeconds(60))))
        assertTrue(shown.covers(news.copy(id = "row")))
        assertFalse(shown.covers(news.copy(id = "row", at = sent.plusSeconds(60))))
        assertFalse(shown.covers(news.copy(id = "row", event = "something.else")))
    }

    @Test fun `only so many are remembered, newest first`() {
        val all = (1..150).fold(ShownNews()) { shown, n -> shown.adding(News.of(push + ("notificationId" to "n$n"), sent)!!, sent.plusSeconds(n.toLong())) }
        assertEquals(100, all.toString().lines().size)
        assertTrue(all.covers(News.of(push + ("notificationId" to "n150"), sent)!!))
        assertFalse(all.covers(News.of(push + ("notificationId" to "n1"), sent)!!))
    }

    @Test fun `a phone registers through its own door`() {
        val team = DevicesApi.register("fcm", "7", "1.0", null)
        assertEquals("api/devices/register", team.path)
        assertEquals("android" to "production", team.sent.text("platform") to team.sent.text("environment"))
        assertEquals("api/wiki/share-token/devices", DevicesApi.forget("fcm", portal).path)
        assertEquals("api/wiki/share-token/devices/android-config", DevicesApi.pushConfig(portal).path)
        assertFalse(read<PushConfig>("""{"configured":false}""").isUsable)
        assertFalse(read<PushConfig>("""{"configured":true,"projectId":"p"}""").isUsable)
        assertTrue(PushConfig(true, "p", "a", "k", "s").isUsable)
    }
}
