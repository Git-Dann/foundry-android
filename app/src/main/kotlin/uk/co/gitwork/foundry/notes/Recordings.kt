package uk.co.gitwork.foundry.notes

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uk.co.gitwork.foundry.FoundryApp
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.NotesApi
import uk.co.gitwork.foundry.core.recorder.CaptureEngine
import uk.co.gitwork.foundry.core.recorder.CaptureMode
import uk.co.gitwork.foundry.core.recorder.CaptureStatus
import uk.co.gitwork.foundry.core.recorder.LocalRecording
import uk.co.gitwork.foundry.core.recorder.PackStore
import uk.co.gitwork.foundry.core.recorder.RecordingStore
import uk.co.gitwork.foundry.core.recorder.SpeechPack
import uk.co.gitwork.foundry.core.recorder.StartResult
import uk.co.gitwork.foundry.core.recorder.StopReason
import uk.co.gitwork.foundry.core.recorder.Transcriber
import uk.co.gitwork.foundry.core.recorder.TranscriptState
import uk.co.gitwork.foundry.core.recorder.Uploader
import java.io.File

/**
 * Recordings on this phone, from the Record button to Foundry having them: recorded, written out here,
 * sent. One for the whole app, because all of it goes on with no screen open.
 */
class Recordings(private val app: FoundryApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store = RecordingStore(File(app.filesDir, "recordings"))
    val packs = PackStore(File(app.noBackupFilesDir, "speech"))
    val engine = CaptureEngine(store, scope, { PhoneMicrophone(app) }, { app.filesDir.usableSpace })
    val transcriber = Transcriber(store, PhoneSpeechModels(packs, scope))
    private val uploader = Uploader(store, app.api, ::refuse)
    private val uploading = Mutex()
    private val sendingNow = MutableStateFlow<String?>(null)

    /** The recording being sent at this moment. */
    val sending: StateFlow<String?> = sendingNow

    /** Whoever is signed in. Recordings belong to the person who made them. */
    val owner: String? get() = app.api.credentials.current()?.subject
    val hasSpeech: Boolean get() = packs.has(SpeechPack.TRANSCRIPTION)
    val isRecording: Boolean get() = engine.status.value is CaptureStatus.Active

    /** A recording cut off last time is put right before this one touches anything, and only once. */
    private val recovered = scope.async(start = CoroutineStart.LAZY) { store.recover() }

    init {
        scope.launch {
            engine.status.collect { status ->
                if (status !is CaptureStatus.Stopped) return@collect
                if (status.kept) { transcriber.queue(status.id); work() }
                if (status.reason != StopReason.PERSON && !isOnScreen) NoteNotices.stopped(app, status)
            }
        }
    }

    /** Someone is signed in: whatever was left undone carries on. */
    fun start() {
        scope.launch {
            recovered.await()
            store.prune(System.currentTimeMillis())
            // One left running by whoever was signed in before isn't this person's to see.
            (engine.status.value as? CaptureStatus.Active)?.let { if (store.get(it.id)?.owner != owner) engine.stop() }
            mine().forEach { r ->
                transcriber.queue(r.id)
                // They've opened the app: no need to sit out the rest of a wait.
                store.update(r.id) { it.copy(upload = it.upload.copy(nextAt = 0)) }
            }
            work()
        }
    }

    /** Signed out. What hasn't reached Foundry stays on the phone for when they're back. */
    suspend fun stop(alsoRecording: Boolean) {
        if (alsoRecording) engine.stop()
        NoteWork.cancel(app)
    }

    suspend fun record(mode: CaptureMode, client: LocalRecording.Filing? = null): StartResult {
        recovered.await()
        val owner = owner ?: return StartResult.NoMicrophone("Sign in first.")
        val result = engine.start(owner, mode, client)
        if (result is StartResult.Started) RecordingService.start(app)
        return result
    }

    /** What Foundry wouldn't take for a recording, kept until it's been read: it can happen with no screen open. */
    val refused: Flow<String> = app.prefs.flow(REFUSED, "")
    suspend fun refusedRead() = app.prefs.set(REFUSED, null)
    private suspend fun refuse(why: String) = app.prefs.set(REFUSED, why)

    /** Everything of theirs still on this phone, newest first. */
    suspend fun mine(): List<LocalRecording> = store.load().filter { it.owner == owner }

    /** Asks for whatever there is to do. Safe to call at any time. */
    suspend fun work() {
        val mine = mine()
        if (hasSpeech && Transcriber.next(mine) != null) NoteWork.transcribe(app)
        val owner = owner ?: return
        if (mine.any { Uploader.wants(it, owner) }) NoteWork.upload(app, wifiOnly = app.prefs.get(WIFI_ONLY) == true)
    }

    suspend fun tryAgain(id: String) {
        if (store.get(id)?.isUnfinished == true) store.recover((engine.status.value as? CaptureStatus.Active)?.id)
        transcriber.queue(id, again = true)
        store.update(id) { it.copy(upload = it.upload.copy(stuck = false, nextAt = 0, attempts = 0, problem = null)) }
        work()
    }

    suspend fun delete(id: String) {
        if ((engine.status.value as? CaptureStatus.Active)?.id == id) engine.stop()
        store.delete(id)
        work()
    }

    suspend fun file(id: String, client: LocalRecording.Filing?) =
        change(id, { it.filedUnder(client) }) { NotesApi.change(it, client = FieldChange(client?.id)) }

    suspend fun rename(id: String, title: String) = change(id, { it.renamedTo(title) }) { NotesApi.change(it, title = title) }

    /** The phone may have let go of it a moment ago, with the page still open. Foundry is told directly then. */
    private suspend fun change(id: String, change: (LocalRecording) -> LocalRecording, tell: (String) -> Endpoint<Empty>) {
        val r = store.update(id) { if (it.finished) it else change(it) }
        if (r != null && !r.finished) {
            // Not on the page's scope: they may leave it before this is done.
            scope.launch {
                if (r.owesChange) uploading.withLock { uploader.tell(id) }
                work()
            }
            return
        }
        val note = r?.upload?.noteId ?: store.noteOf(id) ?: return
        try { app.api.send(tell(note)) } catch (e: ApiError) { refuse("Your change couldn\u2019t be saved. ${e.message}") }
    }

    /** One go at everything waiting to be sent. Returns when to look again, or null if nothing is. */
    suspend fun upload(): Long? = uploading.withLock {
        val owner = owner ?: return null
        uploader.run(owner, { sendingNow.value = it }) { title, note -> if (!isOnScreen) NoteNotices.written(app, title, note) }
    }

    /** Writes out what's waiting, oldest first, stepping aside while something is being recorded. */
    suspend fun transcribe(keepGoing: () -> Boolean, onStart: suspend (LocalRecording) -> Unit) {
        while (hasSpeech && !isRecording && keepGoing()) {
            val next = Transcriber.next(mine()) ?: break
            onStart(next)
            if (transcriber.run(next.id) { keepGoing() && !isRecording }) work()
            // Put back in the queue because it was told to stop, not because it failed.
            else if (store.get(next.id)?.transcript?.state == TranscriptState.QUEUED) break
        }
    }

    private val isOnScreen: Boolean get() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    companion object {
        /** Off unless they ask: an hour of sound is about 115 MB. */
        val WIFI_ONLY = booleanPreferencesKey("notes.wifiOnly")
        private val REFUSED = stringPreferencesKey("notes.refused")
    }
}
