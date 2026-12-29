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
import uk.co.gitwork.foundry.core.model.AtlasMap
import uk.co.gitwork.foundry.core.model.AtlasReply
import uk.co.gitwork.foundry.core.model.AtlasSource
import uk.co.gitwork.foundry.core.model.HomeBrief
import uk.co.gitwork.foundry.core.model.MonitorBoard
import uk.co.gitwork.foundry.core.model.NeedsYou
import uk.co.gitwork.foundry.core.model.atlas
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.hypot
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
        assertEquals("a page is part of the wiki; an unknown source is left off", listOf(AtlasSource.MEETING, AtlasSource.WIKI), AtlasSource.read(directory.sources))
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

    @Test fun `the map keeps everything apart and on the page`() {
        val clients = List(40) { AtlasDirectory.Client("c$it", "Client $it", created = it, done = 40 - it, open = it * 3) }
        val directory = AtlasDirectory(online = true, clients = clients, sources = AtlasSource.entries.map { it.key })
        for ((size, gaps) in listOf((402.0 to 640.0) to (72.0 to 42.0), (330.0 to 220.0) to (50.0 to 24.0), (740.0 to 900.0) to (72.0 to 42.0))) {
            val (width, height) = size
            val map = AtlasMap.of(directory, width, height, gaps.first, gaps.second)
            assertEquals("anyone left off is counted", 1 + 6 + 40, map.nodes.size + map.left)
            map.nodes.forEachIndexed { index, a ->
                val r = a.diameter / 2
                assertTrue("${a.id} is off the page", a.x - r >= 0 && a.x + r <= width && a.y - r >= 0 && a.y + r <= height)
                map.nodes.drop(index + 1).forEach { b -> assertTrue("${a.id} covers ${b.id} at $size", hypot(a.x - b.x, a.y - b.y) >= r + b.diameter / 2) }
            }
        }
    }

    @Test fun `a map of nothing is just Atlas`() =
        assertEquals(listOf("atlas"), AtlasMap.of(AtlasDirectory(online = false, clients = emptyList()), 300.0, 300.0).nodes.map { it.id })

    @Test fun `only a client with a folder is joined to Drive`() {
        fun client(slug: String, linked: Boolean) = AtlasDirectory.Client(slug, slug, 1, 1, 1, linked)
        val map = AtlasMap.of(AtlasDirectory(online = true, clients = listOf(client("a", true), client("b", false)), sources = listOf("slack", "drive")), 400.0, 600.0)
        fun lit(selected: String) = map.nodes.filter { map.isJoined(it, selected) }.map { it.id }
        assertEquals(listOf("atlas", "source:drive", "client:a"), lit("source:drive"))
        assertEquals(listOf("atlas", "source:slack", "client:b"), lit("client:b"))
        assertEquals(5, lit("atlas").size)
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
