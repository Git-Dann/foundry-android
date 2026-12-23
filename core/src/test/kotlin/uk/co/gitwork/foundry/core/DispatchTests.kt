package uk.co.gitwork.foundry.core

import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.ServerSentEvent
import uk.co.gitwork.foundry.core.api.ServerSentEventParser
import uk.co.gitwork.foundry.core.model.DispatchActionCard
import uk.co.gitwork.foundry.core.model.DispatchApi
import uk.co.gitwork.foundry.core.model.DispatchCitation
import uk.co.gitwork.foundry.core.model.DispatchConversation
import uk.co.gitwork.foundry.core.model.DispatchEvent
import uk.co.gitwork.foundry.core.model.DispatchQuestion
import uk.co.gitwork.foundry.core.model.DispatchTimelineItem
import uk.co.gitwork.foundry.core.model.Me

/** Dispatch's answer stream. Splitting it into lines is the client's job (see DispatchAskTests). */
class DispatchStreamTests {
    private fun events(stream: String): List<ServerSentEvent> {
        val parser = ServerSentEventParser()
        return stream.removeSuffix("\n").split("\n").mapNotNull(parser::feed)
    }

    @Test fun `an event ends at a blank line, with its name and data`() {
        val events = events("event: text\ndata: {\"delta\":\"Hel\"}\n\nevent: text\ndata: {\"delta\":\"lo\"}\n\n")
        assertEquals(listOf("text", "text"), events.map { it.event })
        assertEquals(listOf(DispatchEvent.Text("Hel"), DispatchEvent.Text("lo")), events.map { DispatchEvent.of(it) })
    }

    @Test fun `comments are skipped and several data lines join with a newline`() {
        assertEquals(listOf(ServerSentEvent("message", "one\ntwo")), events(": keep-alive\n\ndata: one\ndata: two\n\n"))
    }

    @Test fun `action cards, sources and a client switch decode`() {
        fun of(event: String, data: String) = DispatchEvent.of(ServerSentEvent(event, data))
        assertEquals(
            DispatchEvent.Action(DispatchActionCard("a1", "create_task", "Create a task", listOf("Fix login", "Due Fri"))),
            of("action", """{"id":"a1","kind":"create_task","title":"Create a task","lines":["Fix login","Due Fri"]}"""),
        )
        assertEquals(
            DispatchEvent.Sources(listOf(DispatchCitation("task", "t1", "Fix login", "/app/x"))),
            of("sources", """[{"kind":"task","id":"t1","label":"Fix login","href":"/app/x"}]"""),
        )
        assertEquals(DispatchEvent.Client("bright", "Bright Harbour"), of("client", """{"slug":"bright","name":"Bright Harbour"}"""))
    }

    @Test fun `an event this version doesn't know, or bad data, is ignored rather than fatal`() {
        assertEquals(DispatchEvent.Unknown("reasoning"), DispatchEvent.of(ServerSentEvent("reasoning", "{}")))
        assertEquals(DispatchEvent.Unknown("text"), DispatchEvent.of(ServerSentEvent("text", "not json")))
        assertEquals(DispatchEvent.Unknown("text"), DispatchEvent.of(ServerSentEvent("text", "[1]")))
    }

    @Test fun `a question leaves out what it doesn't set, as the server's strict schema needs`() {
        val sent = DispatchApi.ask(DispatchQuestion("What's late?", clientSlug = "bright", timeZone = "Europe/London")).sent
        assertEquals(setOf("question", "clientSlug", "timeZone"), sent.keys)
    }

    @Test fun `a stored conversation reads as questions, answers and actions`() {
        val conversation = read<DispatchConversation>(
            """
            {"id":"c1","title":"Late work","client":{"id":"x","slug":"bright","name":"Bright Harbour"},"timeline":[
              {"type":"question","text":"What's late?","at":"2026-12-22T10:00:00.000Z"},
              {"type":"answer","text":"Two tasks.","at":"2026-12-22T10:00:05.000Z"},
              {"type":"action","id":"a1","kind":"create_task","title":"Create a task","lines":[],"status":"done","message":"Created.","at":"2026-12-22T10:01:00.000Z"}]}
            """,
        )
        assertEquals(3, conversation.timeline.size)
        assertEquals("What's late?", (conversation.timeline[0] as DispatchTimelineItem.Question).text)
        assertEquals("done", (conversation.timeline[2] as DispatchTimelineItem.Action).record.status)
    }
}

/** /api/me */
class MeTests {
    @Serializable data class Envelope(val me: Me)

    @Test fun `decodes what the server sends, extra fields and all`() {
        val me = read<Envelope>(
            """
            {"me":{"id":"u1","email":"dev@example.com","name":null,"avatarUrl":null,"role":"STAFF","roleLabel":"Developer",
            "permissions":["clients","dispatch.use"],"hrCoversEveryone":false,"dashboard":null,"myDashboard":null,
            "showDevRates":false,"docsBackupEnabled":false,"workspaceModules":["clients","proposals"],"workspaceSlug":"gitwork",
            "isPlatformAdmin":false,"home":{"preset":"team","blocks":["today","my-day","a-block-from-the-future"],"tabs":false,"own":false},
            "workspace":{"id":"w1","slug":"gitwork","name":"Gitwork","productName":"Foundry","isGitwork":true,"accentHex":null,
            "logoLightUrl":null,"logoDarkUrl":null,"markUrl":null}}}
            """,
        ).me
        assertEquals("dev@example.com", me.displayName)
        assertEquals(3, me.home.blocks.size)
        assertTrue(me.canUseDispatch)
        assertTrue(me.hasProduct("clients"))
        assertFalse(me.hasProduct("pulse"))
        assertFalse(me.isAdmin)
    }
}
