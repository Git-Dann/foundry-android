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
import uk.co.gitwork.foundry.core.api.PortalSession
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.model.WikiRequestEdit
import uk.co.gitwork.foundry.core.model.WikiClientApi
import uk.co.gitwork.foundry.core.model.WikiPageDraft
import uk.co.gitwork.foundry.core.model.WikiPagesApi
import uk.co.gitwork.foundry.core.model.WikiCardEdit
import uk.co.gitwork.foundry.core.model.WikiCardFeedback
import uk.co.gitwork.foundry.core.model.WikiCardsApi
import uk.co.gitwork.foundry.core.model.WikiDatesApi
import uk.co.gitwork.foundry.core.model.WikiKeyDateDraft
import uk.co.gitwork.foundry.core.model.WikiSignOff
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
 *
 * [portal] is set when a client is looking at their own: the same pages, by their own way in.
 */
class WikiModel(private val app: AppModel, val slug: String, private val portal: PortalSession.Wiki? = null) : ViewModel() {
    /** The team's way in, or the client's own. Every request goes through it. */
    val door: WikiDoor = portal?.door ?: WikiDoor.Team(slug)
    val isClient: Boolean get() = door.isClient
    val api = if (isClient) app.portalApi else app.api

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
    val rights: WikiRights get() = if (isClient) WikiRights.client else WikiRights.of(app.me)
    val name: String get() = portal?.let { wiki?.clientName ?: it.name } ?: app.clientBook.find(slug)?.name ?: wiki?.clientName.orEmpty()

    val logoUrl: String? get() = if (isClient) wiki?.logoUrl else app.clientBook.find(slug)?.logoUrl
    val brandColour: String? get() = if (isClient) null else app.clientBook.find(slug)?.brandColour

    /** What the wiki has on, less Invoices for someone the server refuses. */
    val sections: List<WikiSectionId> get() = wiki?.shownSections(invoices).orEmpty()

    /** A place in this wiki on the web. */
    fun webUrl(section: String? = null, page: String? = null): String = plainUrl(section, page).toString()
    private fun plainUrl(section: String?, page: String?): HttpUrl =
        if (portal != null) api.baseUrl.wikiUrl(portal, section, page) else api.baseUrl.wikiUrl(slug, section, page)

    /**
     * The same place, as a link that opens it signed in (§442); the plain address when Foundry can't
     * give one just now. Only for a page about to open. Never share it or save it: it is a sign-in.
     */
    suspend fun signedInUrl(section: String): String {
        val plain = plainUrl(section, null)
        if (isClient) return plain.toString()
        val link = try { api.send(WikiApi.webSession(plain)).url.toHttpUrlOrNull() } catch (_: ApiError) { null }
        return (link?.takeIf { it.scheme == plain.scheme && it.host == plain.host } ?: plain).toString()
    }

    // Reading

    /** Reads it again unless it was read within the last minute: moving between its pages isn't a reason to. */
    suspend fun freshen() { if (wiki == null || readAt < Instant.now().minusSeconds(60)) load() }

    suspend fun load() {
        if (!isClient && app.clientBook.clients == null) viewModelScope.launch { app.clientBook.refresh() }
        read(WikiApi.wiki(door), ::state)
        readAt = Instant.now()
        // The client's copy never says whether it has invoices, so theirs is asked.
        if (wiki == null || !isClient && wiki?.invoicesEnabled != true) invoices = null
        else try {
            invoices = api.send(WikiApi.invoices(door))
        } catch (failure: ApiError) {
            // A 403 or 404 means "not for you": the row stays out. Anything else keeps what was there.
            if (failure is ApiError.Forbidden || failure == ApiError.NotFound || isClient) invoices = null else error = failure
        }
    }

    suspend fun loadPlan() = read(WikiPlanApi.plan(door), ::plan)
    suspend fun loadUpdates() = read(WikiUpdatesApi.list(door), ::updates)
    suspend fun loadMeetingChoices() = read(WikiMeetingsApi.choices(door), ::meetingChoices)

    suspend fun loadCourses() {
        read(CourseRequestsApi.list(door), ::courses)
        // One client has thousands, too many to fold together while drawing.
        courses.valueOrNull?.let { courseDemand = withContext(Dispatchers.Default) { it.demand() } }
    }

    /** Who a reply can @mention. Without it, replies still send. */
    suspend fun loadMentionables() {
        if (mentionables.isEmpty()) try { mentionables = api.send(WikiRequestsApi.mentionables(door)).people } catch (_: ApiError) { }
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

    suspend fun deleteRequest(id: String) = remove(requests, id, WikiRequestsApi.delete(door, id))

    suspend fun setRequest(request: ClientWiki.Request, to: WikiRequestStatus): String? {
        val wire = request.wireStatus(to)
        return change(requests, request.id, WikiRequestsApi.setStatus(door, request.id, wire)) {
            // A task's own progress decides the stage of a request that has one; the server says.
            it.copy(status = wire, stage = if (to == WikiRequestStatus.DEALT_WITH || !it.isTask) to.stage else it.stage)
        }
    }

    /** The request is kept even if its picture fails, so [onAdded] runs before the picture goes. */
    suspend fun addRequest(draft: WikiRequestDraft, jpeg: ByteArray?, onPictureLost: (String) -> Unit): String? = attempt {
        val added = api.send(WikiRequestsApi.add(door, draft))
        requests.edit { listOf(added) + it }
        if (jpeg != null) try {
            requests.put(api.send(WikiRequestsApi.attachImage(door, added.id, jpeg)))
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
                val comment = api.send(WikiRequestsApi.reply(door, reply.to, reply.text.trim(), reply.mentions, reply.picture))
                requests.edit { all -> all.map { if (it.id == reply.to) it.copy(comments = it.thread + comment) else it } }
            }.also {
                sendingTo -= reply.to
                if (it == null) sentReply = reply
            }
        }
    }

    /** Only while the team hasn't picked it up. */
    suspend fun editRequest(id: String, edit: WikiRequestEdit): String? =
        if (edit.isEmpty) null else change(requests, id, WikiClientApi.editRequest(door, id, edit))

    suspend fun setPicture(id: String, jpeg: ByteArray) = change(requests, id, WikiRequestsApi.attachImage(door, id, jpeg))

    private fun editThread(id: String, to: (List<ClientWiki.Comment>) -> List<ClientWiki.Comment>) =
        requests.edit { all -> all.map { if (it.id == id) it.copy(comments = to(it.thread)) else it } }

    suspend fun editReply(requestId: String, id: String, words: String): String? = attempt {
        val now = api.send(WikiClientApi.editReply(door, requestId, id, words.trim()))
        editThread(requestId) { all -> all.map { if (it.id == id) now else it } }
    }

    suspend fun deleteReply(requestId: String, id: String): String? = attempt {
        val now = api.send(WikiClientApi.deleteReply(door, requestId, id))
        editThread(requestId) { all -> all.map { if (it.id == id) now else it } }
    }

    /** The client's word on something the team is waiting for. No words says it's sorted. */
    suspend fun answerBlocker(blocker: ClientWiki.Blocker, words: String): String? = attempt {
        val said = words.trim().ifEmpty { null }
        api.send(WikiClientApi.answer(door, blocker.id, said))
        change { wiki -> wiki.copy(blockers = wiki.blockers.map { if (it.id == blocker.id) it.copy(blockedResponse = said, blockedResponseAt = Instant.now()) else it }) }
    }

    /** Puts a task on the board from the request. */
    suspend fun promote(id: String): String? = attempt {
        val made = api.send(WikiRequestsApi.promote(door, id))
        requests.edit { all -> all.map { if (it.id == id) made.item ?: it.copy(taskId = made.taskId, status = "PROMOTED") else it } }
    }

    suspend fun setCourse(id: String, status: String): String? {
        fun put(item: WikiCourseRequests.CourseRequest) {
            courses.valueOrNull?.let { all -> courses = Loadable.Ready(WikiCourseRequests(all.requests.map { if (it.id == id) item else it })) }
        }
        val before = courses.valueOrNull?.requests?.firstOrNull { it.id == id } ?: return ApiError.NotFound.message
        put(before.copy(status = status))
        return attempt { put(api.send(CourseRequestsApi.setStatus(door, id, status))) }?.also { put(before) }
    }

    // Monitors

    suspend fun check(id: String) = change(monitors, id, WikiMonitorsApi.run(door, id))
    suspend fun editMonitor(id: String, draft: WikiMonitorDraft) = change(monitors, id, WikiMonitorsApi.edit(door, id, draft))
    suspend fun deleteMonitor(id: String) = remove(monitors, id, WikiMonitorsApi.delete(door, id))
    suspend fun setMonitoring(id: String, on: Boolean) = change(monitors, id, WikiMonitorsApi.setEnabled(door, id, on)) { it.copy(enabled = on) }
    suspend fun addMonitor(draft: WikiMonitorDraft): String? = attempt {
        val added = api.send(WikiMonitorsApi.add(door, draft))
        monitors.edit { it + added }
    }

    /** Null ends maintenance now. */
    suspend fun setMaintenance(id: String, until: Instant?) = change(monitors, id, WikiMonitorsApi.setMaintenance(door, id, until, null)) {
        it.copy(maintenance = until?.let { at -> ClientWiki.Monitor.Maintenance(at) })
    }

    suspend fun acknowledge(id: String) = change(incidents, id, WikiMonitorsApi.acknowledgeIncident(door, id)) {
        it.copy(acknowledgedAt = Instant.now(), acknowledgedByName = app.me?.displayName)
    }

    suspend fun updateIncident(id: String, status: WikiIncidentStatus, message: String, isPublic: Boolean) =
        change(incidents, id, WikiMonitorsApi.updateIncident(door, id, status, message, isPublic))

    // Changelog

    suspend fun addChange(draft: WikiChangeDraft): String? = attempt {
        val added = api.send(WikiChangelogApi.add(door, draft))
        changelog.edit { listOf(added) + it }
    }
    suspend fun editChange(id: String, draft: WikiChangeEdit) = change(changelog, id, WikiChangelogApi.edit(door, id, draft))
    suspend fun deleteChange(id: String) = remove(changelog, id, WikiChangelogApi.delete(door, id))
    suspend fun setApproved(id: String, approved: Boolean) = if (isClient) approve(listOf(id)) else change(changelog, id, WikiChangelogApi.setApproved(door, id, approved)) {
        it.copy(
            status = if (approved) "APPROVED" else "PENDING", approvedAt = if (approved) Instant.now() else null,
            approvedByName = if (approved) app.me?.displayName else null,
        )
    }

    /** The client's yes to what's changed, sent in the most the server takes at once. */
    suspend fun approve(ids: List<String>): String? {
        for (batch in ids.chunked(WikiClientApi.APPROVALS_AT_ONCE)) {
            val before = wiki?.changelog.orEmpty().filter { it.id in batch }.associateBy { it.id }
            fun put(to: (ClientWiki.ChangelogEntry) -> ClientWiki.ChangelogEntry) = changelog.edit { all -> all.map { if (it.id in batch) to(it) else it } }
            put { it.copy(status = "APPROVED", approvedAt = Instant.now()) }
            attempt {
                val by = api.send(WikiClientApi.approve(door, batch)).approvedByName
                put { it.copy(approvedByName = by) }
            }?.let { refused ->
                put { before[it.id] ?: it }
                return refused
            }
        }
        return null
    }

    // Pages

    private val pages = Items({ it.textPages.pages }, { it.id }, { wiki, all -> wiki.copy(textPages = wiki.textPages.copy(pages = all)) })
    /** The page as saved, or the reason it wasn't. */
    suspend fun savePage(id: String?, draft: WikiPageDraft): String? = attempt {
        val saved = api.send(if (id == null) WikiPagesApi.add(door, draft) else WikiPagesApi.edit(door, id, draft)).page
        if (id == null) pages.edit { listOf(saved) + it } else pages.put(saved)
    }
    suspend fun deletePage(id: String) = remove(pages, id, WikiPagesApi.delete(door, id))

    // Meetings and Updates

    suspend fun share(id: String, shared: Boolean): String? {
        fun set(to: Boolean) {
            meetingChoices.valueOrNull?.let { all -> meetingChoices = Loadable.Ready(all.copy(meetings = all.meetings.map { if (it.id == id) it.copy(shared = to) else it })) }
        }
        set(shared)
        val refused = attempt { api.send(WikiMeetingsApi.share(door, id, shared)) }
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
        val sent = api.send(WikiUpdatesApi.publish(door, draft))
        editPublished { all -> listOf(sent) + all.filter { it.weekStart != sent.weekStart } }
    }

    suspend fun unpublish(id: String): String? = attempt {
        api.send(WikiUpdatesApi.unpublish(door, id))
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

    suspend fun setItem(id: String, patch: WikiLaunchpadPatch) = kit(WikiLaunchpadApi.patchItem(door, id, patch)) { patched(id, patch) }
    suspend fun answer(id: String, answer: WikiAnswer) = kit(WikiLaunchpadApi.answer(door, id, answer)) { copy(answers = answers + (id to answer)) }
    suspend fun addItem(item: WikiLaunchpadNewItem) = kit(WikiLaunchpadApi.addItem(door, item))
    suspend fun deleteItem(id: String) = kit(WikiLaunchpadApi.deleteItem(door, id))
    suspend fun uploadFile(id: String, data: ByteArray, name: String, type: String) = kit(WikiLaunchpadApi.uploadFile(door, id, data, name, type))

    suspend fun editDoc(key: String, body: String) = kit(WikiClientApi.editDoc(door, key, body))
    suspend fun approveDoc(key: String, approved: Boolean) = kit(WikiClientApi.approveDoc(door, key, approved))

    // The Plan: read again after each change, since the server decides where a card lands.

    /** The request a bug or feedback became instead, by its title: those go to Requests, not the board. */
    var madeRequest by mutableStateOf<String?>(null)

    suspend fun addCard(draft: WikiCardDraft): String? = attempt {
        val made = api.send(WikiPlanApi.addCard(door, draft)).request
        madeRequest = made?.title
        if (made != null) viewModelScope.launch { load() }
    }.also { if (it == null) loadPlan() }

    /** The release's version and name, which the Plan only has as one label for the team. */
    suspend fun release(id: String): WikiRelease = if (isClient) {
        if (plan.valueOrNull == null) loadPlan()
        plan.valueOrNull?.releases?.firstOrNull { it.id == id }
            ?.let { WikiRelease(id = it.id, version = it.version ?: it.label, name = it.name, startDate = it.startDate, endDate = it.endDate, timelineHidden = it.hidden) }
            ?: throw ApiError.NotFound
    } else api.send(WikiPlanApi.releases(wiki?.clientId.orEmpty())).firstOrNull { it.id == id } ?: throw ApiError.NotFound

    private suspend fun plans(work: suspend () -> Unit): String? = attempt(work).also { if (it == null) loadPlan() }

    suspend fun saveRelease(id: String?, draft: WikiReleaseDraft): String? = plans {
        when {
            isClient -> api.send(if (id == null) WikiDatesApi.addRelease(door, draft) else WikiDatesApi.editRelease(door, id, draft))
            id == null -> api.send(WikiPlanApi.addRelease(draft))
            else -> api.send(WikiPlanApi.editRelease(id, draft))
        }
    }

    suspend fun deleteRelease(id: String): String? = plans { api.send(WikiPlanApi.deleteRelease(id)) }

    suspend fun saveKeyDate(id: String?, draft: WikiKeyDateDraft): String? =
        plans { api.send(if (id == null) WikiDatesApi.add(door, draft) else WikiDatesApi.edit(door, id, draft)) }
    suspend fun deleteKeyDate(id: String): String? = plans { api.send(WikiDatesApi.delete(door, id)) }

    // Cards on the client's own board

    private fun put(card: WikiPlan.Card) {
        plan.valueOrNull?.let { plan = Loadable.Ready(if (card.laneKey == null) it else it.placing(card, card.laneKey.orEmpty())) }
    }

    /** The card with everything on it: the board's copy leaves its pictures and checklist out. */
    suspend fun readCard(id: String): String? = attempt { api.send(WikiCardsApi.card(door, id)).card?.let(::put) }

    suspend fun editCard(id: String, edit: WikiCardEdit): String? =
        if (edit.isEmpty) null else plans { api.send(WikiCardsApi.edit(door, id, edit)) }

    /** Before [next], or at the foot. It moves at once, and goes back if Foundry refuses. */
    suspend fun moveCard(id: String, laneKey: String, next: String? = null): String? {
        val before = plan.valueOrNull ?: return ApiError.NotFound.message
        val card = before.card(id) ?: return ApiError.NotFound.message
        val order = before.orderKey(laneKey, next, id)
        plan = Loadable.Ready(before.placing(card.copy(laneKey = laneKey, orderKey = order), laneKey))
        return plans { api.send(WikiCardsApi.move(door, id, laneKey, order)) }?.also { plan = Loadable.Ready(before) }
    }

    suspend fun hideCard(id: String, hidden: Boolean): String? = attempt { api.send(WikiCardsApi.hide(door, id, hidden)).card?.let(::put) }

    suspend fun deleteCard(id: String): String? {
        val before = plan.valueOrNull
        before?.let { plan = Loadable.Ready(it.without(id)) }
        return attempt { api.send(WikiCardsApi.delete(door, id)) }?.also { if (before != null) plan = Loadable.Ready(before) }
    }

    suspend fun addCardPicture(id: String, jpeg: ByteArray): String? = attempt { api.send(WikiCardsApi.addImage(door, id, jpeg)).card?.let(::put) }
    suspend fun deleteCardPicture(id: String, imageId: String): String? = attempt { api.send(WikiCardsApi.deleteImage(door, id, imageId)).card?.let(::put) }

    /** What's been said about the card being read. */
    var threads by mutableStateOf<Map<String, List<WikiCardFeedback>>>(emptyMap())
        private set
    suspend fun loadThread(id: String) {
        try { threads = threads + (id to api.send(WikiCardsApi.feedback(door, id)).feedback) } catch (failure: ApiError) { error = failure }
    }

    /** A word or a decision on a card. A decision can move it, so the Plan is read again. */
    suspend fun say(id: String, kind: WikiSignOff, words: String): String? = plans {
        api.send(WikiCardsApi.say(door, id, kind, words.trim().ifEmpty { null })).entry?.let { threads = threads + (id to threads[id].orEmpty() + it) }
    }.also { if (it == null) loadThread(id) }
}

@Composable
fun wikiModel(slug: String): WikiModel {
    val app = LocalApp.current
    val portal = app.portalSession?.let { session -> session.wiki?.takeIf { it.slug == slug } ?: session.wikis.firstOrNull { it.slug == slug } }
    return viewModel(app.session, key = "${portal?.token ?: app.user?.id}:wiki:$slug") { WikiModel(app, slug, portal) }
}
