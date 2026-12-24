package uk.co.gitwork.foundry

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.runBlocking
import org.junit.Test
import uk.co.gitwork.foundry.core.recorder.CaptureMode
import uk.co.gitwork.foundry.core.recorder.CaptureState
import uk.co.gitwork.foundry.core.recorder.CaptureStatus
import uk.co.gitwork.foundry.core.recorder.LocalRecording
import uk.co.gitwork.foundry.core.recorder.SpokenLine
import uk.co.gitwork.foundry.core.recorder.TranscriptState
import uk.co.gitwork.foundry.notes.Recorder
import uk.co.gitwork.foundry.notes.RecordingSettingsSheet
import uk.co.gitwork.foundry.notes.SpeechDownload
import uk.co.gitwork.foundry.notes.SpeechRow
import uk.co.gitwork.foundry.shell.AskNoteRoute
import uk.co.gitwork.foundry.shell.NoteRoute
import uk.co.gitwork.foundry.shell.NotesRoute
import uk.co.gitwork.foundry.shell.Tab
import kotlin.math.abs
import kotlin.math.sin

class NoteShots(look: Look) : ScreenshotTest(look) {
    private fun tap(text: String) = compose.onAllNodes(hasText(text)).onLast().performClick()
    private fun press(what: String) = compose.onAllNodes(hasContentDescription(what)).onLast().performClick()
    private fun reveal(text: String) = compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(text))
    private val note = NoteRoute("n1")

    private fun recorded(id: String, title: String, change: (LocalRecording) -> LocalRecording) = runBlocking {
        val made = LocalRecording(
            id, "me", title, CaptureMode.MEETING, System.currentTimeMillis() - 900_000, 754_000, CaptureState.SAVED, listOf(LocalRecording.Part(0, 24_128_044, 754_000, "0")),
        )
        app.recordings.store.add(change(made))
    }

    @Test fun list() = shot("notes", NotesRoute, Tab.NOTES)

    @Test fun onThisPhone() {
        recorded("a", "Kick-off with the clinics") { it.copy(transcript = LocalRecording.Transcript(TranscriptState.RUNNING, progressMs = 300_000)) }
        recorded("b", "Phone call, Tuesday") { it.copy(startedAt = it.startedAt - 60_000, transcript = LocalRecording.Transcript(TranscriptState.READY, lines = listOf(SpokenLine(0, 900, "Hello")))) }
        recorded("c", "Walk to the station") { it.copy(startedAt = it.startedAt - 120_000, transcript = LocalRecording.Transcript(TranscriptState.FAILED, problem = "The speech files on this phone are damaged.")) }
        shot("notes-local", NotesRoute, Tab.NOTES)
    }

    @Test fun unreadable() {
        recorded("d", "Site visit") { it.copy(capture = CaptureState.UNREADABLE) }
        shot("note-unreadable", NoteRoute("d"), Tab.NOTES)
    }

    @Test fun waiting() {
        recorded("b", "Phone call, Tuesday") {
            it.copy(
                bookmarks = listOf(61_000, 402_000),
                transcript = LocalRecording.Transcript(TranscriptState.READY, lines = listOf(SpokenLine(400, 5_200, "Can you hear me? I\u2019m on the train.", 1), SpokenLine(5_900, 9_000, "Just about. Shall we do the list?", 2))),
            )
        }
        shot("note-waiting", NoteRoute("b"), Tab.NOTES)
    }

    @Test fun search() = shot("notes-search", NotesRoute, Tab.NOTES) { compose.onNode(hasSetTextAction()).performTextInput("tide") }
    @Test fun kinds() = shot("notes-kinds", NotesRoute, Tab.NOTES) { press("What kind") }
    @Test fun consent() = shot("notes-consent", NotesRoute, Tab.NOTES) { press("What kind"); settle(); tap("Meeting") }
    @Test fun setUp() = shot("notes-speech", NotesRoute, Tab.NOTES) { tap("Set up transcripts") }
    @Test fun summary() = shot("note", note, Tab.NOTES)
    @Test fun summaryFoot() = shot("note-foot", note, Tab.NOTES) { reveal("Open questions") }
    @Test fun transcript() = shot("note-transcript", note, Tab.NOTES) { tap("Transcript") }
    @Test fun voice() = shot("note-voice", note, Tab.NOTES) { tap("Transcript"); settle(); compose.onAllNodes(hasText("Speaker 3")).onFirst().performClick() }
    @Test fun action() = shot("note-action", note, Tab.NOTES) { reveal("Send the reminder wording"); tap("Send the reminder wording") }
    @Test fun task() = shot("note-task", note, Tab.NOTES) { reveal("Send the reminder wording"); tap("Send the reminder wording"); settle(); tap("Make a task") }
    @Test fun menu() = shot("note-menu", note, Tab.NOTES) { press("More") }
    @Test fun writing() = shot("note-writing", NoteRoute("n0"), Tab.NOTES)
    @Test fun failed() = shot("note-failed", NoteRoute("n4"), Tab.NOTES)
    @Test fun ask() = shot("note-ask", AskNoteRoute("n1", "Booking app check-in"), Tab.NOTES)
    @Test fun answer() = shot("note-answer", AskNoteRoute("n1", "Booking app check-in"), Tab.NOTES) { tap("What was agreed?") }

    private val levels = List(120) { abs(sin(it / 5f) * sin(it / 17f)) * 0.9f + 0.06f }
    @Test fun recorder() = shot("recorder") { Recorder(CaptureStatus.Active("x", "Meeting", CaptureMode.MEETING, elapsedMs = 754_000, levels = levels, bookmarks = 2), null, {}, {}, {}, {}, {}) }
    @Test fun paused() = shot("recorder-paused") { Recorder(CaptureStatus.Active("x", "Meeting", CaptureMode.MEETING, isPaused = true, isSilenced = true, elapsedMs = 3_754_000, levels = levels), LocalRecording.Filing("c-harbour", "Harbour Health"), {}, {}, {}, {}, {}) }
    @Test fun downloading() = shot("notes-downloading") { SpeechRow(SpeechDownload.Running(42)) {} }
    @Test fun settings() = shot("notes-settings") { RecordingSettingsSheet {} }
}
