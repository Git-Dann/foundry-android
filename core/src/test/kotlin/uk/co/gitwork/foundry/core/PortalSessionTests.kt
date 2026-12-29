package uk.co.gitwork.foundry.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.PortalSession
import uk.co.gitwork.foundry.core.api.PortalSignIn
import uk.co.gitwork.foundry.core.api.PortalStore
import uk.co.gitwork.foundry.core.api.ResponseCache
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import uk.co.gitwork.foundry.core.model.*

/** A client signed in to their wiki. */
class PortalSessionTests {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()

    // A team member's token sits in the same store throughout: it must never go with a client's request.
    private val secrets = InMemorySecretStore()
    private val team = CredentialStore(secrets)
    private val store = PortalStore(secrets)
    private lateinit var signingIn: ApiClient
    private lateinit var api: ApiClient

    @Before fun start() {
        server.start()
        team.store(testToken())
        val cache = ResponseCache(folder.newFolder("cache"))
        signingIn = ApiClient(server.url("/"), team, cache)
        api = ApiClient(server.url("/"), team, cache, portal = store)
    }

    @After fun stop() = server.close()

    private fun answer(code: Int, body: String, vararg cookies: String) = server.enqueue(
        MockResponse(code, Headers.Builder().apply { cookies.forEach { add("Set-Cookie", it) } }.build(), body),
    )

    private suspend fun signedIn(): PortalSession {
        answer(
            200, """{"wikis":[{"clientName":"Northwind","slug":"northwind","url":"/wiki/northwind/tok1"},{"clientName":null,"slug":"fabrikam","url":"/wiki/fabrikam/tok2?x=1"},{"slug":"odd","url":"https://example.com/a"}]}""",
            "wiki_access_w1=u1.sig-A_b; Path=/; HttpOnly; SameSite=lax", "wiki_access_w2=u2.sigB; Path=/; HttpOnly", "other=1; Path=/",
        )
        val session = (signingIn.portalSignIn("sam@example.com", "pass") as PortalSignIn.Client).session
        server.takeRequest()
        store.store(session)
        return session
    }

    private suspend fun refusal(work: suspend () -> Unit): ApiError {
        try { work() } catch (error: ApiError) { return error }
        throw AssertionError("Nothing was refused")
    }

    @Test fun `the sign-in's cookies become the session, and nothing else is kept`() = runTest {
        val session = signedIn()
        assertEquals(listOf("tok1", "tok2"), session.wikis.map { it.token })
        assertEquals(listOf("Northwind", "fabrikam"), session.wikis.map { it.name })
        assertEquals(listOf("wiki_access_w1=u1.sig-A_b", "wiki_access_w2=u2.sigB"), session.header.split("; "))
        assertNull("several wikis: they pick", session.wiki)
        assertEquals(session, store.current())
        assertFalse("u1.sig" in session.toString())
    }

    @Test fun `one wiki opens straight away, and a sign-in without its cookie is no sign-in`() = runTest {
        val one = """{"wikis":[{"clientName":"Northwind","slug":"northwind","url":"/wiki/northwind/tok1"}]}"""
        answer(200, one, "wiki_access_w1=u1.sig; Path=/")
        assertEquals("northwind", (signingIn.portalSignIn("s", "p") as PortalSignIn.Client).session.wiki?.slug)
        answer(200, one)
        assertTrue(refusal { signingIn.portalSignIn("s", "p") } is ApiError.Rejected)
    }

    @Test fun `staff, a wrong password and too many tries`() = runTest {
        answer(200, """{"staff":true,"wikis":[]}""")
        assertEquals(PortalSignIn.Staff, signingIn.portalSignIn("s", "p"))
        answer(401, """{"error":"No workspace found for that email and password"}""")
        assertEquals("No workspace found for that email and password", refusal { signingIn.portalSignIn("s", "p") }.message)
        answer(429, "{}")
        assertEquals(ApiError.RateLimited, refusal { signingIn.portalSignIn("s", "p") })
        assertNull("signing in never carries who's signed in", server.takeRequest().headers["Authorization"])
    }

    @Test fun `a wiki request carries the cookie and never a token`() = runTest {
        signedIn()
        answer(200, """{"clientName":"Northwind"}""")
        api.send(WikiApi.wiki(WikiDoor.Client("tok1")))
        val sent = server.takeRequest()
        assertEquals("/api/wiki/tok1", sent.target.substringBefore('?'))
        assertEquals("wiki_access_w1=u1.sig-A_b; wiki_access_w2=u2.sigB", sent.headers["Cookie"])
        assertNull(sent.headers["Authorization"])
        assertNotNull("kept for opening offline", api.cached(WikiApi.wiki(WikiDoor.Client("tok1"))))
    }

    @Test fun `a client's session can't reach one of the team's routes`() = runTest {
        signedIn()
        val asked = server.requestCount
        for (path in listOf("api/tasks", "api/clients/northwind/wiki", "api/me", "api/wikis")) {
            assertTrue(path, refusal { api.send(get<Empty>(path)) } is ApiError.Forbidden)
        }
        assertEquals(asked, server.requestCount)
    }

    @Test fun `a refused session is erased, and the team's token is left alone`() = runBlocking {
        signedIn()
        val told = async(Dispatchers.Unconfined) { store.invalidated.first() }
        answer(401, """{"error":"Login required"}""")
        assertEquals(ApiError.SignedOut, refusal { api.send(WikiApi.wiki(WikiDoor.Client("tok1"))) })
        withTimeout(5_000) { told.await() }
        assertNull(store.current())
        assertNotNull(team.current())
        assertEquals("no session, no request", ApiError.SignedOut, refusal { api.send(WikiApi.wiki(WikiDoor.Client("tok1"))) })
    }

    @Test fun `a picture gets the cookie only from the wiki's own address`() = runTest {
        signedIn()
        val base = "https://foundry.example/".toHttpUrl()
        fun has(address: String) = store.cookieFor(address.toHttpUrl(), base) != null
        assertTrue(has("https://foundry.example/api/wiki/tok1/avatars/u"))
        for (address in listOf(
            "https://foundry.example/api/avatars/u", "http://foundry.example/api/wiki/tok1/x", "https://example.com/api/wiki/tok1/x",
            "https://foundry.example.com/api/wiki/x", "https://foundry.example/api/wiki/../me", "https://foundry.example/api/wiki/%2e%2e/me",
            "https://foundry.example:8443/api/wiki/tok1/x",
        )) assertFalse(address, has(address))
    }
}

/** The client's routes. */
class WikiDoorTests {
    private val mine = WikiDoor.Client("tok1")
    private val team = WikiDoor.Team("north wind")

    @Test fun `each door has its own address`() {
        assertEquals("api/wiki/tok1/board/tasks/t", WikiCardsApi.card(mine, "t").path)
        assertEquals("api/clients/north%20wind/wiki/board/cards/t", WikiCardsApi.card(team, "t").path)
        assertEquals("api/wiki/tok1/launchpad", WikiLaunchpadApi.answer(mine, "f", WikiAnswer.Flag(true)).path)
        assertEquals("api/clients/north%20wind/wiki/launchpad/answers", WikiLaunchpadApi.answer(team, "f", WikiAnswer.Flag(true)).path)
        assertEquals("api/wiki/tok1/documents/d/file", WikiFiles.document(mine, "d"))
        assertEquals("api/wiki/tok1/board/tasks/c/images/i", WikiCardsApi.image(mine, "c", "i"))
    }

    @Test fun `what each change sends`() {
        assertEquals(JsonNull, WikiClientApi.answer(mine, "t", null).sent["response"])
        assertEquals("""{"ids":["a"]}""", WikiClientApi.approve(mine, listOf("a")).sent.toString())
        assertEquals("""{"kind":"changes_requested","body":"Bigger"}""", WikiCardsApi.say(mine, "t", WikiSignOff.CHANGES, "Bigger").sent.toString())
        assertEquals("""{"kind":"go_ahead"}""", WikiCardsApi.say(mine, "t", WikiSignOff.GO_AHEAD, null).sent.toString())
        assertEquals("""{"laneKey":"TODO","orderKey":2.5}""", WikiCardsApi.move(mine, "t", "TODO", 2.5).sent.toString())
        assertEquals("""{"hidden":true}""", WikiCardsApi.hide(mine, "t", true).sent.toString())
        assertEquals("""{"body":"Ours"}""", WikiClientApi.editDoc(mine, "privacy", "Ours").sent.toString())
        assertTrue(WikiCardEdit().isEmpty)
        assertEquals("""{"title":"New","dueDate":null}""", WikiCardsApi.edit(mine, "t", WikiCardEdit(title = "New", due = FieldChange.clear)).sent.toString())
        assertEquals("""{"title":"Launch","date":"2027-01-04","note":null}""", WikiDatesApi.edit(mine, "k", WikiKeyDateDraft("Launch", "2027-01-04")).sent.toString())
        val release = WikiReleaseDraft("client", "2.1", "Spring", WikiReleaseDraft.Day.On("2027-01-04"), WikiReleaseDraft.Day.None, hidden = true)
        assertEquals(
            """{"version":"2.1","name":"Spring","startDate":"2027-01-04","endDate":null,"hidden":true}""",
            WikiDatesApi.editRelease(mine, "r", release).sent.toString(),
        )
        assertEquals("""{"title":"T"}""", WikiClientApi.editRequest(mine, "r", WikiRequestEdit(title = "T")).sent.toString())
    }

    /** The server compares it with the page's own time, so a millisecond out is a refusal. */
    @Test fun `a page's time goes back exactly as it came`() {
        for (ms in 0..999) {
            val at = "2026-12-29T10:11:12.%03dZ".format(ms)
            val page = read<ClientWiki.TextPage>("""{"id":"p","title":"P","updatedAt":"$at"}""")
            assertEquals(at, WikiPagesApi.edit(mine, "p", WikiPageDraft(title = "P", baseUpdatedAt = page.updatedAt)).sent.text("baseUpdatedAt"))
        }
    }

    @Test fun `the client's copy lists the sections the server says, the doc pages as one`() {
        val wiki = read<ClientWiki>(
            """
            {"clientName":"N","visibleSections":["dashboard","board","ia","changelog"],"monitors":{"enabled":true,"monitors":[]},"designSystem":{"logoUrl":"https://x/l.png"},
            "pages":[{"id":"1","type":"IA_GUIDE","title":"IA","content":"x"},{"id":"2","type":"RUNBOOK","title":"R","content":"x"}]}
            """,
        )
        assertEquals(listOf(WikiSectionId.BOARD, WikiSectionId.CHANGELOG, WikiSectionId.DOCS), wiki.sections)
        assertEquals(listOf("1"), wiki.visibleDocPages.map { it.id })
        assertEquals("https://x/l.png", wiki.logoUrl)
    }

    @Test fun `an answer with no words still counts, and a card says what it wants`() {
        assertTrue(read<ClientWiki.Blocker>("""{"taskId":"t","title":"Logo","blockedResponseAt":"2026-12-29T10:00:00.000Z"}""").isAnswered)
        fun card(more: String) = read<WikiPlan.Card>("""{"id":"c","title":"Card",$more}""")
        assertTrue(card(""""status":"IN_REVIEW","isCard":true""").waitsOnClient)
        assertTrue(card(""""status":"IN_REVIEW","isCard":true,"signOff":"go_ahead"""").waitsOnClient)
        assertFalse(card(""""status":"IN_REVIEW","isCard":true,"signOff":"approved"""").waitsOnClient)
        assertFalse(card(""""status":"IN_REVIEW","isCard":false,"addedByClient":false""").waitsOnClient)
        assertEquals(WikiSignOff.GO_AHEAD, card(""""status":"TODO"""").yes)
        assertEquals(WikiSignOff.APPROVED, card(""""status":"DONE"""").yes)
    }
}

/** Moving a card on the Plan. */
class WikiPlanMoveTests {
    private val plan = read<WikiPlan>(
        """
        {"lanes":[
          {"key":"TODO","label":"To do","stage":"TODO","canAdd":true,"groups":[{"cards":[
            {"id":"a","title":"A","status":"TODO","orderKey":1,"progress":{"nonsense":true}},
            {"id":"b","title":"B","status":"TODO","orderKey":2,"progress":{"linked":4,"done":1,"doing":2}}]}]},
          {"key":"DOING","label":"Doing","stage":"DOING","canAdd":false,"groups":[]}],"releases":[],"keyDates":[]}
        """,
    )

    @Test fun `a detail that can't be read never loses the card`() {
        assertEquals(listOf("a", "b"), plan.cards.map { it.id })
        assertNull(plan.card("a")?.progress)
        assertEquals(4, plan.card("b")?.progress?.linked)
    }

    @Test fun `a card goes to its new column and takes its stage`() {
        val moved = plan.placing(plan.card("a")!!, "DOING")
        assertEquals(listOf("b"), moved.lanes[0].cards.map { it.id })
        assertEquals(TaskStatus.DOING, moved.lanes[1].cards.single().status)
        assertEquals("DOING", moved.laneOf("a")?.key)
        assertNull(moved.without("a").card("a"))
        val back = moved.placing(moved.card("a")!!.copy(orderKey = 1.5), "TODO")
        assertEquals("kept in order", listOf("a", "b"), back.lanes[0].cards.map { it.id })
    }

    @Test fun `the order key lands between its neighbours`() {
        assertEquals(1.5, plan.orderKey("TODO", "b", "x"), 0.0)
        assertEquals(0.0, plan.orderKey("TODO", "a", "x"), 0.0)
        assertEquals(3.0, plan.orderKey("TODO", null, "x"), 0.0)
        assertEquals(1.0, plan.orderKey("DOING", null, "a"), 0.0)
    }
}

/** Marks on a page. */
class MarkdownMarkTests {
    /** The selection is in square brackets, before and after. */
    private fun apply(mark: MarkdownMark, marked: String): String {
        val start = marked.indexOf('[')
        val end = marked.indexOf(']') - 1
        val result = mark.applied(marked.replace("[", "").replace("]", ""), start, end)
        return result.text.substring(0, result.start) + "[" + result.text.substring(result.start, result.end) + "]" + result.text.substring(result.end)
    }

    @Test fun `bold goes round the words, and off again`() {
        assertEquals("Play **[fair]** \uD83C\uDFCC", apply(MarkdownMark.BOLD, "Play [fair] \uD83C\uDFCC"))
        assertEquals("Play [fair] \uD83C\uDFCC", apply(MarkdownMark.BOLD, "Play **[fair]** \uD83C\uDFCC"))
        assertEquals("\uD83C\uDFCC**[]**", apply(MarkdownMark.BOLD, "\uD83C\uDFCC[]"))
    }

    @Test fun `a list or a heading marks whole lines, swaps, and comes off`() {
        assertEquals("One\n- Two[]", apply(MarkdownMark.BULLETS, "One\nT[w]o"))
        assertEquals("- []", apply(MarkdownMark.BULLETS, "[]"))
        assertEquals("[1. One\n\n2. Two]\nThree", apply(MarkdownMark.NUMBERS, "O[ne\n\nTw]o\nThree"))
        assertEquals("[1. One\n2. Two]", apply(MarkdownMark.NUMBERS, "[- One\n- Two]"))
        assertEquals("[One\nTwo]", apply(MarkdownMark.NUMBERS, "[1. One\n2. Two]"))
        assertEquals("Title[]", apply(MarkdownMark.HEADING, "### Ti[]tle"))
        assertEquals("## Title[]\n", apply(MarkdownMark.HEADING, "Ti[]tle\n"))
    }
}
