package uk.co.gitwork.foundry.core.recorder

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.ResponseCache
import uk.co.gitwork.foundry.core.credential.CredentialStore
import uk.co.gitwork.foundry.core.credential.InMemorySecretStore
import uk.co.gitwork.foundry.core.testToken

/** Sending a recording, against a stand-in for Foundry that keeps to the real one's rules. */
class UploaderTests {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val foundry = FakeFoundry()
    private lateinit var store: RecordingStore
    private lateinit var uploader: Uploader
    private var now = 1_000_000L
    private val refused = ArrayList<String>()
    private val harbour = LocalRecording.Filing("c1", "Harbour")
    private val oak = LocalRecording.Filing("c2", "Oak & Ash")

    private class FakeFoundry : Dispatcher() {
        val asked = ArrayList<String>()
        var parts = 0
        val held = sortedMapOf<Int, ByteArray>()
        var words: String? = null
        var marks: String? = null
        /** Every new title and client, as it was sent. */
        val changes = ArrayList<String>()
        /** Done while that request is in the air. */
        var during: Pair<String, () -> Unit>? = null
        var deleted = false
        /** Answers this instead, the next time a request like this comes. */
        val instead = ArrayList<Pair<String, MockResponse>>()

        fun answer(code: Int, body: String = """{"error":"No."}""") = MockResponse.Builder().code(code).body(body).build()

        override fun dispatch(request: RecordedRequest): MockResponse {
            val what = "${request.method} ${request.url.encodedPath.removePrefix("/api/recordings")}"
            asked += what
            if (what == "PATCH /note1") request.body!!.utf8().takeIf { "bookmarks" !in it }?.let { changes += it }
            during?.takeIf { what.startsWith(it.first) }?.let { during = null; it.second() }
            instead.firstOrNull { what.startsWith(it.first) }?.let { instead.remove(it); return it.second }
            if (request.headers["Authorization"]?.startsWith("Bearer ") != true) return answer(401)
            return when {
                what == "POST /uploads" -> {
                    parts = FoundryJson.parseToJsonElement(request.body!!.utf8()).jsonObject["segments"]!!.jsonArray.size
                    answer(201, """{"uploadId":"up1","receivedSegments":[${held.keys.joinToString()}]}""")
                }
                what.startsWith("PUT /uploads/up1/segments/") -> {
                    val body = request.body!!.toByteArray()
                    val hash = java.security.MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
                    if (request.headers["X-Content-SHA256"] != hash || request.headers["Content-Type"] != "audio/wav") return answer(422)
                    held[what.substringAfterLast('/').toInt()] = body
                    answer(201, """{"index":0,"stored":true}""")
                }
                what == "POST /uploads/up1/complete" ->
                    if (held.size < parts) answer(409, """{"error":"Missing segments: 1"}""") else answer(202, """{"uploadId":"up1","recordingId":"note1"}""")
                what == "POST /uploads/up1/transcript" -> if (words != null) answer(409) else { words = request.body!!.utf8(); answer(200, """{"lines":1}""") }
                what == "DELETE /uploads/up1" -> { deleted = true; answer(200, """{"deleted":true}""") }
                what == "PATCH /note1" -> { request.body!!.utf8().takeIf { "bookmarks" in it }?.let { marks = it }; answer(200, "{}") }
                else -> answer(404)
            }
        }
    }

    @Before fun start() {
        server.dispatcher = foundry
        server.start()
        val credentials = CredentialStore(InMemorySecretStore()).apply { store(testToken()) }
        store = RecordingStore(folder.newFolder("recordings"))
        uploader = Uploader(store, ApiClient(server.url("/"), credentials, cache = ResponseCache(folder.newFolder("cache"))), { refused += it }) { now }
    }
    @After fun stop() = server.close()

    private suspend fun transcribed(id: String = "r1") = store.update(id) { it.copy(transcript = LocalRecording.Transcript(TranscriptState.READY, lines = listOf(SpokenLine(0, 1_000, "Hello.", 1)))) }
    private suspend fun upload() = store.get("r1")!!.upload

    @Test fun `sends every part with its hash, finishes, sends the words, and only then lets the sound go`() = runBlocking {
        store.sample()
        uploader.run("u1")
        assertEquals(listOf("POST /uploads", "PUT /uploads/up1/segments/0", "PUT /uploads/up1/segments/1", "PUT /uploads/up1/segments/2", "POST /uploads/up1/complete"), foundry.asked)
        assertEquals("note1", upload().noteId)
        assertTrue("the sound stays until the words are there too", store.file("r1", 0).exists())
        assertNull("and nothing is waiting until they are", uploader.run("u1"))
        transcribed()
        assertNull(uploader.run("u1"))
        val sent = FoundryJson.parseToJsonElement(foundry.words!!).jsonObject
        assertEquals("Hello.", sent["segments"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("SPEAKER_00", sent["turns"]!!.jsonArray[0].jsonObject["speaker"]!!.jsonPrimitive.content)
        assertNull(store.get("r1"))
        assertFalse(store.folder("r1").exists())
    }

    @Test fun `a lost connection carries on from the part it was at`() = runBlocking {
        store.sample()
        foundry.instead += "PUT /uploads/up1/segments/1" to MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        // OkHttp quietly tries a dropped connection again itself, so the line stays down a while.
        repeat(3) { foundry.instead += "PUT /uploads/up1/segments/1" to MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() }
        val next = uploader.run("u1")!!
        assertTrue(next > now)
        assertEquals(setOf(0), upload().sent)
        assertEquals("nothing is sent before its time", next, uploader.run("u1"))
        foundry.instead.clear(); foundry.asked.clear()
        now = next
        uploader.run("u1")
        assertEquals(listOf("PUT /uploads/up1/segments/1", "PUT /uploads/up1/segments/2", "POST /uploads/up1/complete"), foundry.asked)
        assertEquals("note1", upload().noteId)
    }

    @Test fun `parts Foundry says it never got are sent again`() = runBlocking {
        store.sample()
        store.update("r1") { it.copy(upload = it.upload.copy(uploadId = "up1", sent = setOf(0, 1, 2))) }
        foundry.parts = 3; foundry.held[0] = ByteArray(1); foundry.held[2] = ByteArray(1)
        uploader.run("u1")
        assertEquals(listOf("POST /uploads/up1/complete", "POST /uploads", "PUT /uploads/up1/segments/1", "POST /uploads/up1/complete"), foundry.asked)
        assertEquals("note1", upload().noteId)
    }

    @Test fun `an upload Foundry has forgotten is started again`() = runBlocking {
        store.sample()
        store.update("r1") { it.copy(upload = it.upload.copy(uploadId = "old", sent = setOf(0))) }
        uploader.run("u1")
        assertEquals("note1", upload().noteId)
        assertEquals(3, foundry.held.size)
    }

    @Test fun `a server without the routes loses nothing and is asked again later`() = runBlocking {
        store.sample(); transcribed()
        foundry.instead += "POST /uploads" to foundry.answer(404, "<!doctype html>")
        val next = uploader.run("u1")!!
        val r = store.get("r1")!!
        assertEquals(3, store.files(r).count { it.exists() })
        assertFalse(r.upload.stuck)
        assertEquals(Stage.WaitingToUpload("Foundry isn\u2019t taking recordings from the app yet."), Stage.of(r, hasSpeech = true, sending = false))
        now = next
        assertNull(uploader.run("u1"))
        assertNull(store.get("r1"))
    }

    @Test fun `a transcript it already has, or one with no words, isn't offered again`() = runBlocking {
        for (code in listOf(409, 422)) {
            store.sample(); transcribed()
            foundry.held.clear()
            foundry.instead += "POST /uploads/up1/transcript" to foundry.answer(code)
            assertNull(uploader.run("u1"))
            assertNull("$code", store.get("r1"))
        }
    }

    @Test fun `words with nowhere to go wait, unless the note itself has been deleted`() = runBlocking {
        val note = """{"recording":{"id":"note1","title":"Call","status":"AWAITING_TRANSCRIPT","actions":[],"transcript":[]}}"""
        store.sample(); transcribed()
        foundry.instead += "POST /uploads/up1/transcript" to foundry.answer(404)
        foundry.instead += "GET /note1" to foundry.answer(200, note)
        assertTrue("it's asked again later", uploader.run("u1")!! > now)
        assertTrue(store.get("r1")!!.transcript.lines.isNotEmpty() && store.file("r1", 0).exists())

        store.update("r1") { it.copy(upload = it.upload.copy(nextAt = 0)) }
        foundry.instead += "POST /uploads/up1/transcript" to foundry.answer(404)
        assertNull(uploader.run("u1"))
        assertNull("deleted on the web, so gone here too", store.get("r1"))
    }

    @Test fun `silence is sent, so Foundry says so too, and nobody is told there's a new note`() = runBlocking {
        store.sample()
        store.update("r1") { it.copy(transcript = LocalRecording.Transcript(TranscriptState.READY)) }
        val written = ArrayList<String>()
        assertNull(uploader.run("u1", {}) { title, _ -> written += title })
        assertEquals("[]", FoundryJson.parseToJsonElement(foundry.words!!).jsonObject["segments"].toString())
        assertEquals(emptyList<String>(), written)
        assertNull(store.get("r1"))
    }

    @Test fun `bookmarks are sent once, and then nothing stays on the phone`() = runBlocking {
        store.sample()
        store.update("r1") { it.copy(bookmarks = listOf(4_000, 9_500)) }
        uploader.run("u1")
        assertEquals("""{"bookmarks":[4000,9500]}""", foundry.marks)
        transcribed()
        uploader.run("u1")
        assertEquals(1, foundry.asked.count { it == "PATCH /note1" })
        assertNull(store.get("r1"))
    }

    @Test fun `bookmarks Foundry won't take don't hold the words up, and are offered again`() = runBlocking {
        store.sample(); transcribed()
        store.update("r1") { it.copy(bookmarks = listOf(4_000)) }
        foundry.instead += "PATCH /note1" to foundry.answer(400)
        assertTrue(foundry.words == null)
        val next = uploader.run("u1")
        assertTrue(foundry.words != null)
        val r = store.get("r1")!!
        assertTrue(r.finished && r.bookmarks == listOf(4_000L) && !store.file("r1", 0).exists())
        store.prune(now); assertTrue(store.get("r1") != null)
        now = maxOf(now, next ?: now)
        uploader.run("u1")
        assertTrue(foundry.marks != null)
        assertNull(store.get("r1"))
    }

    @Test fun `what version 3 kept back is handed over`() = runBlocking {
        store.sample()
        store.update("r1") { it.copy(finished = true, nothingHeard = true, bookmarks = listOf(4_000), transcript = LocalRecording.Transcript(TranscriptState.READY), upload = LocalRecording.Upload("up1", noteId = "note1", transcriptSent = true)) }
        assertNull(uploader.run("u1"))
        assertEquals(listOf("PATCH /note1", "POST /uploads/up1/transcript"), foundry.asked)
        assertNull(store.get("r1"))
    }

    @Test fun `what version 3 kept back goes if its note was deleted on the web`() = runBlocking {
        store.sample()
        store.update("r1") { it.copy(finished = true, bookmarks = listOf(4_000), upload = LocalRecording.Upload("up1", noteId = "gone", transcriptSent = true)) }
        assertNull(uploader.run("u1"))
        assertNull(store.get("r1"))
    }

    @Test fun `one person's recording is never sent as someone else`() = runBlocking {
        store.sample(owner = "someone-else"); transcribed()
        assertNull(uploader.run("u1"))
        assertEquals(emptyList<String>(), foundry.asked)
    }

    @Test fun `a refusal is kept with its reason and not hammered`() = runBlocking {
        store.sample()
        foundry.instead += "POST /uploads" to foundry.answer(400, """{"error":"recording is larger than 1 GiB"}""")
        assertNull(uploader.run("u1"))
        assertEquals(Stage.UploadFailed("recording is larger than 1 GiB"), Stage.of(store.get("r1")!!, hasSpeech = true, sending = false))
        assertTrue(store.file("r1", 0).exists())
    }

    @Test fun `each failure waits longer than the last, up to a quarter of an hour`() = runBlocking {
        store.sample()
        val waits = (1..8).map {
            foundry.instead += "POST /uploads" to foundry.answer(500)
            val next = uploader.run("u1")!!
            (next - now).also { now = next }
        }
        assertEquals(listOf(30L, 60, 120, 240, 480, 900, 900, 900), waits.map { it / 1000 })
    }

    @Test fun `deleting one part sent deletes Foundry's copy too, whenever that can be done`() = runBlocking {
        store.sample()
        uploader.run("u1")
        store.delete("r1")
        assertFalse("the sound goes at once", store.file("r1", 0).exists())
        foundry.instead += "DELETE" to foundry.answer(500)
        now = uploader.run("u1")!!
        assertFalse(foundry.deleted)
        assertNull(uploader.run("u1"))
        assertTrue(foundry.deleted)
        assertNull(store.get("r1"))
        store.sample(); store.delete("r1")
        assertNull("one never sent just goes", store.get("r1"))
    }

    @Test fun `the client picked while recording is filed once there's a note`() = runBlocking {
        store.sample()
        store.update("r1") { it.copy(client = LocalRecording.Filing("c1", "Northwind")) }
        uploader.run("u1")
        assertTrue("PATCH /note1" in foundry.asked)
        assertNull(store.get("r1")!!.client)
    }

    @Test fun `deleting one Foundry had refused still deletes Foundry's copy`() = runBlocking {
        store.sample()
        foundry.instead += "POST /uploads/up1/complete" to foundry.answer(422)
        uploader.run("u1")
        assertTrue(upload().stuck)
        store.delete("r1")
        assertEquals("it isn't told to wait", LocalRecording.Upload(offered = true, uploadId = "up1", sent = setOf(0, 1, 2)), upload())
        assertNull(uploader.run("u1"))
        assertTrue(foundry.deleted)
        assertNull(store.get("r1"))
    }

    @Test fun `a deletion that got stuck in an older version, or is refused, is still tried`() = runBlocking {
        store.sample()
        store.update("r1") { it.copy(deleting = true, upload = LocalRecording.Upload(uploadId = "up1", stuck = true)) }
        foundry.instead += "DELETE" to foundry.answer(409)
        val next = uploader.run("u1")!!
        assertTrue("but not hammered", next > now)
        now = next
        assertNull(uploader.run("u1"))
        assertTrue(foundry.deleted)
    }

    @Test fun `deleted while its words were being sent, it goes from Foundry as well`() = runBlocking {
        store.sample(); transcribed()
        foundry.during = "POST /uploads/up1/transcript" to { runBlocking { store.delete("r1") } }
        val next = uploader.run("u1")
        assertTrue("there's still that to do", next != null)
        now = maxOf(now, next!!)
        assertNull(uploader.run("u1"))
        assertTrue(foundry.deleted)
        assertNull(store.get("r1"))
    }

    @Test fun `the name and the client go separately, and one refused doesn't lose the other`() = runBlocking {
        store.sample()
        store.update("r1") { it.copy(client = harbour, renamed = true, title = "Kick-off", upload = LocalRecording.Upload(uploadId = "up1")) }
        foundry.parts = 0
        foundry.instead += "PATCH /note1" to foundry.answer(200, "{}")
        foundry.instead += "PATCH /note1" to foundry.answer(403, """{"error":"Not your client."}""")
        uploader.run("u1")
        assertEquals(listOf("""{"title":"Kick-off"}""", """{"clientId":"c1"}""", """{"clientId":null}"""), foundry.changes)
        assertEquals(listOf("It couldn\u2019t be filed under Harbour, so only you can see it. Not your client."), refused)
        assertNull(store.get("r1")!!.shownClient)
        assertFalse(store.get("r1")!!.owesChange)
    }

    @Test fun `a client Foundry couldn't take just now is kept, and doesn't hold the words up`() = runBlocking {
        for (code in listOf(500, 429, 402)) {
            store.sample(); transcribed()
            foundry.held.clear(); foundry.words = null; foundry.changes.clear()
            store.update("r1") { it.filedUnder(harbour) }
            foundry.instead += "PATCH /note1" to foundry.answer(code)
            val next = uploader.run("u1")!!
            assertTrue("$code", foundry.words != null)
            assertEquals(harbour, store.get("r1")!!.shownClient)
            assertTrue("the sound stays until all of it is told", store.file("r1", 0).exists())
            now = next
            assertNull(uploader.run("u1"))
            assertEquals(2, foundry.changes.size)
            assertNull(store.get("r1"))
            assertEquals("note1", store.noteOf("r1"))
        }
        assertEquals(emptyList<String>(), refused)
    }

    @Test fun `one renamed and filed while its words were being sent is told before it's let go`() = runBlocking {
        store.sample(); transcribed()
        foundry.during = "POST /uploads/up1/transcript" to { runBlocking { store.update("r1") { it.renamedTo("Kick-off").filedUnder(oak) } } }
        assertNull(uploader.run("u1"))
        assertEquals(listOf("""{"title":"Kick-off"}""", """{"clientId":"c2"}"""), foundry.changes)
        assertNull(store.get("r1"))
    }

    @Test fun `another client picked while one was being filed is the one it ends under`() = runBlocking {
        store.sample()
        store.update("r1") { it.filedUnder(harbour) }
        foundry.during = "PATCH /note1" to { runBlocking { store.update("r1") { it.filedUnder(oak) } } }
        now = maxOf(now, uploader.run("u1") ?: now)
        assertEquals(oak, store.get("r1")!!.shownClient)
        uploader.run("u1")
        assertEquals("""{"clientId":"c2"}""", foundry.changes.last())
        assertEquals(oak, store.get("r1")!!.filed)
    }

    /** Filed means the team can read it, so taking it back has to get there. */
    @Test fun `taken back out of its client, even if the answer to filing it was lost`() = runBlocking {
        store.sample()
        store.update("r1") { it.filedUnder(harbour) }
        uploader.run("u1")
        assertEquals(harbour, store.get("r1")!!.shownClient)
        store.update("r1") { it.filedUnder(null) }
        assertNull(store.get("r1")!!.shownClient)
        assertNull(uploader.run("u1"))
        assertEquals("""{"clientId":null}""", foundry.changes.last())

        store.update("r1") { it.filedUnder(oak) }
        foundry.instead += "PATCH /note1" to foundry.answer(504)
        now = uploader.run("u1")!!
        store.update("r1") { it.filedUnder(null) }
        assertNull(uploader.run("u1"))
        assertEquals("""{"clientId":null}""", foundry.changes.last())
        assertFalse(store.get("r1")!!.owesChange)
    }

    @Test fun `a change to a note Foundry has is told at once, and kept if it can't be`() = runBlocking {
        store.sample()
        uploader.run("u1")
        foundry.asked.clear()
        store.update("r1") { it.filedUnder(harbour) }
        foundry.instead += "PATCH /note1" to foundry.answer(500)
        uploader.tell("r1")
        assertTrue(store.get("r1")!!.owesChange)
        uploader.tell("r1")
        assertFalse(store.get("r1")!!.owesChange)
        assertEquals("only that", listOf("PATCH /note1", "PATCH /note1"), foundry.asked)
    }

    @Test fun `a title changed after a start whose answer was lost still gets there`() = runBlocking {
        store.sample()
        foundry.instead += "POST /uploads" to foundry.answer(504)
        now = uploader.run("u1")!!
        store.update("r1") { it.renamedTo("Second") }
        uploader.run("u1")
        assertEquals(listOf("""{"title":"Second"}"""), foundry.changes)
    }

    @Test fun `a new title given after the upload began still gets there`() = runBlocking {
        store.sample()
        store.update("r1") { it.renamedTo("Before") }
        assertFalse(store.get("r1")!!.renamed)
        foundry.instead += "POST /uploads/up1/complete" to foundry.answer(500)
        now = uploader.run("u1")!!
        store.update("r1") { it.renamedTo(" Kick-off ") }
        assertTrue(store.get("r1")!!.renamed)
        uploader.run("u1")
        assertTrue("PATCH /note1" in foundry.asked)
        assertEquals("Kick-off" to false, store.get("r1")!!.let { it.title to it.renamed })
    }

    @Test fun `it says so once, when a note is written`() = runBlocking {
        store.sample(); transcribed()
        val written = ArrayList<Pair<String, String>>()
        uploader.run("u1", {}) { title, id -> written += title to id }
        assertEquals(listOf("Weekly catch-up" to "note1"), written)
    }

    @Test fun `being signed out stops it with nothing lost`() = runBlocking {
        store.sample()
        foundry.instead += "POST /uploads" to foundry.answer(401)
        assertEquals(ApiError.SignedOut, runCatching { uploader.run("u1") }.exceptionOrNull())
        assertEquals(LocalRecording.Upload(offered = true), upload())
    }
}
