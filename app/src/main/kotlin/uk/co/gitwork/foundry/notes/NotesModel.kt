package uk.co.gitwork.foundry.notes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.NoteFilter
import uk.co.gitwork.foundry.core.model.NoteList
import uk.co.gitwork.foundry.core.model.NoteRow
import uk.co.gitwork.foundry.core.model.NoteStatus
import uk.co.gitwork.foundry.core.model.Notes
import uk.co.gitwork.foundry.core.model.NotesApi
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.state
import uk.co.gitwork.foundry.core.recorder.LocalRecording
import uk.co.gitwork.foundry.core.recorder.Stage
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.ui.Loadable
import java.time.Instant

/** One line of the list: a note in Foundry, or a recording that's still on its way there. */
data class NoteItem(
    val id: String,
    val title: String,
    val at: Instant,
    val lengthMs: Long,
    val client: TaskClientRef? = null,
    val summary: String? = null,
    val state: String? = null,
    val failed: Boolean = false,
    val local: LocalRecording? = null,
)

/** Everyone's own recordings: Foundry's list, and what's still on this phone in front of it. */
class NotesModel(private val app: AppModel) : ViewModel() {
    private val recordings = app.recordings
    var state by mutableStateOf<Loadable<NoteList>>(Loadable.Loading)
        private set
    /** Mine, still here. One that has just gone to Foundry stays until Foundry's list has it. */
    var locals by mutableStateOf<List<LocalRecording>>(emptyList())
        private set
    /** Notes with no words in them that Foundry hasn't been told about yet, so its list still has them waiting. */
    private var silent by mutableStateOf<Set<String>>(emptySet())
    var query by mutableStateOf("")
    var filter by mutableStateOf(NoteFilter.ALL)
    var error by mutableStateOf<ApiError?>(null)

    init {
        viewModelScope.launch {
            recordings.refused.collect { why ->
                if (why.isEmpty()) return@collect
                error = ApiError.Rejected(why)
                recordings.refusedRead()
            }
        }
        viewModelScope.launch {
            recordings.store.load()
            recordings.store.recordings.collect { all ->
                val mine = all.filter { it.owner == recordings.owner && !it.deleting && !it.finished }
                val gone = locals.filter { old -> old.upload.noteId != null && all.none { it.id == old.id && !it.finished } }
                silent = all.filter { it.owner == recordings.owner && it.nothingHeard }.mapNotNull { it.upload.noteId }.toSet()
                locals = (mine + gone).sortedByDescending { it.startedAt }
                if (gone.isNotEmpty()) { refresh(); locals = locals.filter { l -> gone.none { it.id == l.id } } }
            }
        }
    }

    suspend fun refresh() {
        if (state.valueOrNull == null) app.api.cached(NotesApi.list())?.let { state = Loadable.Ready(it) }
        try {
            state = Loadable.Ready(app.api.send(NotesApi.list()))
        } catch (e: ApiError) {
            if (state.valueOrNull == null) state = Loadable.Failed(e) else if (e != ApiError.Offline) error = e
        }
    }

    /** Foundry is writing one now, so it's worth looking again soon. */
    val isWaiting: Boolean get() = state.valueOrNull?.recordings.orEmpty().any { it.status == NoteStatus.TRANSCRIBED }

    fun items(hasSpeech: Boolean, sending: String?): List<NoteItem> {
        val rows = state.valueOrNull?.recordings.orEmpty()
        val here = locals.filter { l -> l.isUnfinished || rows.none { it.id == l.upload.noteId && it.status == NoteStatus.SUMMARISED } }
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        val local = here.filter { l ->
            val filed = l.shownClient != null
            Notes.matches(words, l.title, l.shownClient?.name) && (filter == NoteFilter.ALL || (filter == NoteFilter.FILED) == filed)
        }.map { l ->
            val stage = Stage.of(l, hasSpeech, sending == l.id)
            NoteItem(
                l.id, l.title, Instant.ofEpochMilli(l.startedAt), l.durationMs, l.shownClient?.let { TaskClientRef(it.id, it.name, slug(it.id)) },
                state = stage.label, failed = stage.failed, local = l,
            )
        }
        val held = here.mapNotNull { it.upload.noteId }.toSet()
        val notes = Notes.find(rows, query, filter).filter { it.id !in held }.map { it.item }
        return (local + notes).sortedByDescending { it.at }
    }

    private fun slug(clientId: String) = app.clientBook.clients?.firstOrNull { it.id == clientId }?.slug.orEmpty()

    private val NoteRow.item get() = NoteItem(id, title, startedAt ?: Instant.EPOCH, durationMs ?: 0, client, summary, if (id in silent) Stage.NothingHeard.label else status.state?.label, status.state?.failed == true)

    /** Something was changed on the note's own page. */
    fun changed(id: String, change: (NoteRow) -> NoteRow?) {
        val list = state.valueOrNull ?: return
        state = Loadable.Ready(list.copy(recordings = list.recordings.mapNotNull { if (it.id == id) change(it) else it }))
    }

    fun file(item: NoteItem, client: TaskClientRef?) {
        if (item.local != null) { viewModelScope.launch { recordings.file(item.id, client?.let { LocalRecording.Filing(it.id, it.name) }) }; return }
        optimistic({ changed(item.id) { it.copy(client = client) } }) { app.api.send(NotesApi.change(item.id, client = FieldChange(client?.id))) }
    }

    fun delete(item: NoteItem) {
        if (item.local != null) {
            locals = locals.filter { it.id != item.id }
            viewModelScope.launch { recordings.delete(item.id) }
        } else optimistic({ changed(item.id) { null } }) { app.api.send(NotesApi.delete(item.id)) }
    }

    /** Shown at once, and put back with the reason if Foundry says no. */
    private fun optimistic(change: () -> Unit, send: suspend () -> Unit) {
        val before = state
        change()
        viewModelScope.launch { try { send() } catch (e: ApiError) { state = before; error = e } }
    }
}

/** What a row says about a recording that isn't a note yet. */
internal val Stage.label: String
    get() = when (this) {
        Stage.Recording -> "Recording"
        Stage.Unreadable -> "Couldn\u2019t be read"
        Stage.NeedsSpeech -> "Waiting for the speech download"
        is Stage.Transcribing -> percent?.let { "Transcribing, $it%" } ?: "Waiting to transcribe"
        is Stage.TranscriptFailed -> "Couldn\u2019t transcribe"
        is Stage.Uploading -> "Uploading, $percent%"
        is Stage.WaitingToUpload -> "Waiting to upload"
        is Stage.UploadFailed -> "Couldn\u2019t upload"
        Stage.WritingSummary -> "Writing the summary"
        Stage.NothingHeard -> "Nothing heard"
    }

internal val Stage.failed: Boolean get() = this is Stage.Unreadable || this is Stage.TranscriptFailed || this is Stage.UploadFailed

/** The sentence under it on the note's own page. */
internal val Stage.detail: String
    get() = when (this) {
        Stage.Recording -> "This is being recorded now."
        Stage.Unreadable -> "Your phone couldn\u2019t read this recording back. It\u2019s been kept, and is tried again each time the app opens."
        Stage.NeedsSpeech -> "Your phone turns recordings into text, and needs a one-off download to do it. The recording is safe here until then."
        is Stage.Transcribing -> "This happens on your phone, and carries on if you leave."
        is Stage.TranscriptFailed -> why
        is Stage.Uploading -> "It carries on if you leave."
        is Stage.WaitingToUpload -> "${why ?: "It goes as soon as there\u2019s a connection."} The recording is safe on this phone."
        is Stage.UploadFailed -> "$why The recording is still safe on this phone."
        Stage.WritingSummary -> "Foundry has the transcript. A summary usually takes a minute or two."
        Stage.NothingHeard -> "No words were found in this recording."
    }
