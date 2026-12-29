package uk.co.gitwork.foundry.notes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.Note
import uk.co.gitwork.foundry.core.model.NoteAction
import uk.co.gitwork.foundry.core.model.NoteStatus
import uk.co.gitwork.foundry.core.model.NotesApi
import uk.co.gitwork.foundry.core.model.SpokenEntry
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.recorder.LocalRecording
import uk.co.gitwork.foundry.session.AppModel
import java.time.Instant

/** One note, from the moment its recording stops until Foundry has written it, and after. */
class NoteModel(private val app: AppModel, private val list: NotesModel, private val id: String) : ViewModel() {
    private val recordings = app.recordings
    /** What this phone has of it, until Foundry has everything. */
    var local by mutableStateOf<LocalRecording?>(null)
        private set
    var note by mutableStateOf<Note?>(null)
        private set
    /** Why there's nothing to show. */
    var failure by mutableStateOf<ApiError?>(null)
        private set
    var error by mutableStateOf<ApiError?>(null)
    var isRetrying by mutableStateOf(false)
        private set
    private var noteId: String? = null
    private var opened = false

    init {
        viewModelScope.launch {
            recordings.store.load()
            recordings.store.recordings.collect { all ->
                val mine = all.firstOrNull { (it.id == id || it.upload.noteId == id) && it.owner == recordings.owner && !it.deleting }
                // Once Foundry has everything the phone lets go. What it was stays on screen until the note is read.
                val gone = mine == null && local != null
                if (mine != null || note != null) local = mine
                val found = mine?.upload?.noteId ?: noteId ?: id.takeIf { mine == null && !gone }
                if (!opened || found != noteId || gone) { opened = true; noteId = found; load() }
            }
        }
    }

    /** What was picked here last comes first: Foundry may not have heard it yet. */
    val title: String get() = local?.takeIf { it.renamed }?.title ?: note?.title ?: local?.title ?: list.state.valueOrNull?.recordings?.firstOrNull { it.id == id }?.title ?: "Note"
    val at: Instant? get() = note?.startedAt ?: local?.let { Instant.ofEpochMilli(it.startedAt) }
    val lengthMs: Long get() = note?.durationMs ?: local?.durationMs ?: 0
    val client: TaskClientRef? get() = local?.shownClient?.let { TaskClientRef(it.id, it.name, slug(it.id)) } ?: note?.client?.takeUnless { local?.takeBack == true }
    /** Still being made here, so the phone knows more about where it's got to than Foundry does. */
    val pending: LocalRecording? get() = local?.takeIf { !it.finished }
    /** Whatever the phone has to say about where it's got to. */
    val staged: LocalRecording? get() = pending ?: local?.takeIf { it.nothingHeard }
    /** Foundry's say what was being said. Until it has them, the phone's own will do. */
    val bookmarks: List<Note.Bookmark> get() = note?.bookmarks?.takeIf { it.isNotEmpty() } ?: local?.bookmarks.orEmpty().map { Note.Bookmark(it) }

    /** Foundry's transcript has names in it. Until there is one, the phone's own will do. */
    val transcript: List<SpokenEntry>
        get() = note?.transcriptData?.takeIf { it.isNotEmpty() } ?: local?.newTranscript()?.let { made ->
            made.segments.map { said ->
                val voice = made.turns.firstOrNull { said.start >= it.start && said.start < it.end }?.speaker
                SpokenEntry(voice?.let { "Speaker ${it.takeLast(2).toInt() + 1}" }.orEmpty(), null, said.text, said.start, said.end)
            }
        }.orEmpty()

    val sound: NoteSound?
        get() {
            local?.takeIf { !it.finished && !it.isUnfinished && it.sound.isNotEmpty() }?.let { r ->
                return NoteSound.Here(recordings.store.files(r).zip(r.sound.map { it.durationMs }))
            }
            return note?.takeIf { it.hasAudio }?.let { n -> app.api.absoluteUrl("/" + NotesApi.audioPath(n.id))?.let(NoteSound::Foundry) }
        }

    suspend fun load() {
        val id = noteId ?: return
        failure = null
        if (note == null) app.api.cached(NotesApi.note(id))?.let { note = it }
        try { note = app.api.send(NotesApi.note(id)).also(::tell) } catch (e: ApiError) { if (note == null) failure = e }
    }

    /** Looks again while Foundry is still writing. Runs for as long as the page is open. */
    suspend fun follow() {
        while (true) {
            delay(5_000)
            val id = noteId ?: continue
            val waiting = note?.status == NoteStatus.TRANSCRIBED || (note?.status == NoteStatus.AWAITING_TRANSCRIPT && (pending != null || local == null))
            if (waiting) try { note = app.api.send(NotesApi.note(id)).also(::tell) } catch (_: ApiError) { }
        }
    }

    private fun tell(note: Note) = list.changed(note.id) { note.row }
    private fun slug(clientId: String) = app.clientBook.clients?.firstOrNull { it.id == clientId }?.slug.orEmpty()

    fun rename(title: String) {
        val clean = title.trim()
        if (clean.isEmpty() || clean == this.title) return
        pending?.let { r -> show { it.copy(title = clean) }; viewModelScope.launch { recordings.rename(r.id, clean) }; return }
        change({ it.copy(title = clean) }) { NotesApi.change(it, title = clean) }
    }

    fun file(client: TaskClientRef?) {
        pending?.let { r ->
            show { it.copy(client = client) }
            viewModelScope.launch { recordings.file(r.id, client?.let { LocalRecording.Filing(it.id, it.name) }) }
            return
        }
        change({ it.copy(client = client) }) { NotesApi.change(it, client = FieldChange(client?.id)) }
    }

    fun nameSpeaker(voice: String, name: String) = change({ n ->
        val shown = NotesApi.cleanName(name).ifEmpty { "Speaker ${n.speakers.indexOfFirst { it.voice == voice } + 1}" }
        n.copy(transcriptData = n.transcriptData.map { if (it.voice == voice) it.copy(speaker = shown) else it })
    }) { NotesApi.change(it, names = mapOf(voice to name)) }

    fun setDone(action: NoteAction, done: Boolean) = change({ n -> n.copy(actionItems = n.actionItems.map { if (it.id == action.id) it.copy(done = done) else it }) }) { NotesApi.setDone(action.id, done) }

    /** While it's still on its way, the phone sends the change with the rest: one way in, so two can't cross. */
    private fun show(change: (Note) -> Note) { note = note?.let(change)?.also(::tell) }

    /** Shown at once, and put back with the reason if Foundry says no. */
    private fun change(shown: (Note) -> Note, endpoint: (String) -> uk.co.gitwork.foundry.core.api.Endpoint<*>) {
        val before = note ?: return
        note = shown(before).also(::tell)
        viewModelScope.launch { try { app.api.send(endpoint(before.id)) } catch (e: ApiError) { note = before; tell(before); error = e } }
    }

    fun tryAgain() {
        val here = pending
        viewModelScope.launch {
            if (here != null) return@launch recordings.tryAgain(here.id)
            val id = noteId ?: return@launch
            isRetrying = true
            try { note = app.api.send(NotesApi.writeSummary(id)).also(::tell) } catch (e: ApiError) { error = e; load() } finally { isRetrying = false }
        }
    }

    /** True once it's gone, or is as good as gone. */
    suspend fun delete(): Boolean {
        val here = local
        if (here != null && !here.finished) { recordings.delete(here.id); return true }
        val id = noteId ?: return true
        return try {
            app.api.send(NotesApi.delete(id))
            here?.let { recordings.store.remove(it.id) }
            list.changed(id) { null }
            true
        } catch (e: ApiError) { error = e; false }
    }
}
