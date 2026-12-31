package uk.co.gitwork.foundry.atlas

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.AtlasApi
import uk.co.gitwork.foundry.core.model.AtlasDirectory
import uk.co.gitwork.foundry.core.model.AtlasEvidence
import uk.co.gitwork.foundry.core.model.AtlasReply
import uk.co.gitwork.foundry.core.model.AtlasYear
import uk.co.gitwork.foundry.core.model.atlas
import uk.co.gitwork.foundry.ui.Loadable

/** Whether the Work Mac is there, as far as Foundry has said since the app opened. */
enum class AtlasStatus(val words: String) {
    CONNECTING("Connecting\u2026"), CONNECTED("Connected"), OFFLINE("Offline"), UNREACHABLE("Couldn\u2019t reach it");

    /** Its light is on until something says otherwise. */
    val isLit: Boolean get() = this == CONNECTING || this == CONNECTED
}

/**
 * What Atlas knows about the whole business: which clients you may ask about, how each is running,
 * and the last twelve months. Everything comes through Foundry.
 */
class AtlasModel(private val api: ApiClient) : ViewModel() {
    /** What Foundry said last, which may be from before the app was opened: [status] says how it is now. */
    var directory by mutableStateOf<Loadable<AtlasDirectory>>(Loadable.Loading)
        private set
    var year by mutableStateOf<Loadable<AtlasYear>>(Loadable.Loading)
        private set

    /** Why the last look failed. What was known before stays on the page, but it's no longer called connected. */
    var failure by mutableStateOf<ApiError?>(null)
        private set
    var status by mutableStateOf(AtlasStatus.CONNECTING)
        private set
    private var reading: Job? = null

    /** Foundry won't answer this person or this business, so Atlas isn't shown to them at all. */
    var isRefused by mutableStateOf(false)
        private set

    /** The read is the model's own, not the page's that asked, so scrolling away never leaves it half done. */
    suspend fun loadDirectory() {
        val now = reading?.takeIf { it.isActive } ?: viewModelScope.launch { readDirectory() }.also { reading = it }
        now.join()
    }

    private suspend fun readDirectory() {
        if (directory.valueOrNull == null) (api.cached(AtlasApi.directory()) as? AtlasReply.Directory)?.let { directory = Loadable.Ready(it.directory) }
        try {
            // Anything but a directory is Foundry unable to say, and must not be taken for silence.
            val fresh = (api.atlas(AtlasApi.directory()) as? AtlasReply.Directory ?: throw ApiError.Server("Foundry couldn\u2019t say how Atlas is. Try again shortly.")).directory
            directory = Loadable.Ready(fresh)
            status = if (fresh.online) AtlasStatus.CONNECTED else AtlasStatus.OFFLINE
            failure = null
            isRefused = false
        } catch (error: ApiError) {
            if (error is ApiError.Forbidden) {
                isRefused = true
                api.forget(AtlasApi.directory())
            }
            // Asked too often says nothing about whether Atlas is there.
            if (status != AtlasStatus.CONNECTING && error == ApiError.RateLimited) return
            failure = error
            status = AtlasStatus.UNREACHABLE
            if (directory.valueOrNull == null) directory = Loadable.Failed(error)
        }
    }

    /** Twelve months, with the Mac's email counts when it's there and Foundry's own tasks when not. */
    suspend fun load() {
        coroutineScope {
            // Foundry's own count is quick, so the chart is there while the Mac adds its part.
            launch { loadYear(AtlasApi.flow(), hasMail = false) }
            launch { loadDirectory() }
        }
        if (status == AtlasStatus.CONNECTED) loadYear(AtlasApi.year(), hasMail = true)
    }

    private suspend fun loadYear(endpoint: Endpoint<AtlasReply>, hasMail: Boolean) {
        try {
            val fresh = (api.atlas(endpoint) as? AtlasReply.Year ?: return).year
            // Foundry's count has no email in it, so it never takes away what the Mac gave.
            if (hasMail || year.valueOrNull?.hasMail != true) year = Loadable.Ready(fresh)
        } catch (failure: ApiError) {
            if (year.valueOrNull == null) year = Loadable.Failed(failure)
        }
    }
}

/** One client: ask Atlas about it and see the passages it answers from. */
class AtlasAskModel(private val api: ApiClient, private val slug: String) : ViewModel() {
    val draft = TextFieldState()
    var asked by mutableStateOf("")
        private set
    var isAsking by mutableStateOf(false)
        private set
    var answer by mutableStateOf<Loadable<List<AtlasEvidence>>?>(null)
        private set
    private var work: Job? = null

    fun ask(question: String) {
        if (isAsking) return
        asked = question.trim()
        if (!AtlasApi.canAsk(question)) {
            answer = Loadable.Failed(ApiError.Rejected("A question needs between 3 and 400 characters."))
            return
        }
        isAsking = true
        answer = null
        work = viewModelScope.launch {
            try {
                val reply = api.atlas(AtlasApi.ask(slug, asked))
                answer = if (reply is AtlasReply.Evidence) Loadable.Ready(reply.passages)
                else Loadable.Failed(ApiError.Server("Atlas couldn\u2019t answer that. Try again shortly."))
            } catch (failure: ApiError) {
                answer = Loadable.Failed(failure)
            } finally {
                isAsking = false
            }
        }
    }

    /** The question goes back in the box, so nothing has to be typed twice. */
    fun stop() {
        work?.cancel()
        isAsking = false
        if (draft.text.isEmpty()) draft.edit { replace(0, length, asked) }
    }
}
