package uk.co.gitwork.foundry.mywork

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The store against a server that answers, which the refused-change tests can't cover. */
class MyWorkStoreTests {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val answers = ConcurrentHashMap<String, String>()
    /** Calls the server sits on until they're let go. */
    private val held = ConcurrentHashMap<String, CountDownLatch>()
    private lateinit var api: ApiClient

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val call = "${request.method} ${request.target.substringBefore('?')}"
                // What's on the server when it's asked, however long the answer takes to arrive.
                val answer = answers[call]
                asked += call
                held.remove(call)?.await(20, TimeUnit.SECONDS)
                return answer?.let { MockResponse(body = it) } ?: MockResponse(code = 500, body = """{"error":"No."}""")
            }
        }
        server.start()
        fun part(text: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
        val claims = """{"iss":"foundry-by-gitwork","aud":"foundry-mobile","sub":"u1","exp":${Instant.now().epochSecond + 3600}}"""
        val credentials = CredentialStore(InMemorySecretStore()).also { it.store(part("""{"alg":"HS256"}""") + "." + part(claims) + ".c2ln") }
        api = ApiClient(server.url("/"), credentials, ResponseCache(folder.newFolder("cache")))
    }

    @After fun stop() {
        held.values.forEach { it.countDown() }
        server.close()
    }

    private fun hold(call: String) = CountDownLatch(1).also { held[call] = it }

    /** The requests are real, so this waits in real time. */
    private suspend fun until(isTrue: () -> Boolean) = withContext(Dispatchers.IO) {
        withTimeout(20_000) { while (!isTrue()) delay(5) }
    }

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
        assertEquals("Said, rather than shown as none", "No.", state.tasksFailure)
        answers["GET /api/tasks"] = "[]"
        store.load()
        assertNull(store.state.value.tasksFailure)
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

    @Test fun `a refresh asked for before a tick doesn't untick it`() = runTest {
        answers["GET /api/tasks"] = "[]"
        answers["GET /api/my-work"] = """{"items":[${item("x")}],"lists":[]}"""
        answers["PATCH /api/my-work/items/x"] = """{"item":${item("x", "DONE")}}"""
        val store = MyWorkStore(api, this, items = listOf(MyWorkItem("x", "Call")))
        val old = hold("GET /api/my-work")
        val refreshing = launch { store.load() }
        until { "GET /api/my-work" in asked }
        store.toggle(store.state.value.items.single())
        answers["GET /api/my-work"] = """{"items":[${item("x", "DONE")}],"lists":[]}"""
        val seen = mutableListOf<Boolean>()
        val watching = launch(start = CoroutineStart.UNDISPATCHED) { store.state.collect { seen += it.items.single().isDone } }
        old.countDown()
        refreshing.join()
        watching.cancel()
        assertTrue("It was unticked for a moment", seen.all { it })
        assertEquals("It's asked for again", 2, asked.count { it == "GET /api/my-work" })
    }

    @Test fun `a to-do still being saved survives a refresh`() = runTest {
        answers["GET /api/tasks"] = "[]"
        answers["GET /api/my-work"] = """{"items":[],"lists":[]}"""
        answers["POST /api/my-work/items"] = """{"item":${item("real")}}"""
        val store = MyWorkStore(api, this)
        val saving = hold("POST /api/my-work/items")
        val adding = launch { store.create(MyWorkDraft("Call")) }
        until { "POST /api/my-work/items" in asked }
        store.load()
        assertEquals("Call", store.state.value.items.single().title)
        answers["GET /api/my-work"] = """{"items":[${item("real")}],"lists":[]}"""
        saving.countDown()
        adding.join()
        assertEquals(listOf("real"), store.state.value.items.map { it.id })
    }

    @Test fun `slow client tasks don't hold up the to-dos`() = runTest {
        answers["GET /api/tasks"] = "[]"
        answers["GET /api/my-work"] = """{"items":[${item("x")}],"lists":[]}"""
        val tasks = hold("GET /api/tasks")
        val store = MyWorkStore(api, this)
        val loading = launch { store.load() }
        assertEquals(listOf("x"), store.state.first { it.phase == MyWorkState.Phase.Loaded }.items.map { it.id })
        assertTrue(loading.isActive)
        tasks.countDown()
        loading.join()
    }

    @Test fun `a form hears why it was refused, and nothing else says it too`() = runTest {
        val store = MyWorkStore(api, this, items = listOf(MyWorkItem("x", "Call")), lists = listOf(MyWorkList("l", "Hiring")))
        assertEquals("No.", store.create(MyWorkDraft("New")))
        assertEquals("No.", store.save(store.state.value.items.single(), MyWorkPatch(title = "Ring")))
        assertEquals("No.", store.createList("Garden").exceptionOrNull()?.message)
        assertEquals("No.", store.renameList(store.state.value.lists.single(), "Garden"))
        val state = store.state.value
        assertEquals(listOf("Call"), state.items.map { it.title })
        assertEquals(listOf("Hiring"), state.lists.map { it.name })
        assertNull(state.failure)
        // Anything done from a row has only the snackbar to say it.
        assertNull(store.add(MyWorkDraft("New")))
        assertEquals("No.", store.state.value.failure)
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
