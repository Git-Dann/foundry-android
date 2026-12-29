package uk.co.gitwork.foundry.search

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.SearchApi
import uk.co.gitwork.foundry.core.model.SearchHit
import uk.co.gitwork.foundry.core.model.SearchResults
import uk.co.gitwork.foundry.core.text.looselyContains
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.Prefs

/**
 * One search for everything. Clients match as you type, because the list is already on the phone;
 * tasks, requests, meetings and people come from Foundry a moment after you stop.
 */
class SearchModel(private val app: AppModel) : ViewModel() {
    val text = TextFieldState()
    var results by mutableStateOf<SearchResults?>(null)
        private set
    var isSearching by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var recents by mutableStateOf<List<String>>(emptyList())
        private set

    val query: String? get() = SearchResults.normalise(text.text.toString())

    init {
        viewModelScope.launch { recents = app.prefs.get(Prefs.RECENT_SEARCHES)?.lines()?.filter { it.isNotEmpty() }.orEmpty() }
        viewModelScope.launch {
            // A newer query cancels the one before it.
            snapshotFlow { query }.collectLatest { query ->
                failed = false
                if (query == null) { results = null; isSearching = false; return@collectLatest }
                isSearching = true
                delay(300)
                try {
                    results = app.api.send(SearchApi.search(query))
                } catch (_: ApiError) {
                    results = null
                    failed = true
                }
                isSearching = false
            }
        }
    }

    val clients: List<ClientSummary> get() {
        val words = query?.split(" ") ?: return emptyList()
        return app.clientBook.clients.orEmpty().filter { client -> words.all { client.name.looselyContains(it) } }.take(5)
    }

    val isEmpty: Boolean get() = clients.isEmpty() && groups.all { results?.visible(it).isNullOrEmpty() }

    /** What couldn't be looked in just now, in words. Null when all of it was. */
    val missed: String? get() = results?.failed.orEmpty().filter { it != SearchHit.Group.CARE }.ifEmpty { null }
        ?.let { failed -> "${failed.joinToString(" and ") { it.title }} couldn\u2019t be searched just now." }

    fun remember() {
        val query = query ?: return
        store((listOf(query) + recents.filterNot { it.equals(query, ignoreCase = true) }).take(6))
    }

    fun clearRecents() = store(emptyList())
    fun clear() = text.clearText()

    private fun store(searches: List<String>) {
        recents = searches
        viewModelScope.launch { app.prefs.set(Prefs.RECENT_SEARCHES, searches.joinToString("\n").ifEmpty { null }) }
    }

    companion object {
        val groups = listOf(SearchHit.Group.TASKS, SearchHit.Group.REQUESTS, SearchHit.Group.MEETINGS, SearchHit.Group.PEOPLE)
    }
}
