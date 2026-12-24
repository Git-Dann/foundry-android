package uk.co.gitwork.foundry

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import uk.co.gitwork.foundry.core.model.NoteFilter
import uk.co.gitwork.foundry.core.model.NoteMessage
import uk.co.gitwork.foundry.core.recorder.CaptureMode
import uk.co.gitwork.foundry.core.recorder.CaptureState
import uk.co.gitwork.foundry.core.recorder.LocalRecording
import uk.co.gitwork.foundry.notes.NoteChat
import uk.co.gitwork.foundry.notes.NoteModel
import uk.co.gitwork.foundry.notes.NotesModel
import uk.co.gitwork.foundry.samples.Samples
import uk.co.gitwork.foundry.session.AppModel

/** The phone's own recordings and Foundry's notes, read as one list. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class NoteTests {
    private val app by lazy { AppModel(ApplicationProvider.getApplicationContext()).also { run { Samples.signIn!!(it) } } }

    private fun recording(id: String, noteId: String? = null, change: (LocalRecording) -> LocalRecording = { it }) = run {
        app.recordings.store.add(change(LocalRecording(
            id, "me", "On the phone", CaptureMode.MEETING, System.currentTimeMillis(), 60_000, CaptureState.SAVED, listOf(LocalRecording.Part(0, 10, 60_000, "x")),
            upload = LocalRecording.Upload(noteId = noteId),
        )))
    }

    private fun list(count: Int = 1) = NotesModel(app).also { model -> run { model.refresh() }; until { model.locals.size == count } }
    private fun NotesModel.shown() = items(hasSpeech = false, sending = null)

    @Test fun `a recording Foundry already has is one line, not two`() {
        recording("local", noteId = "n0")
        val shown = list().shown()
        assertEquals("local", shown.first().id)
        assertEquals("Waiting for the speech download", shown.first().state)
        assertFalse(shown.any { it.id == "n0" })
    }

    @Test fun `a note with a summary wins over the phone's copy of it`() {
        recording("local", noteId = "n1")
        assertFalse(list().shown().any { it.id == "local" })
    }

    @Test fun `someone else's recordings, and deleted ones, aren't there`() {
        recording("mine")
        recording("theirs") { it.copy(owner = "someone-else") }
        recording("gone") { it.copy(deleting = true) }
        assertEquals(listOf("mine"), list().shown().mapNotNull { it.local?.id })
    }

    @Test fun `filed and not filed cover the phone's own too`() {
        recording("a") { it.copy(client = LocalRecording.Filing("c-harbour", "Harbour Health")) }
        val model = list()
        model.filter = NoteFilter.FILED
        assertTrue(model.shown().any { it.id == "a" } && model.shown().all { it.client != null })
        model.filter = NoteFilter.NOT_FILED
        assertTrue(model.shown().isNotEmpty() && model.shown().all { it.client == null })
    }

    @Test fun `a recording with nothing in it says so instead of waiting for ever`() {
        recording("quiet", noteId = "n0") { it.copy(finished = true, nothingHeard = true) }
        val model = NotesModel(app)
        run { model.refresh() }
        until { model.shown().first { it.id == "n0" }.state == "Nothing heard" }
    }

    @Test fun `a note opened by its recording's id finds Foundry's copy`() {
        recording("local", noteId = "n1")
        val note = NoteModel(app, list(), "local")
        until { note.note != null }
        assertEquals("n1", note.note!!.id)
    }

    @Test fun `a long chat sends its end, starting with a question`() {
        val said = List(41) { NoteMessage(if (it % 2 == 0) "user" else "assistant", "$it") }
        val sent = NoteChat.toSend(said)
        assertEquals("user", sent.first().role)
        assertEquals("40", sent.last().text)
        assertTrue(sent.size in 28..30)
        assertEquals(8_000, NoteChat.toSend(listOf(NoteMessage("user", "a".repeat(9_000)))).single().text.length)
    }

    /** Lets the phone's main thread work while waiting for it, as it does outside a test. */
    private fun <T> run(work: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.Default).async { withContext(Dispatchers.Main) { work() } }
        until { result.isCompleted }
        return runBlocking { result.await() }
    }

    private fun until(done: () -> Boolean) {
        repeat(500) {
            ShadowLooper.idleMainLooper()
            if (done()) return
            Thread.sleep(10)
        }
        error("Still waiting after five seconds")
    }
}
