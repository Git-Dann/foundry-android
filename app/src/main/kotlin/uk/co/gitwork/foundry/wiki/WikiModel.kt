package uk.co.gitwork.foundry.wiki

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.CourseRequestsApi
import uk.co.gitwork.foundry.core.model.WikiAnswer
import uk.co.gitwork.foundry.core.model.WikiApi
import uk.co.gitwork.foundry.core.model.WikiCardDraft
import uk.co.gitwork.foundry.core.model.WikiChangeDraft
import uk.co.gitwork.foundry.core.model.WikiChangeEdit
import uk.co.gitwork.foundry.core.model.WikiChangelogApi
import uk.co.gitwork.foundry.core.model.WikiCourseRequests
import uk.co.gitwork.foundry.core.model.WikiIncidentStatus
import uk.co.gitwork.foundry.core.model.WikiInvoices
import uk.co.gitwork.foundry.core.model.WikiLaunchpad
import uk.co.gitwork.foundry.core.model.WikiLaunchpadApi
import uk.co.gitwork.foundry.core.model.WikiLaunchpadNewItem
import uk.co.gitwork.foundry.core.model.WikiLaunchpadPatch
import uk.co.gitwork.foundry.core.model.WikiLaunchpadReply
import uk.co.gitwork.foundry.core.model.WikiMeetingChoices
import uk.co.gitwork.foundry.core.model.WikiMeetingsApi
import uk.co.gitwork.foundry.core.model.WikiMentionable
import uk.co.gitwork.foundry.core.model.WikiMonitorDraft
import uk.co.gitwork.foundry.core.model.WikiMonitorsApi
import uk.co.gitwork.foundry.core.model.WikiPlan
import uk.co.gitwork.foundry.core.model.WikiPlanApi
import uk.co.gitwork.foundry.core.model.WikiRelease
import uk.co.gitwork.foundry.core.model.WikiReleaseDraft
import uk.co.gitwork.foundry.core.model.WikiRequestDraft
import uk.co.gitwork.foundry.core.model.WikiRequestStatus
import uk.co.gitwork.foundry.core.model.WikiRequestsApi
import uk.co.gitwork.foundry.core.model.WikiRights
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.model.WikiUpdateDraft
import uk.co.gitwork.foundry.core.model.WikiUpdates
import uk.co.gitwork.foundry.core.model.WikiUpdatesApi
import uk.co.gitwork.foundry.core.model.WikiWeeklyDraft
import uk.co.gitwork.foundry.core.model.wikiUrl
import uk.co.gitwork.foundry.core.model.wireStatus
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.Loadable
import kotlin.reflect.KMutableProperty0
import java.time.Instant

/** A reply on its way to the request [to]: its words as typed, and any picture. */
class WikiReply(val to: String, val text: String, val mentions: List<WikiMentionable>, val picture: ByteArray?)

/**
 * One client's wiki, shared by every page opened from it. A change shows at once and is put back if
 * Foundry refuses it: a form is told why, and a row's refusal is said at the foot of the page.
 */
class WikiModel(private val app: AppModel, val slug: String) : ViewModel() {
    private val api = app.api

    var state by mutableStateOf<Loadable<ClientWiki>>(Loadable.Loading)
        private set
    var invoices by mutableStateOf<WikiInvoices?>(null)
        private set
    // These load on their own, when their page opens, as on the web.
    var plan by mutableStateOf<Loadable<WikiPlan>>(Loadable.Loading)
        private set
    var updates by mutableStateOf<Loadable<WikiUpdates>>(Loadable.Loading)
        private set
    var courses by mutableStateOf<Loadable<WikiCourseRequests>>(Loadable.Loading)
        private set
    var meetingChoices by mutableStateOf<Loadable<WikiMeetingChoices>>(Loadable.Loading)
        private set
    /** How many requests name each request's course, by request id. */
    var courseDemand by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    var mentionables by mutableStateOf<List<WikiMentionable>>(emptyList())
        private set
    var error by mutableStateOf<ApiError?>(null)
    /** The requests with a reply on its way. */
    var sendingTo by mutableStateOf<Set<String>>(emptySet())
        private set
    /** The last reply Foundry took, until its box has cleared it. */
    var sentReply by mutableStateOf<WikiReply?>(null)
    /** Pictures picked in forms that are open, by form. */
    val pictures = mutableMapOf<String, MutableState<ByteArray?>>()

    private var readAt = Instant.EPOCH
    /** Counts changes made here, so an answer asked for before one can't undo it on screen. */
    private var writes = 0
    /** The Launchpad's own count: its answers are the whole kit, so only the latest one counts. */
    private var kitWrites = 0

    val wiki: ClientWiki? get() = state.valueOrNull
    val rights: WikiRights get() = WikiRights.of(app.me)
    val name: String get() = app.clientBook.find(slug)?.name ?: wiki?.clientName.orEmpty()

    /** What the wiki has on, less Invoices for someone the server refuses. */
    val sections: List<WikiSectionId> get() = wiki?.shownSections(invoices).orEmpty()

    /** A place in this wiki on the web. */
    fun webUrl(section: String? = null, page: String? = null): String = plainUrl(section, page).toString()
    private fun plainUrl(section: String?, page: String?): HttpUrl = api.baseUrl.wikiUrl(slug, section, page)

    /**
     * The same place, as a link that opens it signed in (§442); the plain address when Foundry can't
     * give one just now. Only for a page about to open. Never share it or save it: it is a sign-in.
     */
    suspend fun signedInUrl(section: String): String {
        val plain = plainUrl(section, null)
        val link = try { api.send(WikiApi.webSession(plain)).url.toHttpUrlOrNull() } catch (_: ApiError) { null }
        return (link?.takeIf { it.scheme == plain.scheme && it.host == plain.host } ?: plain).toString()
    }

    // Reading

    /** Reads it again unless it was read within the last minute: moving between its pages isn't a reason to. */
    suspend fun freshen() { if (wiki == null || readAt < Instant.now().minusSeconds(60)) load() }

    suspend fun load() {
        if (app.clientBook.clients == null) viewModelScope.launch { app.clientBook.refresh() }
        read(WikiApi.wiki(slug), ::state)
        readAt = Instant.now()
        if (wiki?.invoicesEnabled != true) invoices = null
        else try {
            invoices = api.send(WikiApi.invoices(slug))
        } catch (failure: ApiError) {
            // A 403 or 404 means "not for you": the row stays out. Anything else keeps what was there.
            if (failure is ApiError.Forbidden || failure == ApiError.NotFound) invoices = null else error = failure
        }
    }

    suspend fun loadPlan() = read(WikiPlanApi.plan(slug), ::plan)
    suspend fun loadUpdates() = read(WikiUpdatesApi.list(slug), ::updates)
    suspend fun loadMeetingChoices() = read(WikiMeetingsApi.choices(slug), ::meetingChoices)

    suspend fun loadCourses() {
        read(CourseRequestsApi.list(slug), ::courses)
        // One client has thousands, too many to fold together while drawing.
        courses.valueOrNull?.let { courseDemand = withContext(Dispatchers.Default) { it.demand() } }
    }

    /** Who a reply can @mention. Without it, replies still send. */
    suspend fun loadMentionables() {
        if (mentionables.isEmpty()) try { mentionables = api.send(WikiRequestsApi.mentionables(slug)).people } catch (_: ApiError) { }
    }

    private suspend fun <T> read(endpoint: Endpoint<T>, into: KMutableProperty0<Loadable<T>>) {
        if (into.get().valueOrNull == null) api.cached(endpoint)?.let { into.set(Loadable.Ready(it)) }
        val asked = writes
        try {
            val fresh = api.send(endpoint)
            if (asked == writes || into.get().valueOrNull == null) into.set(Loadable.Ready(fresh))
        } catch (failure: ApiError) {
            if (into.get().valueOrNull == null) into.set(Loadable.Failed(failure)) else error = failure
        }
    }

    // Changing

    /** One of the wiki's lists: how to read it, and how to put it back. */
    private inner class Items<T>(val of: (ClientWiki) -> List<T>, val id: (T) -> String, val with: (ClientWiki, List<T>) -> ClientWiki) {
        fun edit(to: (List<T>) -> List<T>) = change { with(it, to(of(it))) }
        fun put(item: T) = edit { all -> all.map { if (id(it) == id(item)) item else it } }
    }

    private val requests = Items({ it.requests }, { it.id }, { wiki, all -> wiki.copy(requests = all) })
    private val changelog = Items({ it.changelog }, { it.id }, { wiki, all -> wiki.copy(changelog = all) })
    private val monitors = Items({ it.monitors.monitors }, { it.id }, { wiki, all -> wiki.copy(monitors = wiki.monitors.copy(monitors = all)) })
    private val incidents = Items({ it.monitors.incidents }, { it.id }, { wiki, all -> wiki.copy(monitors = wiki.monitors.copy(incidents = all)) })

    private fun change(to: (ClientWiki) -> ClientWiki) { wiki?.let { state = Loadable.Ready(to(it)) } }

    private suspend fun attempt(work: suspend () -> Unit): String? {
        writes++
        return try { work(); null } catch (failure: ApiError) { failure.message } finally { writes++ }
    }

    /** Shows [local] at once, sends it, and keeps what the server says it is now. */
    private suspend fun <T> change(list: Items<T>, id: String, endpoint: Endpoint<T>, local: (T) -> T = { it }): String? {
        val before = wiki?.let(list.of)?.firstOrNull { list.id(it) == id } ?: return ApiError.NotFound.message
        list.put(local(before))
        return attempt { list.put(api.send(endpoint)) }?.also { list.put(before) }
    }

    private suspend fun <T> remove(list: Items<T>, id: String, endpoint: Endpoint<*>): String? {
        val all = wiki?.let(list.of).orEmpty()
        val at = all.indexOfFirst { list.id(it) == id }
        if (at < 0) return ApiError.NotFound.message
        list.edit { now -> now.filter { list.id(it) != id } }
        return attempt { api.send(endpoint) }
            ?.also { list.edit { now -> if (now.any { list.id(it) == id }) now else now.toMutableList().apply { add(minOf(at, size), all[at]) } } }
    }

    /** A change made from a row or a menu, where a refusal is said at the foot of the page. */
    fun now(work: suspend WikiModel.() -> String?) {
        viewModelScope.launch { work()?.let { error = ApiError.Rejected(it) } }
    }

    // Requests

    suspend fun deleteRequest(id: String) = remove(requests, id, WikiRequestsApi.delete(slug, id))

    suspend fun setRequest(request: ClientWiki.Request, to: WikiRequestStatus): String? {
        val wire = request.wireStatus(to)
        return change(requests, request.id, WikiRequestsApi.setStatus(slug, request.id, wire)) {
            // A task's own progress decides the stage of a request that has one; the server says.
            it.copy(status = wire, stage = if (to == WikiRequestStatus.DEALT_WITH || !it.isTask) to.stage else it.stage)
        }
    }

    /** The request is kept even if its picture fails, so [onAdded] runs before the picture goes. */
    suspend fun addRequest(draft: WikiRequestDraft, jpeg: ByteArray?, onPictureLost: (String) -> Unit): String? = attempt {
        val added = api.send(WikiRequestsApi.add(slug, draft))
        requests.edit { listOf(added) + it }
        if (jpeg != null) try {
            requests.put(api.send(WikiRequestsApi.attachImage(slug, added.id, jpeg)))
        } catch (failure: ApiError) {
            onPictureLost("The request was added, but its picture wasn\u2019t. ${failure.message}")
        }
    }

    /** Sent from here rather than the page, so leaving it or turning the phone doesn't stop it. */
    fun send(reply: WikiReply) {
        if (reply.to in sendingTo) return
        sendingTo += reply.to
        now {
            attempt {
                val comment = api.send(WikiRequestsApi.reply(slug, reply.to, reply.text.trim(), reply.mentions, reply.picture))
                requests.edit { all -> all.map { if (it.id == reply.to) it.copy(comments = it.thread + comment) else it } }
            }.also {
                sendingTo -= reply.to
                if (it == null) sentReply = reply
            }
        }
    }

    /** Puts a task on the board from the request. */
    suspend fun promote(id: String): String? = attempt {
        val made = api.send(WikiRequestsApi.promote(slug, id))
        requests.edit { all -> all.map { if (it.id == id) made.item ?: it.copy(taskId = made.taskId, status = "PROMOTED") else it } }
    }

    suspend fun setCourse(id: String, status: String): String? {
        fun put(item: WikiCourseRequests.CourseRequest) {
            courses.valueOrNull?.let { all -> courses = Loadable.Ready(WikiCourseRequests(all.requests.map { if (it.id == id) item else it })) }
        }
        val before = courses.valueOrNull?.requests?.firstOrNull { it.id == id } ?: return ApiError.NotFound.message
        put(before.copy(status = status))
        return attempt { put(api.send(CourseRequestsApi.setStatus(slug, id, status))) }?.also { put(before) }
    }

    // Monitors

    suspend fun check(id: String) = change(monitors, id, WikiMonitorsApi.run(slug, id))
    suspend fun editMonitor(id: String, draft: WikiMonitorDraft) = change(monitors, id, WikiMonitorsApi.edit(slug, id, draft))
    suspend fun deleteMonitor(id: String) = remove(monitors, id, WikiMonitorsApi.delete(slug, id))
    suspend fun setMonitoring(id: String, on: Boolean) = change(monitors, id, WikiMonitorsApi.setEnabled(slug, id, on)) { it.copy(enabled = on) }
    suspend fun addMonitor(draft: WikiMonitorDraft): String? = attempt {
        val added = api.send(WikiMonitorsApi.add(slug, draft))
        monitors.edit { it + added }
    }

    /** Null ends maintenance now. */
    suspend fun setMaintenance(id: String, until: Instant?) = change(monitors, id, WikiMonitorsApi.setMaintenance(slug, id, until, null)) {
        it.copy(maintenance = until?.let { at -> ClientWiki.Monitor.Maintenance(at) })
    }

    suspend fun acknowledge(id: String) = change(incidents, id, WikiMonitorsApi.acknowledgeIncident(slug, id)) {
        it.copy(acknowledgedAt = Instant.now(), acknowledgedByName = app.me?.displayName)
    }

    suspend fun updateIncident(id: String, status: WikiIncidentStatus, message: String, isPublic: Boolean) =
        change(incidents, id, WikiMonitorsApi.updateIncident(slug, id, status, message, isPublic))

    // Changelog

    suspend fun addChange(draft: WikiChangeDraft): String? = attempt {
        val added = api.send(WikiChangelogApi.add(slug, draft))
        changelog.edit { listOf(added) + it }
    }
    suspend fun editChange(id: String, draft: WikiChangeEdit) = change(changelog, id, WikiChangelogApi.edit(slug, id, draft))
    suspend fun deleteChange(id: String) = remove(changelog, id, WikiChangelogApi.delete(slug, id))
    suspend fun setApproved(id: String, approved: Boolean) = change(changelog, id, WikiChangelogApi.setApproved(slug, id, approved)) {
        it.copy(
            status = if (approved) "APPROVED" else "PENDING", approvedAt = if (approved) Instant.now() else null,
            approvedByName = if (approved) app.me?.displayName else null,
        )
    }

    // Meetings and Updates

    suspend fun share(id: String, shared: Boolean): String? {
        fun set(to: Boolean) {
            meetingChoices.valueOrNull?.let { all -> meetingChoices = Loadable.Ready(all.copy(meetings = all.meetings.map { if (it.id == id) it.copy(shared = to) else it })) }
        }
        set(shared)
        val refused = attempt { api.send(WikiMeetingsApi.share(slug, id, shared)) }
        // The wiki's own copy has the notes, which this answer doesn't.
        if (refused != null) set(!shared) else load()
        return refused
    }

    /** Foundry's draft of a week, to edit before publishing. */
    suspend fun draftUpdate(lastWeek: Boolean): WikiWeeklyDraft.Draft = api.send(WikiUpdatesApi.draft(slug, lastWeek)).draft

    private fun editPublished(change: (List<WikiUpdates.Published>) -> List<WikiUpdates.Published>) {
        updates.valueOrNull?.let { updates = Loadable.Ready(it.copy(published = change(it.published))) }
    }

    suspend fun publish(draft: WikiUpdateDraft): String? = attempt {
        val sent = api.send(WikiUpdatesApi.publish(slug, draft))
        editPublished { all -> listOf(sent) + all.filter { it.weekStart != sent.weekStart } }
    }

    suspend fun unpublish(id: String): String? = attempt {
        api.send(WikiUpdatesApi.unpublish(slug, id))
        editPublished { all -> all.filter { it.id != id } }
    }

    // Launchpad

    private suspend fun kit(endpoint: Endpoint<WikiLaunchpadReply>, local: WikiLaunchpad.() -> WikiLaunchpad = { this }): String? {
        val before = wiki?.launchpad ?: return ApiError.NotFound.message
        change { it.copy(launchpad = before.local()) }
        val mine = ++kitWrites
        val refused = attempt {
            val reply = api.send(endpoint)
            // A later change is still on its way: its answer includes this one.
            if (mine == kitWrites) change { it.copy(launchpad = reply.launchpad) }
        }
        if (refused != null) if (mine == kitWrites) change { it.copy(launchpad = before) } else viewModelScope.launch { load() }
        return refused
    }

    suspend fun setItem(id: String, patch: WikiLaunchpadPatch) = kit(WikiLaunchpadApi.patchItem(slug, id, patch)) { patched(id, patch) }
    suspend fun answer(id: String, answer: WikiAnswer) = kit(WikiLaunchpadApi.answer(slug, id, answer)) { copy(answers = answers + (id to answer)) }
    suspend fun addItem(item: WikiLaunchpadNewItem) = kit(WikiLaunchpadApi.addItem(slug, item))
    suspend fun deleteItem(id: String) = kit(WikiLaunchpadApi.deleteItem(slug, id))
    suspend fun uploadFile(id: String, data: ByteArray, name: String, type: String) = kit(WikiLaunchpadApi.uploadFile(slug, id, data, name, type))

    // The Plan: read again after each change, since the server decides where a card lands.

    suspend fun addCard(draft: WikiCardDraft): String? = attempt { api.send(WikiPlanApi.addCard(slug, draft)) }.also { if (it == null) loadPlan() }

    /** The release's version and name, which the Plan only has as one label. */
    suspend fun release(id: String): WikiRelease =
        api.send(WikiPlanApi.releases(wiki?.clientId.orEmpty())).firstOrNull { it.id == id } ?: throw ApiError.NotFound

    suspend fun saveRelease(id: String?, draft: WikiReleaseDraft): String? =
        attempt { api.send(if (id == null) WikiPlanApi.addRelease(draft) else WikiPlanApi.editRelease(id, draft)) }.also { if (it == null) loadPlan() }

    suspend fun deleteRelease(id: String): String? = attempt { api.send(WikiPlanApi.deleteRelease(id)) }.also { if (it == null) loadPlan() }
}

@Composable
fun wikiModel(slug: String): WikiModel {
    val app = LocalApp.current
    return viewModel(app.session, key = "${app.user?.id}:wiki:$slug") { WikiModel(app, slug) }
}
