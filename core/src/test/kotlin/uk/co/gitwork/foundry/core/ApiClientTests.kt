package uk.co.gitwork.foundry.core

import java.time.Instant
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.co.gitwork.foundry.core.api.*
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import uk.co.gitwork.foundry.core.credential.MobileToken
import uk.co.gitwork.foundry.core.model.AtlasApi
import uk.co.gitwork.foundry.core.model.AtlasReply
import uk.co.gitwork.foundry.core.model.SignIn

/** A token of the right kind, made up for tests. */
fun testToken(aud: String = "\"foundry-mobile\"", iss: String = "foundry-by-gitwork", exp: Long = Instant.now().epochSecond + 3600, sub: String = "u1"): String {
    fun part(text: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
    return part("""{"alg":"HS256"}""") + "." + part("""{"iss":"$iss","aud":$aud,"sub":"$sub","exp":$exp}""") + ".c2ln"
}

class ApiClientTests {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var credentials: CredentialStore
    private lateinit var api: ApiClient

    @Serializable data class Thing(val name: String, val at: Timestamp? = null)

    @Before fun start() {
        server.start()
        credentials = CredentialStore(InMemorySecretStore()).also { it.store(testToken()) }
        api = ApiClient(server.url("/"), credentials, ResponseCache(folder.newFolder("cache")))
    }

    @After fun stop() = server.close()

    private fun answer(code: Int, body: String) = server.enqueue(MockResponse(code = code, body = body))

    @Test fun `sends the person's token and decodes the answer`() = runTest {
        answer(200, """{"name":"A","at":"2026-12-22T13:59:04.123Z","extra":1}""")
        val thing = api.send(get<Thing>("api/thing", "q" to "a b", "none" to null))
        assertEquals("A", thing.name)
        assertEquals(Instant.parse("2026-12-22T13:59:04.123Z"), thing.at)
        val sent = server.takeRequest()
        assertEquals("/api/thing?q=a%20b", sent.target)
        assertEquals("Bearer ${credentials.current()!!.raw}", sent.headers["Authorization"])
    }

    @Test fun `an id escaped in a path is escaped once`() = runTest {
        answer(200, """{"name":"A"}""")
        api.send(get<Thing>("api/things/${"a b/c".urlPathEncoded}"))
        assertEquals("/api/things/a%20b%2Fc", server.takeRequest().target)
    }

    @Test fun `no credential means no request`() = runTest {
        credentials.clear()
        try { api.send(get<Thing>("api/thing")); fail() } catch (error: ApiError) { assertEquals(ApiError.SignedOut, error) }
        assertEquals(0, server.requestCount)
    }

    @Test fun `a refused token is erased`() = runTest {
        answer(401, """{"error":"No"}""")
        try { api.send(get<Thing>("api/thing")); fail() } catch (error: ApiError) { assertEquals(ApiError.SignedOut, error) }
        assertNull(credentials.current())
    }

    @Test fun `a wrong password is a sentence, not a sign-out`() = runTest {
        answer(401, """{"error":"Those details didn't work."}""")
        try { api.send(SignIn.password("a@b.c", "x")); fail() } catch (error: ApiError) {
            assertEquals(ApiError.Rejected("Those details didn't work."), error)
        }
        assertTrue(credentials.current() != null)
    }

    @Test fun `refusals carry the server's own words`() {
        fun of(code: Int) = ApiClient.failure(code, """{"error":"Because."}""".toByteArray())
        assertEquals(ApiError.ReadOnly("Because."), of(402))
        assertEquals(ApiError.Forbidden("Because."), of(403))
        assertEquals(ApiError.NotFound, of(404))
        assertEquals(ApiError.Rejected("Because."), of(409))
        assertEquals(ApiError.RateLimited, of(429))
        assertEquals(ApiError.Server("Because."), of(500))
    }

    @Test fun `a code goes with the email and password only when there is one`() = runTest {
        suspend fun sent(code: String?): String {
            answer(401, "{}")
            try { api.send(SignIn.password("a@b.c", " p ", code)); fail() } catch (_: ApiError) { }
            return server.takeRequest().body!!.utf8()
        }
        assertEquals("""{"email":"a@b.c","password":" p "}""", sent(null))
        assertEquals("""{"email":"a@b.c","password":" p ","code":"ab3de-fg7hk"}""", sent(" ab3de-fg7hk\n"))
    }

    @Test fun `tells a code being needed from a wrong password`() = runTest {
        answer(401, """{"error":"Enter the code.","details":{"twoFactor":"code_required"}}""")
        try { api.send(SignIn.password("a@b.c", "x")); fail() } catch (error: ApiError) { assertEquals(ApiError.CodeNeeded("Enter the code."), error) }
        // Only sign-in asks for a code. Anywhere else a 401 is a sign-out.
        assertEquals(ApiError.SignedOut, ApiClient.failure(401, """{"error":"No","details":{"twoFactor":"code_required"}}""".toByteArray()))
    }

    @Test fun `two-factor not set up yet is heard by the app, which stays signed in`() = runTest {
        val refusal = """{"error":"Set it up.","details":{"twoFactor":"setup_required"}}"""
        val heard = mutableListOf<String>()
        backgroundScope.launch(Dispatchers.Unconfined) { api.twoFactorSetupNeeded.collect(heard::add) }
        val asks: List<suspend () -> Unit> = listOf(
            { api.send(get<Thing>("api/thing")) }, { api.download("api/file") }, { api.events(get<Empty>("api/stream")).toList() },
        )
        asks.forEachIndexed { i, ask ->
            answer(403, refusal)
            try { ask(); fail() } catch (error: ApiError) { assertEquals(ApiError.TwoFactorSetup("Set it up."), error) }
            assertEquals(i + 1, heard.size)
        }
        assertTrue(credentials.current() != null)
        // At sign-in the sheet says it: there's no app behind it to cover.
        answer(403, refusal)
        try { api.send(SignIn.password("a@b.c", "x")); fail() } catch (error: ApiError) { assertEquals(ApiError.TwoFactorSetup("Set it up."), error) }
        assertEquals(3, heard.size)
    }

    @Test fun `anything else in details changes nothing`() {
        for (details in listOf("""[{"path":["title"]}]""", """{"grants":["x"]}""", """{"twoFactor":"something_new"}""", """{"twoFactor":["x"]}""", "\"words\"", "null")) {
            fun of(code: Int, authenticated: Boolean = true) = ApiClient.failure(code, """{"error":"No.","details":$details}""".toByteArray(), authenticated)
            assertEquals(details, ApiError.Forbidden("No."), of(403))
            assertEquals(details, ApiError.Rejected("No."), of(400))
            assertEquals(details, ApiError.Rejected("No."), of(401, authenticated = false))
        }
    }

    @Test fun `keeps the last good answer, and only while signed in`() = runTest {
        answer(200, """{"name":"A"}""")
        api.send(get<Thing>("api/thing"))
        assertEquals("A", api.cached(get<Thing>("api/thing"))?.name)
        assertNull(api.cached(get<Thing>("api/thing", "other" to "1")))
        api.cache.clear()
        assertNull(api.cached(get<Thing>("api/thing")))
    }

    @Test fun `Atlas is asked by POST and still opens on its last answer`() = runTest {
        answer(200, """{"state":"directory","online":true,"clients":[],"sources":["meeting"]}""")
        api.send(AtlasApi.directory())
        assertEquals(listOf("meeting"), (api.cached(AtlasApi.directory()) as AtlasReply.Directory).directory.sources)
        assertNull("never what was asked", api.cached(AtlasApi.ask("a", "what")))
        api.forget(AtlasApi.directory())
        assertNull(api.cached(AtlasApi.directory()))
    }

    @Test fun `streams events`() = runTest {
        answer(200, ": hi\n\nevent: delta\ndata: one\ndata: two\n\ndata: last")
        val events = api.events(get<Empty>("api/stream")).toList()
        assertEquals(listOf(ServerSentEvent("delta", "one\ntwo"), ServerSentEvent("message", "last")), events)
    }

    @Test fun `a refused stream is an ApiError`() = runTest {
        answer(403, """{"error":"Not yours."}""")
        try { api.events(get<Empty>("api/stream")).toList(); fail() } catch (error: ApiError) { assertEquals(ApiError.Forbidden("Not yours."), error) }
    }

    @Test fun `dates may be a bare day, and nothing else odd`() {
        assertEquals(Instant.parse("2026-12-22T00:00:00Z"), TimestampSerializer.parse("2026-12-22"))
        assertNull(TimestampSerializer.parse("yesterday"))
        assertEquals("""{"name":"A","at":"2026-12-22T00:00:00.000Z"}""", FoundryJson.encodeToString(Thing.serializer(), Thing("A", Instant.parse("2026-12-22T00:00:00Z"))))
    }

    @Test fun `file names lose their folders`() {
        assertEquals("a b.pdf", ApiClient.filename("attachment; filename=\"x.pdf\"; filename*=UTF-8''a%20b.pdf"))
        assertEquals("passwd", ApiClient.filename("attachment; filename=\"../../etc/passwd\""))
    }
}

class MobileTokenTests {
    private fun reason(raw: String) = (MobileToken.check(raw) as? MobileToken.Check.Refused)?.reason

    @Test fun `only an unexpired Foundry mobile token is accepted`() {
        assertNull(reason(testToken()))
        assertNull(reason(testToken(aud = """["other","foundry-mobile"]""")))
        assertEquals(MobileToken.Rejection.NOT_A_TOKEN, reason("sk-some-api-key"))
        assertEquals(MobileToken.Rejection.NOT_A_MOBILE_TOKEN, reason(testToken(aud = "\"foundry-web\"")))
        assertEquals(MobileToken.Rejection.NOT_A_MOBILE_TOKEN, reason(testToken(iss = "someone")))
        assertEquals(MobileToken.Rejection.EXPIRED, reason(testToken(exp = Instant.now().epochSecond - 120)))
        assertNull(reason(testToken(exp = Instant.now().epochSecond - 30)))
    }

    @Test fun `a stored value of the wrong kind is erased on sight`() {
        val secrets = InMemorySecretStore(mapOf("session.token.v1" to "an-old-api-key"))
        assertNull(CredentialStore(secrets).current())
        assertNull(secrets.get("session.token.v1"))
    }
}
