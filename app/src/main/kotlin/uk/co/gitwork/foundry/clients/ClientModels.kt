package uk.co.gitwork.foundry.clients

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.ClientDetail
import uk.co.gitwork.foundry.core.model.ClientDetailApi
import uk.co.gitwork.foundry.core.model.ClientDraft
import uk.co.gitwork.foundry.core.model.ClientFact
import uk.co.gitwork.foundry.core.model.ClientFacts
import uk.co.gitwork.foundry.core.model.ClientProjects
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.ClientsApi
import uk.co.gitwork.foundry.core.model.DeletedClient
import uk.co.gitwork.foundry.core.model.DeliveryTimeline
import uk.co.gitwork.foundry.core.model.Developer
import uk.co.gitwork.foundry.core.model.PlacementsApi
import uk.co.gitwork.foundry.core.model.Project
import uk.co.gitwork.foundry.core.model.ProjectDraft
import uk.co.gitwork.foundry.core.model.ProjectsApi
import uk.co.gitwork.foundry.core.model.canManageClients
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.ui.Loadable
import java.time.Instant

/** Runs [work] and says what went wrong in Foundry's own words, or null when it worked. */
internal suspend fun attempt(work: suspend () -> Unit): String? =
    try { work(); null } catch (error: ApiError) { error.message }

/** The Clients tab. The clients themselves are the app's one client book. */
class ClientsModel(private val app: AppModel) : ViewModel() {
    /** Deleted clients, for those who can bring one back. */
    var deleted by mutableStateOf<List<DeletedClient>>(emptyList())
        private set

    init { viewModelScope.launch { refresh() } }

    suspend fun refresh() = coroutineScope {
        launch { app.clientBook.refreshAll() }
        launch { loadDeleted() }
        Unit
    }

    private suspend fun loadDeleted() {
        if (app.me?.canManageClients != true) return
        attempt { deleted = app.api.send(ClientsApi.deleted()).clients }
    }

    suspend fun restore(client: DeletedClient) = attempt {
        app.api.send(ClientsApi.restore(client.slug))
        deleted = deleted - client
        app.clientBook.refreshAll()
    }
}

/** What the page has open over it. */
internal sealed interface Open {
    data object Edit : Open
    data object Pause : Open
    data object Delete : Open
    data object AddDeveloper : Open
    data object AddProject : Open
    data class EditProject(val project: Project) : Open
    data class Person(val member: TeamMember) : Open
}

/**
 * Everything on a client's page, loaded side by side. Each part stands alone: one that fails (facts
 * are team-only; the timeline can be slow) leaves the rest of the page working.
 */
class ClientModel(private val app: AppModel, private val route: ClientRoute) : ViewModel() {
    /** A new name brings a new address. */
    var slug by mutableStateOf(route.slug)
        private set
    var detail by mutableStateOf<ClientDetail?>(null)
        private set
    var projects by mutableStateOf<ClientProjects?>(null)
        private set
    var facts by mutableStateOf<ClientFacts?>(null)
        private set
    var timeline by mutableStateOf<DeliveryTimeline?>(null)
        private set
    var hasLoaded by mutableStateOf(false)
        private set
    /** Why the client itself didn't load last time; anything kept from before still shows. */
    var failure by mutableStateOf<ApiError?>(null)
        private set

    /** Kept here so a form or a sheet is still open when the phone is turned. */
    internal var open by mutableStateOf<Open?>(null)

    /** The list's copy, or what a link or the page itself knows until the list has it. */
    val summary: ClientSummary
        get() = app.clientBook.find(slug)
            ?: detail?.client?.let { ClientSummary(it.id, it.slug, it.name, it.status, it.logoUrl, engagementType = it.engagementType, endDate = it.endDate) }
            ?: ClientSummary("", slug, route.name, "ACTIVE")

    internal val team: List<TeamMember> get() = TeamMember.all(detail?.currentPlacements.orEmpty(), summary.people.orEmpty())

    init { viewModelScope.launch { open() } }

    private suspend fun open() {
        // Last time's page first, so it opens offline and never blank.
        detail = app.api.cached(ClientDetailApi.client(slug))
        projects = app.api.cached(ProjectsApi.list(slug))
        facts = app.api.cached(ClientDetailApi.facts(slug))
        timeline = app.api.cached(ClientDetailApi.deliveryTimeline(slug))
        if (detail != null) hasLoaded = true
        refresh()
    }

    suspend fun refresh() = coroutineScope {
        val book = if (app.clientBook.clients == null) launch { app.clientBook.refresh() } else null
        val newProjects = async { read(ProjectsApi.list(slug)) }
        val newFacts = async { read(ClientDetailApi.facts(slug)) }
        val newTimeline = async { read(ClientDetailApi.deliveryTimeline(slug)) }
        try {
            detail = app.api.send(ClientDetailApi.client(slug))
            failure = null
        } catch (error: ApiError) {
            failure = error
        }
        projects = newProjects.await() ?: projects
        facts = newFacts.await() ?: facts
        timeline = newTimeline.await() ?: timeline
        book?.join()
        hasLoaded = true
    }

    private suspend fun <T> read(endpoint: Endpoint<T>): T? = try { app.api.send(endpoint) } catch (_: ApiError) { null }

    /** After a change: the client as the list has it now, then the page. */
    private suspend fun changed(newSlug: String = slug) {
        slug = newSlug
        app.clientBook.refreshAll()
        refresh()
    }

    suspend fun save(draft: ClientDraft, before: ClientDraft) = attempt {
        if (draft != before) changed(app.api.send(ClientsApi.edit(slug, draft.changes(before))).client.slug)
    }

    suspend fun pause(note: String) = attempt {
        app.api.send(ClientsApi.pause(slug, note.trim().ifEmpty { null }))
        changed()
    }

    suspend fun activate() = attempt { app.api.send(ClientsApi.activate(slug)); changed() }

    suspend fun delete() = attempt { app.api.send(ClientsApi.delete(slug)); app.clientBook.refreshAll() }

    /** Gone at once, and back if Foundry refuses. */
    suspend fun markWrong(fact: ClientFact): String? {
        val before = facts
        facts = facts?.hiding(fact.id)
        return attempt { app.api.send(ClientDetailApi.hideFact(slug, fact.id, true)) }?.also { facts = before }
    }

    suspend fun putBack(fact: ClientFact) = attempt {
        app.api.send(ClientDetailApi.hideFact(slug, fact.id, false))
        facts = read(ClientDetailApi.facts(slug)) ?: facts
    }

    /** The page of every fact is a copy of its own, so what was marked wrong there is read again on the way back. */
    suspend fun refreshFacts() { if (facts != null) facts = read(ClientDetailApi.facts(slug)) ?: facts }

    suspend fun saveProject(id: String?, draft: ProjectDraft) = attempt {
        app.api.send(if (id == null) ProjectsApi.add(slug, draft) else ProjectsApi.edit(slug, id, draft))
        projects = read(ProjectsApi.list(slug)) ?: projects
    }

    /** What a project's budget can come from, and whether this person may see money. */
    suspend fun projectBudgets(): Loadable<ClientProjects> =
        try { Loadable.Ready(app.api.send(ProjectsApi.listToEdit(slug))) } catch (error: ApiError) { Loadable.Failed(error) }

    suspend fun archiveProject(id: String) = attempt {
        app.api.send(ProjectsApi.archive(slug, id))
        projects = read(ProjectsApi.list(slug)) ?: projects
    }

    /** Everyone with a login who isn't on this client already. */
    suspend fun developers(): Loadable<List<Developer>> {
        val on = detail?.currentPlacements.orEmpty().mapNotNull { it.candidateId }.toSet()
        val here = summary.id
        return try {
            Loadable.Ready(app.api.send(PlacementsApi.developers()).items.filter { person -> person.id !in on && person.currentClients.none { it.id == here } })
        } catch (error: ApiError) {
            Loadable.Failed(error)
        }
    }

    suspend fun add(person: Developer) = attempt {
        app.api.send(PlacementsApi.place(person.id, summary.id, summary.name, Instant.now()))
        changed() // the count of developers is on the list's copy
    }

    internal suspend fun takeOff(member: TeamMember) = attempt {
        app.api.send(PlacementsApi.end(member.id, member.developerId ?: return@attempt, Instant.now()))
        changed()
    }
}
