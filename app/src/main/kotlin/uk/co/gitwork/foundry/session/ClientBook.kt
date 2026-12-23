package uk.co.gitwork.foundry.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.ClientsApi

/** The clients this person can open. One list for the whole app: the Clients tab, the menu, search and every picker. */
class ClientBook(private val api: ApiClient) {
    var clients by mutableStateOf<List<ClientSummary>?>(null)
        private set
    var failure by mutableStateOf<ApiError?>(null)
        private set

    /** The ones a menu offers. One made from a proposal alone (`client_…`) has no page of its own yet. */
    val menu: List<ClientSummary> get() = clients.orEmpty().filter { !it.id.startsWith("client_") && it.status.uppercase() != "ARCHIVED" }

    fun find(slug: String): ClientSummary? = clients?.firstOrNull { it.slug == slug }

    /** Shows what was kept, then asks Foundry. */
    suspend fun refresh() {
        if (clients == null) clients = api.cached(ClientsApi.list())?.clients
        try {
            clients = api.send(ClientsApi.list()).clients
            failure = null
        } catch (error: ApiError) {
            failure = error
        }
    }

    fun clear() { clients = null; failure = null }
}
