package uk.co.gitwork.foundry.mywork

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ResponseCache
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** The store against a server that answers, which the refused-change tests can't cover. */
class MyWorkStoreTests {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val answers = ConcurrentHashMap<String, String>()
    private lateinit var api: ApiClient

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val call = "${request.method} ${request.target.substringBefore('?')}"
                asked += call
                return answers[call]?.let { MockResponse(body = it) } ?: MockResponse(code = 500, body = """{"error":"No."}""")
            }
        }
        server.start()
        fun part(text: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
        val claims = """{"iss":"foundry-by-gitwork","aud":"foundry-mobile","sub":"u1","exp":${Instant.now().epochSecond + 3600}}"""
        val credentials = CredentialStore(InMemorySecretStore()).also { it.store(part("""{"alg":"HS256"}""") + "." + part(claims) + ".c2ln") }
        api = ApiClient(server.url("/"), credentials, ResponseCache(folder.newFolder("cache")))
    }

    @After fun stop() = server.close()

    private fun item(id: String, status: String = "TODO") =
        """{"id":"$id","title":"Call","status":"$status","orderKey":1,"source":"MANUAL","createdAt":"2026-12-10T09:00:00.000Z"}"""

    @Test fun `loads the to-dos even when the client tasks can't be read`() = runTest {
        answers["GET /api/my-work"] = """{"items":[${item("x")}],"lists":[{"id":"b","name":"B","orderKey":2},{"id":"a","name":"A","orderKey":1}]}"""
        val store = MyWorkStore(api, this)
        store.load()
        val state = store.state.value
        assertEquals(MyWorkState.Phase.Loaded, state.phase)
        assertEquals(listOf("x"), state.items.map { it.id })
        assertEquals(listOf("a", "b"), state.lists.map { it.id })
        assertNull(state.failure)
    }

    @Test fun `a first load that fails says so, and a guest is never asked for My work`() = runTest {
        val store = MyWorkStore(api, this)
        store.load()
        assertEquals(MyWorkState.Phase.Failed("No."), store.state.value.phase)

        asked.clear()
        answers["GET /api/tasks"] = "[]"
        val guest = MyWorkStore(api, this, isPersonal = false)
        guest.load()
        assertEquals(MyWorkState.Phase.Loaded, guest.state.value.phase)
        assertEquals(listOf("GET /api/tasks"), asked.toList())
    }

    @Test fun `a new to-do shows at once, and ticking it waits for its real id`() = runTest {
        answers["POST /api/my-work/items"] = """{"item":${item("real")}}"""
        answers["PATCH /api/my-work/items/real"] = """{"item":${item("real", "DONE")}}"""
        val store = MyWorkStore(api, this)
        val adding = launch { store.quickAdd("Call tomorrow", MyWorkPlace.Unsorted) }
        val local = store.state.first { it.items.isNotEmpty() }.items.single()
        assertTrue(local.id.startsWith("local-"))
        assertEquals("Call", local.title)
        store.toggle(local)
        adding.join()
        assertEquals(listOf("real" to true), store.state.value.items.map { it.id to it.isDone })
        assertEquals(listOf("POST /api/my-work/items", "PATCH /api/my-work/items/real"), asked.toList())
    }

    @Test fun `closing the screen halfway doesn't lose the change`() = runTest {
        answers["DELETE /api/my-work/items/x"] = "{}"
        val store = MyWorkStore(api, this, items = listOf(MyWorkItem("x", "Call")))
        val screen = launch(start = CoroutineStart.UNDISPATCHED) { store.delete(MyWorkItem("x", "Call")) }
        screen.cancelAndJoin()
        testScheduler.advanceUntilIdle()
        assertEquals("DELETE /api/my-work/items/x", server.takeRequest().let { "${it.method} ${it.target}" })
        assertTrue(store.state.value.items.isEmpty())
    }

    @Test fun `ticking off a repeat on this phone puts the next one on the list`() = runTest {
        val store = MyWorkStore(api = null, scope = this, items = listOf(MyWorkItem("x", "Stretch", dueDate = CalendarDay.today(), repeats = MyWorkRepeat.DAILY)))
        store.toggle(store.state.value.items.single())
        val (done, next) = store.state.value.items
        assertTrue(done.isDone && done.repeats == null)
        assertEquals(CalendarDay.adding(1, CalendarDay.today()), next.dueDate)
        assertEquals(MyWorkRepeat.DAILY, next.repeats)
    }
}
