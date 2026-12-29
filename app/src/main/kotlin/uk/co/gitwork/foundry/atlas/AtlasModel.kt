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

/**
 * What Atlas knows about the whole business: which clients you may ask about, how each is running,
 * and the last twelve months. Everything comes through Foundry.
 */
class AtlasModel(private val api: ApiClient) : ViewModel() {
    var directory by mutableStateOf<Loadable<AtlasDirectory>>(Loadable.Loading)
        private set
    var year by mutableStateOf<Loadable<AtlasYear>>(Loadable.Loading)
        private set

    /** Why the last look failed. What was known before stays on the page, but it's no longer called connected. */
    var failure by mutableStateOf<ApiError?>(null)
        private set
    val isOnline: Boolean get() = failure == null && directory.valueOrNull?.online == true
    val state: String
        get() = if (failure != null) "Couldn\u2019t reach it" else directory.valueOrNull?.let { if (it.online) "Connected" else "Offline" } ?: "Connecting\u2026"

    /** Foundry won't answer this person or this business, so Atlas isn't shown to them at all. */
    var isRefused by mutableStateOf(false)
        private set

    suspend fun loadDirectory() {
        try {
            val fresh = (api.atlas(AtlasApi.directory()) as? AtlasReply.Directory ?: return).directory
            directory = Loadable.Ready(fresh)
            failure = null
            isRefused = false
        } catch (error: ApiError) {
            if (error is ApiError.Forbidden) isRefused = true
            val isKnown = directory.valueOrNull != null
            // Asked too often says nothing about whether Atlas is there.
            if (isKnown && error == ApiError.RateLimited) return
            failure = error
            if (!isKnown) directory = Loadable.Failed(error)
        }
    }

    /** Twelve months, with the Mac's email counts when it's there and Foundry's own tasks when not. */
    suspend fun load() {
        coroutineScope {
            // Foundry's own count is quick, so the chart is there while the Mac adds its part.
            launch { loadYear(AtlasApi.flow(), hasMail = false) }
            launch { loadDirectory() }
        }
        if (directory.valueOrNull?.online == true) loadYear(AtlasApi.year(), hasMail = true)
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
