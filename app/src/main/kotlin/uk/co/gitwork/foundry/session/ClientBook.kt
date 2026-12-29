package uk.co.gitwork.foundry.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.ClientsApi

/** The clients this person can open. One list of active ones for the whole app: the Clients tab, the menu, search and every picker. */
class ClientBook(private val api: ApiClient, private val mayOpen: () -> Boolean) {
    var clients by mutableStateOf<List<ClientSummary>?>(null)
        private set
    var failure by mutableStateOf<ApiError?>(null)
        private set

    /** Leads, then paused clients, for the Clients tab alone. As on the web, the server sends leads to Super Admins only. */
    var others by mutableStateOf<List<ClientSummary>?>(null)
        private set
    /** Why [others] is short, when nothing was kept to show in its place. */
    var othersFailure by mutableStateOf<ApiError?>(null)

    /** The ones a menu offers, and none for someone without Portal. One made from a proposal alone (`client_…`) has no page of its own yet. */
    val menu: List<ClientSummary> get() = clients.orEmpty().takeIf { mayOpen() }.orEmpty().filter { !it.id.startsWith("client_") && it.status.uppercase() != "ARCHIVED" }

    fun find(slug: String): ClientSummary? = clients?.firstOrNull { it.slug == slug } ?: others?.firstOrNull { it.slug == slug }

    /** Shows what was kept, then asks Foundry. */
    suspend fun refresh() {
        if (clients == null) clients = api.cached(ClientsApi.list())?.clients
        active()()
    }

    /** The active ones and the [others], put in place together, so a client that was just paused is never missing from both. */
    suspend fun refreshAll() = coroutineScope {
        if (clients == null) clients = api.cached(ClientsApi.list())?.clients
        if (others == null) others = OTHERS.mapNotNull { api.cached(ClientsApi.list(status = it))?.clients }.flatten().ifEmpty { null }
        var why: ApiError? = null
        val answers = OTHERS.map { status ->
            async {
                try { api.send(ClientsApi.list(status = status)).clients } catch (error: ApiError) {
                    api.cached(ClientsApi.list(status = status))?.clients ?: emptyList<ClientSummary>().also { why = error }
                }
            }
        }
        val show = active()
        val found = answers.awaitAll().flatten()
        show()
        others = found
        othersFailure = why
    }

    /** Asks for the active ones. What it returns puts the answer in place. */
    private suspend fun active(): () -> Unit = try {
        val fresh = api.send(ClientsApi.list()).clients
        ({ clients = fresh; failure = null })
    } catch (error: ApiError) {
        { failure = error }
    }

    fun clear() { clients = null; failure = null; others = null; othersFailure = null }

    private companion object { val OTHERS = listOf("LEAD", "INACTIVE") }
}
