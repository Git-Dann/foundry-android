package uk.co.gitwork.foundry.core

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.ResponseCache
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import uk.co.gitwork.foundry.core.model.AtlasApi
import uk.co.gitwork.foundry.core.model.AtlasDirectory
import uk.co.gitwork.foundry.core.model.AtlasEvidence
import uk.co.gitwork.foundry.core.model.AtlasGlobe
import uk.co.gitwork.foundry.core.model.AtlasPrompt
import uk.co.gitwork.foundry.core.model.AtlasReply
import uk.co.gitwork.foundry.core.model.AtlasSource
import uk.co.gitwork.foundry.core.model.AtlasSpin
import uk.co.gitwork.foundry.core.model.HomeBrief
import uk.co.gitwork.foundry.core.model.MonitorBoard
import uk.co.gitwork.foundry.core.model.NeedsYou
import uk.co.gitwork.foundry.core.model.atlas
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

class AtlasTests {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `reads the directory`() {
        val reply = read<AtlasReply>(
            """{"state":"directory","online":true,"through":"2026-12-28T10:00:00.000Z","limited":false,"business":true,"sources":["meeting","page","wiki","carrier-pigeon"],
            "clients":[{"slug":"a","name":"A","created":3,"done":5,"open":2,"linked":true},{"slug":"b","name":"B","created":9,"done":1,"open":4,"linked":false}]}""",
        )
        val directory = (reply as AtlasReply.Directory).directory
        assertEquals("falling behind first", listOf("b", "a"), directory.byPressure.map { it.slug })
        assertEquals("wikis and pages are Foundry; an unknown source is left off", listOf(AtlasSource.FOUNDRY, AtlasSource.MEET), AtlasSource.read(directory.sources))
    }

    @Test fun `tells the states apart`() {
        assertEquals(AtlasReply.Waiting("q1"), read<AtlasReply>("""{"state":"waiting","id":"q1"}"""))
        assertEquals(AtlasReply.Unavailable, read<AtlasReply>("""{"state":"unavailable"}"""))
        assertEquals(AtlasReply.Evidence(emptyList()), read<AtlasReply>("""{"state":"ready","sources":[]}"""))
        assertEquals(
            "no readable date doesn't lose the passage", AtlasReply.Evidence(listOf(AtlasEvidence("slack", null, "t", "x"))),
            read<AtlasReply>("""{"state":"ready","sources":[{"type":"slack","date":"","title":"t","text":"x"}]}"""),
        )
    }

    @Test fun `the year compares whole recorded months only`() {
        fun month(start: String, until: String, created: Int, done: Int) = """{"start":"$start","until":"$until","mail":null,"created":$created,"done":$done,"clients":1}"""
        val months = listOf(
            month("2025-12-29", "2026-01-01", 0, 0), month("2026-01-01", "2026-02-01", 0, 0), month("2026-02-01", "2026-03-01", 4, 2),
            month("2026-03-01", "2026-04-01", 6, 7), month("2026-04-01", "2026-04-10", 1, 0),
        )
        val year = (read<AtlasReply>("""{"state":"ready","origin":"foundry","year":{"version":1,"through":"2026-04-10","boards":2,"months":$months}}""") as AtlasReply.Year).year
        assertEquals("months before the first record are unknown, not zero", "2026-02-01", year.recorded.first().start)
        assertEquals("the month still running isn't compared", "2026-02-01" to "2026-03-01", year.comparison!!.let { it.first.start to it.second.start })
        assertFalse(year.hasMail)
    }

    /** The route refuses a body with any other field, and any request that carries a cookie. */
    @Test fun `asks, waits for the Mac and sends exactly what the route takes`() = runTest {
        MockWebServer().use { server ->
            server.start()
            val api = client(server)
            server.enqueue(MockResponse(code = 202, body = """{"state":"waiting","id":"q1"}""", headers = okhttp3.Headers.headersOf("Set-Cookie", "session=1; Path=/")))
            server.enqueue(MockResponse(code = 202, body = """{"state":"waiting","id":"q1"}"""))
            server.enqueue(MockResponse(body = """{"state":"ready","sources":[]}"""))
            assertEquals(AtlasReply.Evidence(emptyList()), api.atlas(AtlasApi.ask("acme", "What did we agree?"), every = 1.milliseconds))
            val sent = List(3) { server.takeRequest() }
            assertEquals("/api/v1/atlas", sent[0].target)
            assertTrue(sent.all { it.headers["Cookie"] == null && it.headers["Origin"] == null })
            assertEquals("""{"action":"ask","client":"acme","question":"What did we agree?"}""", sent[0].body!!.utf8())
            assertEquals("""{"action":"result","id":"q1"}""", sent[2].body!!.utf8())
        }
    }

    /** Foundry holds one question a person at a time, for a minute and three quarters. */
    @Test fun `a look that fails gives the question up`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(code = 202, body = """{"state":"waiting","id":"q1"}"""))
            server.enqueue(MockResponse(code = 500, body = """{"error":"No."}"""))
            server.enqueue(MockResponse(body = """{"state":"cancelled"}"""))
            try { client(server).atlas(AtlasApi.ask("acme", "What?"), every = 1.milliseconds); fail("should have failed") } catch (_: ApiError) { }
            repeat(2) { server.takeRequest() }
            assertEquals("""{"action":"cancel","id":"q1"}""", server.takeRequest(5, TimeUnit.SECONDS)!!.body!!.utf8())
        }
    }

    @Test fun `stopping before the question has an id still gives it up`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(202).body("""{"state":"waiting","id":"q1"}""").headersDelay(300, TimeUnit.MILLISECONDS).build())
            server.enqueue(MockResponse(body = """{"state":"cancelled"}"""))
            val api = client(server)
            val asking = launch(Dispatchers.IO) { api.atlas(AtlasApi.ask("acme", "What?"), every = 1.milliseconds) }
            server.takeRequest(5, TimeUnit.SECONDS)
            asking.cancelAndJoin()
            assertEquals("""{"action":"cancel","id":"q1"}""", server.takeRequest(5, TimeUnit.SECONDS)!!.body!!.utf8())
        }
    }

    @Test fun `says the Mac is away in plain words`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(code = 503, body = """{"error":"offline"}"""))
            try { client(server).atlas(AtlasApi.directory()); fail("should have failed") } catch (error: ApiError) { assertEquals(AtlasApi.AWAY, error.message) }
        }
    }

    private fun client(server: MockWebServer) =
        ApiClient(server.url("/"), CredentialStore(InMemorySecretStore()).also { it.store(testToken()) }, ResponseCache(folder.newFolder()))

    private fun client(slug: String, open: Int = 1, linked: Boolean = false) = AtlasDirectory.Client(slug, slug.uppercase(), 1, 1, open, linked)
    private fun globe(count: Int) = AtlasGlobe(AtlasDirectory(online = true, clients = List(count) { client("c$it") }))

    @Test fun `everyone has a height of their own, clear of Atlas`() {
        for (count in listOf(2, 5, 12, 40)) {
            val heights = globe(count).clients.map { it.latitude }
            assertEquals(count, heights.toSet().size)
            assertTrue("none in the band where Atlas is", heights.none { it in -0.7..0.0 })
            if (count > 5) heights.zipWithNext().forEach { (a, b) -> assertTrue("neighbours pass over and under", abs(a - b) > 0.1) }
        }
    }

    @Test fun `a bigger picture means more open work`() {
        assertEquals("by area", listOf(0.5, 1.0, 0.0), AtlasGlobe(AtlasDirectory(online = true, clients = listOf(client("a", 25), client("b", 100), client("c", 0)))).clients.map { it.size })
        assertTrue(AtlasGlobe(AtlasDirectory(online = false, clients = emptyList())).clients.isEmpty())
    }

    @Test fun `choosing a client brings it to the front the short way`() {
        val globe = globe(12)
        val spin = AtlasSpin().apply { settle() }
        for (client in globe.clients + globe.clients.reversed()) {
            val before = spin.yaw
            spin.turnTo(client)
            repeat(240) { spin.step(1.0 / 60) }
            assertTrue(spin.isSettled)
            assertTrue(abs(spin.yaw - before) <= PI + 0.01)
            val at = spin.turned(client.at)
            assertTrue("in front, and below Atlas", abs(at.x) < 0.02 && at.z > 0.7 && at.y > 0.5)
        }
    }

    @Test fun `a flick coasts then drifts, and a held globe stays put`() {
        val spin = AtlasSpin().apply { settle() }
        spin.drag(0.4, 0.0)
        val held = spin.yaw
        spin.step(1.0 / 60)
        assertEquals(held, spin.yaw, 0.0)
        spin.release(5.0, 0.0)
        repeat(600) { spin.step(1.0 / 60) }
        assertTrue(spin.yaw > held + 1 && spin.isSettled)
        val before = spin.yaw
        spin.step(1.0 / 60)
        assertTrue("it never quite stops", spin.yaw > before)
        spin.step(3600.0)
        assertTrue("an hour in the background isn't an hour of turning", spin.yaw < before + 0.1)
    }

    @Test fun `the phone's model is given the best passages, whole, up to its limit`() {
        val passages = List(9) { AtlasEvidence("slack", Instant.parse("2026-12-10T09:00:00Z"), "general", "$it ".repeat(900)) }
        val prompt = AtlasPrompt.write("What was agreed?", "Acme", passages)
        assertTrue(prompt.length <= 8_000 && "[Slack, 2026-12-10] general\n0 0" in prompt && "\n8 8" !in prompt)
        assertEquals("nothing while it might be saying it can't", listOf("", "", "", "Tuesday."), listOf("", "NOT AN", "NOT ANSWERED.", " Tuesday. ").map(AtlasPrompt::shown))
    }

    @Test fun `only a client with a folder is joined to Drive`() {
        val globe = AtlasGlobe(AtlasDirectory(online = true, clients = listOf(client("a", linked = true), client("b")), sources = listOf("slack", "drive")))
        fun lit(selected: String?) = (globe.sources + globe.clients).filter { globe.isLit(it, selected) }.map { it.id }
        assertEquals(listOf("source:drive", "client:a"), lit("source:drive"))
        assertEquals(listOf("source:slack", "client:b"), lit("client:b"))
        assertEquals(4, lit(null).size)
    }
}

class HomeBriefTests {
    private val now = Instant.ofEpochSecond(1_798_000_000)
    private val down = """{"id":"monitors:1","source":"monitors","severity":"critical","title":"Booking API is down","detail":"","why":"","clientName":"Acme","href":"/app/monitors","action":"Open","since":null,"fingerprint":"f","actions":[],"hold":null}"""

    private fun inbox(items: String) = read<NeedsYou>("""{"items":[$items],"checked":["monitors"],"failed":[],"readAt":"2026-12-28T10:00:00.000Z"}""")
    private fun line(needsYou: NeedsYou?, vararg meetings: HomeBrief.Meeting, complete: Boolean = true) =
        HomeBrief.text(now, needsYou, null, meetings.toList(), complete, ZoneOffset.UTC)

    @Test fun `leads with what is urgent, then what is next`() {
        val meeting = HomeBrief.Meeting("Catch-up", now.plusSeconds(601), now.plusSeconds(2400))
        assertEquals("Booking API is down for Acme. Catch-up starts in 11 minutes.", line(inbox(down), meeting))
    }

    @Test fun `never says all clear while something couldn't be read`() {
        assertNull(line(inbox(""), complete = false))
        assertNull(line(null, complete = false))
        assertEquals("Nothing needs you right now.", line(inbox("")))
    }

    @Test fun `a meeting tomorrow is not next`() = assertNull(HomeBrief.next(listOf(HomeBrief.Meeting("Later", now.plusSeconds(7200), now.plusSeconds(9000))), now))

    /** One item from a newer Foundry used to lose the person their whole inbox. */
    @Test fun `one unreadable item doesn't lose the rest, and is owned up to`() {
        val inbox = inbox("""{"id":7,"nonsense":true},$down""")
        assertEquals(listOf("monitors:1"), inbox.items.map { it.id })
        assertFalse(inbox(""" {"id":7}""").isAllClear)
    }
}

class MonitorAddressTests {
    private fun catches(target: String, environment: String = "production") =
        MonitorBoard.Monitor("1", "Platform", target, environment, "DOWN", stale = false).checksTestAddress

    @Test fun `a development address labelled production is caught`() =
        listOf("https://dev.app.example.com/api/health", "https://staging.example.com", "https://app-staging.example.com/x", "https://qa.example.co.uk").forEach { assertTrue(it, catches(it)) }

    @Test fun `a live address is not`() =
        listOf("https://app.example.com/api/health", "https://example.dev", "https://developer.example.com", "https://example.com/dev", "https://latest.example.com").forEach { assertFalse(it, catches(it)) }

    @Test fun `one labelled development is already honest`() = assertFalse(catches("https://dev.example.com", "development"))
}
