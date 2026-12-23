package uk.co.gitwork.foundry.core

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ResponseCache
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import uk.co.gitwork.foundry.core.model.DispatchEvent
import uk.co.gitwork.foundry.core.model.DispatchQuestion
import uk.co.gitwork.foundry.core.model.ask

/** The parts of the answer stream that depend on how it arrives, asked for real. */
class DispatchAskTests {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var api: ApiClient

    @Before fun start() {
        server.start()
        val credentials = CredentialStore(InMemorySecretStore()).also { it.store(testToken()) }
        api = ApiClient(server.url("/"), credentials, ResponseCache(folder.newFolder("cache")))
    }

    @After fun stop() = server.close()

    private suspend fun answers(response: MockResponse): List<DispatchEvent> {
        server.enqueue(response)
        return api.ask(DispatchQuestion("What's late?")).toList()
    }

    @Test fun `CRLF ends lines too, and isn't read as two lines`() = runTest {
        val body = "event: status\r\ndata: {\"text\":\"Reading\"}\r\n\r\nevent: done\r\ndata: {}\r\n\r\n"
        assertEquals(listOf(DispatchEvent.Status("Reading"), DispatchEvent.Done), answers(MockResponse(body = body)))
        assertEquals("/api/dispatch/chat", server.takeRequest().target)
    }

    @Test fun `an event split across chunks still arrives whole`() = runTest {
        val split = MockResponse.Builder().chunkedBody("event: conversation\ndata: {\"id\":\"c1\"}\n\n", maxChunkSize = 5).build()
        assertEquals(listOf(DispatchEvent.Conversation("c1")), answers(split))
    }

    @Test fun `multi-byte text survives being fed a byte at a time`() = runTest {
        val split = MockResponse.Builder().chunkedBody("event: text\ndata: {\"delta\":\"£40 — done ✓\"}\n\n", maxChunkSize = 1).build()
        assertEquals(listOf(DispatchEvent.Text("£40 — done ✓")), answers(split))
    }
}
