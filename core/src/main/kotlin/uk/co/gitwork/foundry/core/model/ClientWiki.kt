package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.ObjectReader
import uk.co.gitwork.foundry.core.api.PortalSession
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.urlPathEncoded
import java.text.NumberFormat
import java.time.Instant
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * `GET /api/clients/{slug}/wiki`: the team's copy of a client's wiki (the same `WikiDTO` the web's
 * wiki workspace reads), with the heavy parts left out (`courseRequests=0`, `board=0`, `code=0`).
 *
 * ⚠️ Decoded leniently, section by section. A generated serializer throws on one missing or changed
 * key, so a field the server renames would blank the whole wiki instead of one section. Every
 * section here decodes on its own, and a list drops an entry it can't read rather than the list.
 */
@Serializable(with = ClientWiki.Reader::class)
data class ClientWiki(
    /**
     * The sections this client sees, in order, worked out by the server (`clientVisibleSections`).
     * Only in the client's own copy; null in the team's, which goes by the switches below.
     */
    val visibleSections: List<String>? = null,
    /** The client's own logo, when their design system is shared with them. */
    val logoUrl: String? = null,
    val clientId: String,
    val clientName: String,
    val clientSlug: String,
    val website: String? = null,
    val updatedAt: Timestamp? = null,
    val headerLinks: HeaderLinks? = null,
    /** The six single-page docs (IA, Developer guide, API docs, Architecture, Runbook, Data model). */
    val docPages: List<DocPage> = emptyList(),
    /** Pages (§180): free-text pages and FAQs. The web calls them `freePages`. */
    val textPages: TextPages = TextPages(),
    val changelog: List<ChangelogEntry> = emptyList(),
    val intakeEnabled: Boolean = false,
    val requests: List<Request> = emptyList(),
    /** What a new request can be filed under; the server fills in its four when a client has none. */
    val requestCategories: List<RequestCategory> = emptyList(),
    /** Tasks the developers flagged as waiting on the client. */
    val blockers: List<Blocker> = emptyList(),
    val monitors: Monitors = Monitors(),
    val platforms: Platforms = Platforms(),
    val team: List<TeamMember> = emptyList(),
    val productTeam: List<TeamMember> = emptyList(),
    val teamEnabled: Boolean = false,
    val documents: Documents = Documents(),
    val metrics: Metrics = Metrics(),
    val meetings: Meetings = Meetings(),
    /** What Gitwork needs from the client; null when the wiki has none. */
    val launchpad: WikiLaunchpad? = null,
    /** Only the switch. Whether this person may read invoices is decided by the invoices route. */
    val invoicesEnabled: Boolean = false,
    /**
     * The delivery plan: phases with their task counts, milestones, and work on no phase. What
     * Delivery is drawn from (`src/lib/wiki-delivery.ts`).
     */
    val timeline: Timeline = Timeline(),
    /** How many course requests are in each status. Sent even though the list itself is left out. */
    val courseRequestCounts: CourseRequestCounts? = null,
    /** How many weekly updates are published, and the latest; the updates load on their own ([WikiUpdates]). */
    val updatesSummary: UpdatesSummary? = null,
    /** Sections whose only state here is their switch: the app shows them through the web page. */
    internal val switchedOn: Set<WikiSectionId> = emptySet(),
    internal val hiddenSections: Set<String> = emptySet(),
    internal val gitworkSections: Boolean = true,
) {
    internal object Reader : ObjectReader<ClientWiki>("ClientWiki", {
        fun switchedOn() = buildSet {
            fun flag(key: String, id: WikiSectionId) {
                if (optional<Switch>(key)?.enabled == true) add(id)
            }
            flag("launchpad", WikiSectionId.LAUNCHPAD)
            flag("insights", WikiSectionId.INSIGHTS)
            flag("costs", WikiSectionId.COSTS)
            flag("estimates", WikiSectionId.ESTIMATES)
            flag("comparisons", WikiSectionId.COMPARISONS)
            flag("board", WikiSectionId.BOARD)
            flag("updates", WikiSectionId.UPDATES)
            flag("support", WikiSectionId.SUPPORT)
            flag("codeHandover", WikiSectionId.CODE_HANDOVER)
            if (optional<Boolean>("roundupEnabled") == true) add(WikiSectionId.ROUNDUP)
            if (optional<Boolean>("deliveryEnabled") == true) add(WikiSectionId.DELIVERY)
            if (has("designSystem")) add(WikiSectionId.DESIGN_SYSTEM)
        }
        ClientWiki(
            visibleSections = if (has("visibleSections")) list("visibleSections") else null,
            logoUrl = optional<Brand>("designSystem")?.logoUrl,
            clientId = optional("clientId") ?: "",
            clientName = optional("clientName") ?: "Client",
            clientSlug = optional("clientSlug") ?: "",
            website = optional("website"),
            updatedAt = moment("updatedAt"),
            headerLinks = optional("headerLinks"),
            docPages = list("pages"),
            textPages = optional("freePages") ?: TextPages(),
            changelog = list("changelog"),
            intakeEnabled = optional("intakeEnabled") ?: false,
            requests = list("intakeItems"),
            requestCategories = list("intakeCategories"),
            blockers = list("blockers"),
            monitors = optional("monitors") ?: Monitors(),
            platforms = optional("clientPlatforms") ?: Platforms(),
            team = list("team"),
            productTeam = list("productTeam"),
            teamEnabled = optional("teamEnabled") ?: false,
            documents = optional("documents") ?: Documents(),
            metrics = optional("metrics") ?: Metrics(),
            meetings = optional("meetings") ?: Meetings(),
            launchpad = optional("launchpad"),
            invoicesEnabled = optional("invoicesEnabled") ?: false,
            timeline = optional("timeline") ?: Timeline(),
            courseRequestCounts = optional("courseRequestCounts"),
            updatesSummary = optional("updates"),
            switchedOn = switchedOn(),
            hiddenSections = list<String>("hiddenSections").toSet(),
            gitworkSections = optional("gitworkSections") ?: true,
        )
    })

    /**
     * The sections the team's wiki shows for this client, in the web sidebar's order.
     *
     * Mirrors `availableSections` in `wiki-workspace.tsx`. A flag is enough for the team (an empty
     * section is the one they came to fill in); `hiddenSections` only hides doc pages. Invoices is
     * listed when it's switched on; whether this person may read it is the invoices route's call,
     * so the app asks before showing it.
     */
    val sections: List<WikiSectionId> get() = WikiSectionId.entries.filter(::isOn)

    fun isOn(section: WikiSectionId): Boolean {
        val shown = visibleSections ?: return isSwitchedOn(section)
        // The doc pages come one by one; the app gathers them in one row.
        return if (section == WikiSectionId.DOCS) visibleDocPages.isNotEmpty() else section.id in shown
    }

    private fun isSwitchedOn(section: WikiSectionId): Boolean = when (section) {
        WikiSectionId.TIMELINE -> true
        WikiSectionId.MONITORS -> monitors.enabled
        WikiSectionId.DOCUMENTS -> documents.enabled
        WikiSectionId.INTAKE -> intakeEnabled || blockers.isNotEmpty()
        WikiSectionId.INVOICES -> invoicesEnabled
        WikiSectionId.PAGES -> textPages.enabled
        WikiSectionId.TEAM -> teamEnabled
        WikiSectionId.METRICS -> metrics.enabled
        WikiSectionId.MEETINGS -> meetings.enabled
        WikiSectionId.PLATFORMS -> platforms.enabled
        WikiSectionId.CHANGELOG -> changelog.isNotEmpty()
        WikiSectionId.DOCS -> visibleDocPages.isNotEmpty()
        WikiSectionId.COURSE_REQUESTS, WikiSectionId.GOLF_DATA -> gitworkSections && clientSlug == "wedge"
        else -> section in switchedOn
    }

    /** The doc pages the team's sidebar lists: written ones, not removed from the wiki. */
    val visibleDocPages: List<DocPage>
        get() = docPages.filter { page -> page.section?.let { visibleSections?.contains(it) ?: (it !in hiddenSections) } ?: false }
            .sortedWith(compareBy({ it.sortOrder ?: 0 }, { it.title }))

    @Serializable
    internal data class Brand(val logoUrl: String? = null)

    @Serializable
    data class HeaderLinks(val platformName: String? = null, val productionUrl: String? = null, val stagingUrl: String? = null)

    /** One of the six doc pages. Its content is Markdown, except API docs, which is structured. */
    @Serializable(with = DocPage.Reader::class)
    data class DocPage(
        val id: String,
        val type: String,
        val title: String,
        val sortOrder: Int? = null,
        val updatedAt: Timestamp? = null,
        val markdown: String? = null,
        val apiDocs: ApiDocs? = null,
    ) {
        internal object Reader : ObjectReader<DocPage>("DocPage", {
            val markdown = optional<String>("content")
            DocPage(
                id = required("id"),
                type = optional("type") ?: "CUSTOM",
                title = optional("title") ?: "",
                sortOrder = optional("sortOrder"),
                updatedAt = moment("updatedAt"),
                markdown = markdown,
                apiDocs = if (markdown == null) optional("content") else null,
            )
        })

        /**
         * The web's section id for this page type (`TYPE_TO_SECTION`); null for types the sidebar
         * doesn't list.
         */
        val section: String?
            get() = when (type) {
                "IA_GUIDE" -> "ia"
                "DEV_API_GUIDE" -> "dev-guide"
                "API_DOCS" -> "api-docs"
                "ARCHITECTURE" -> "architecture"
                "RUNBOOK" -> "runbook"
                "DATA_MODEL" -> "data-model"
                else -> null
            }

        /** The page's title, or the web's name for its type when it has none. */
        val displayTitle: String
            get() = if (title.isNotBlank()) title else when (type) {
                "IA_GUIDE" -> "Info architecture"
                "DEV_API_GUIDE" -> "Developer guide"
                "API_DOCS" -> "API docs"
                "ARCHITECTURE" -> "Architecture"
                "RUNBOOK" -> "Runbook"
                "DATA_MODEL" -> "Data model"
                else -> "Untitled"
            }
    }

    /** The API reference page (`ApiDocsContent` on the web). */
    @Serializable
    data class ApiDocs(
        val title: String? = null,
        val description: String? = null,
        val environment: String? = null,
        val specVersion: String? = null,
        val websiteLabel: String? = null,
        val websiteUrl: String? = null,
        val servers: List<Server>? = null,
        val endpoints: List<ApiEndpoint>? = null,
    ) {
        @Serializable
        data class Server(val url: String, val label: String? = null) {
            val id: String get() = url
        }

        @Serializable
        data class ApiEndpoint(
            val tag: String? = null,
            val method: String,
            val path: String,
            val operationId: String? = null,
            val auth: Boolean? = null,
            val summary: String? = null,
            val parameters: List<Parameter>? = null,
            val requestBody: String? = null,
            val responseExample: String? = null,
        ) {
            val id: String get() = "$method $path"
        }

        @Serializable
        data class Parameter(
            val name: String,
            /** path · query · header */
            @SerialName("in") val location: String? = null,
            val required: Boolean? = null,
            val description: String? = null,
        ) {
            val id: String get() = location.orEmpty() + name
        }
    }

    @Serializable(with = TextPages.Reader::class)
    data class TextPages(val enabled: Boolean = false, val pages: List<TextPage> = emptyList()) {
        internal object Reader : ObjectReader<TextPages>("TextPages", { TextPages(optional("enabled") ?: false, list("pages")) })
    }

    /**
     * A free-text page (§180). `content` is Markdown; an H2 or H3 ending in "?" is a question that
     * folds open (§184).
     */
    @Serializable
    data class TextPage(
        val id: String,
        val title: String,
        val content: String? = null,
        /** The team's own page: never on the client's copy. */
        val teamOnly: Boolean? = null,
        val createdByName: String? = null,
        val updatedByName: String? = null,
        val createdAt: Timestamp? = null,
        val updatedAt: Timestamp? = null,
    )

    @Serializable
    data class ChangelogEntry(
        val id: String,
        /** IOS · ANDROID · FIRESTICK · WEB · ALL */
        val platform: String? = null,
        val version: String? = null,
        val title: String,
        val body: String? = null,
        val releasedAt: Timestamp? = null,
        val createdAt: Timestamp? = null,
        /** PENDING · APPROVED */
        val status: String? = null,
        val approvedAt: Timestamp? = null,
        val approvedByName: String? = null,
    ) {
        val isPending: Boolean get() = status?.uppercase() == "PENDING"

        /** When it went out, else when it was written. */
        val date: Instant? get() = releasedAt ?: createdAt
    }

    /** A request the client (or the team for them) raised in Requests. */
    @Serializable
    data class Request(
        val id: String,
        /** BUG · FEEDBACK · TASK · DESIGN */
        val type: String? = null,
        val title: String,
        val description: String? = null,
        /** LOW · MEDIUM · HIGH */
        val priority: String? = null,
        val requestedBy: String? = null,
        val externalRef: String? = null,
        val categoryId: String? = null,
        val categoryLabel: String? = null,
        val externalUrl: String? = null,
        val attachmentUrls: List<String>? = null,
        /** What the team set: NEW · TRIAGED · PROMOTED · CLOSED. */
        val status: String? = null,
        /** The task it became, once it has. */
        val taskId: String? = null,
        /** Where it has got to, in the client's words, derived by the server (`deriveRequestStage`). */
        val stage: String? = null,
        val hasImage: Boolean? = null,
        val device: String? = null,
        val osVersion: String? = null,
        val createdAt: Timestamp? = null,
        val updatedAt: Timestamp? = null,
        val comments: List<Comment>? = null,
    ) {
        val thread: List<Comment> get() = comments.orEmpty()
        val isOpen: Boolean get() = stage?.uppercase() !in setOf("DONE", "CLOSED")

        /** Someone marked it dealt with, whatever became of its task. */
        val isDealtWith: Boolean get() = status?.uppercase() == "CLOSED" || stage?.uppercase() == "CLOSED"
        val isTask: Boolean get() = !taskId.isNullOrEmpty()

        /**
         * The client can still change it or take it back: nobody has picked it up
         * (`intake-items/[id]` answers 409 after that).
         */
        val isUntouched: Boolean get() = status?.uppercase() == "NEW" && !isTask
    }

    /** Something a request can be filed under (`IntakeCategory`): a name, and the type it counts as. */
    @Serializable
    data class RequestCategory(
        val id: String,
        val label: String,
        /** BUG · FEEDBACK · TASK · DESIGN */
        val mapsTo: String,
    )

    @Serializable
    data class Comment(
        val id: String,
        /** TEAM · CLIENT */
        val authorKind: String? = null,
        val authorName: String? = null,
        val body: String? = null,
        val createdAt: Timestamp? = null,
        val editedAt: Timestamp? = null,
        val deleted: Boolean? = null,
        val hasImage: Boolean? = null,
        /** The person reading may change it: their own, worked out by the server. */
        val canEdit: Boolean? = null,
        val canDelete: Boolean? = null,
    ) {
        val isTeam: Boolean get() = authorKind?.uppercase() == "TEAM"
    }

    /** A task blocked on the client: the developer's question and the client's answer. */
    @Serializable
    data class Blocker(
        val taskId: String,
        val title: String,
        val blockedReason: String? = null,
        val blockedAt: Timestamp? = null,
        val category: String? = null,
        val blockedResponse: String? = null,
        val blockedResponseAt: Timestamp? = null,
    ) {
        val id: String get() = taskId
        /** "Already sorted" with no words is an answer too: the server stamps when. */
        val isAnswered: Boolean get() = blockedResponseAt != null || !blockedResponse.isNullOrBlank()
    }

    @Serializable(with = Monitors.Reader::class)
    data class Monitors(
        val enabled: Boolean = false,
        val monitors: List<Monitor> = emptyList(),
        /** Open incidents, then ones resolved in the last 30 days. */
        val incidents: List<Incident> = emptyList(),
    ) {
        internal object Reader : ObjectReader<Monitors>("Monitors", {
            Monitors(optional("enabled") ?: false, list("monitors"), list("incidents"))
        })
    }

    @Serializable
    data class Monitor(
        val id: String,
        val name: String,
        /** HTTP · TCP · HEARTBEAT */
        val type: String? = null,
        val target: String? = null,
        val enabled: Boolean? = null,
        /** PRODUCTION · STAGING … */
        val environment: String? = null,
        /** UP · DEGRADED · DOWN · UNKNOWN */
        val status: String? = null,
        val checkedAt: Timestamp? = null,
        val latencyMs: Int? = null,
        val statusCode: Int? = null,
        val error: String? = null,
        val intervalMinutes: Int? = null,
        val uptime: Uptime? = null,
        val avgLatencyMs: Double? = null,
        val history: List<Check>? = null,
        /** Not checked recently enough to trust `status` (§105). Shown instead of the last result. */
        val stale: Boolean? = null,
        val heartbeat: Heartbeat? = null,
        val maintenance: Maintenance? = null,
        val ssl: Certificate? = null,
        val domain: Domain? = null,
        val remoteNote: String? = null,
    ) {
        @Serializable
        data class Uptime(val d1: Double? = null, val d7: Double? = null, val d30: Double? = null)

        @Serializable
        data class Check(val status: String, val latencyMs: Int? = null, val checkedAt: Timestamp)

        /** ⚠️ `pingUrl` is the credential and is deliberately not decoded. */
        @Serializable
        data class Heartbeat(val lastPingAt: Timestamp? = null, val lastPingOk: Boolean? = null, val graceMinutes: Int? = null)

        @Serializable
        data class Maintenance(val until: Timestamp, val note: String? = null)

        @Serializable
        data class Certificate(val expiresAt: Timestamp? = null, val issuer: String? = null, val error: String? = null)

        @Serializable
        data class Domain(val name: String? = null, val expiresAt: Timestamp? = null, val error: String? = null)

        val isStale: Boolean get() = stale == true
        val isPaused: Boolean get() = enabled == false
    }

    @Serializable
    data class Incident(
        val id: String,
        val monitorName: String? = null,
        /** down · flaky */
        val kind: String? = null,
        val title: String? = null,
        /** investigating · identified · monitoring · resolved */
        val status: String? = null,
        val startedAt: Timestamp? = null,
        val resolvedAt: Timestamp? = null,
        val acknowledgedAt: Timestamp? = null,
        val acknowledgedByName: String? = null,
        val updates: List<Update>? = null,
    ) {
        @Serializable
        data class Update(
            val id: String,
            val status: String? = null,
            val message: String? = null,
            val authorName: String? = null,
            val createdAt: Timestamp? = null,
            /** The client sees it too. */
            val isPublic: Boolean? = null,
        )

        val isOpen: Boolean get() = resolvedAt == null
    }

    @Serializable(with = Platforms.Reader::class)
    data class Platforms(val enabled: Boolean = false, val platforms: List<Platform> = emptyList()) {
        internal object Reader : ObjectReader<Platforms>("Platforms", { Platforms(optional("enabled") ?: false, list("platforms")) })
    }

    /**
     * One of the client's platforms (§190). Sign-in details are never sent to the wiki: only
     * whether Gitwork holds some (`hasLogins`).
     */
    @Serializable
    data class Platform(
        val id: String,
        val name: String,
        val platformType: String? = null,
        val url: String? = null,
        val stagingUrl: String? = null,
        val repoUrl: String? = null,
        val links: List<Link>? = null,
        val renewsOn: Timestamp? = null,
        val renewalNote: String? = null,
        val hasLogins: Boolean? = null,
    ) {
        @Serializable
        data class Link(val label: String, val url: String) {
            val id: String get() = label + url
        }
    }

    @Serializable
    data class TeamMember(
        val name: String,
        val initials: String? = null,
        val avatarUrl: String? = null,
        val bio: String? = null,
        val profile: Profile? = null,
        val key: String? = null,
    ) {
        val id: String get() = key ?: name

        /** The top of their public profile; only their job title unless they've made it public. */
        @Serializable
        data class Profile(val role: String? = null, val location: String? = null, val tagline: String? = null, val about: String? = null)
    }

    @Serializable(with = Documents.Reader::class)
    data class Documents(val enabled: Boolean = false, val documents: List<Document> = emptyList()) {
        internal object Reader : ObjectReader<Documents>("Documents", { Documents(optional("enabled") ?: false, list("documents")) })
    }

    /** A resource: a link, a Foundry document, or an uploaded file. */
    @Serializable
    data class Document(
        val id: String,
        val title: String,
        /** FOUNDRY · LINK · FILE */
        val kind: String,
        val url: String? = null,
        val host: String? = null,
        val fileName: String? = null,
        val fileSize: Long? = null,
        val addedAt: Timestamp? = null,
    ) {
        val isFile: Boolean get() = kind.uppercase() == "FILE"
    }

    @Serializable(with = Metrics.Reader::class)
    data class Metrics(
        val enabled: Boolean = false,
        /** care · api; null when nothing is connected. */
        val source: String? = null,
        val sourceLabel: String? = null,
        /** "YYYY-MM". */
        val period: String? = null,
        val previousPeriod: String? = null,
        val capturedAt: Timestamp? = null,
        val metrics: List<Metric> = emptyList(),
        /** One "YYYY-MM" per entry in each metric's `history`, oldest first. */
        val historyPeriods: List<String> = emptyList(),
        /** The month still running ("December so far"), when the source offers it. */
        val monthToDate: MonthToDate? = null,
    ) {
        internal object Reader : ObjectReader<Metrics>("Metrics", {
            Metrics(
                enabled = optional("enabled") ?: false,
                source = optional("source"),
                sourceLabel = optional("sourceLabel"),
                period = optional("period"),
                previousPeriod = optional("previousPeriod"),
                capturedAt = moment("capturedAt"),
                metrics = list("metrics"),
                historyPeriods = list("historyPeriods"),
                monthToDate = optional("monthToDate"),
            )
        })

        @Serializable(with = MonthToDate.Reader::class)
        data class MonthToDate(val period: String? = null, val capturedAt: Timestamp? = null, val metrics: List<Metric> = emptyList()) {
            internal object Reader : ObjectReader<MonthToDate>("MonthToDate", {
                MonthToDate(optional("period"), moment("capturedAt"), list("metrics"))
            })
        }
    }

    @Serializable
    data class Metric(
        val key: String,
        val label: String,
        val value: Double? = null,
        val unit: String? = null,
        val group: String? = null,
        val money: Boolean? = null,
        /** The figure to compare with, or null when there's none to compare honestly with. */
        val previous: Double? = null,
        /** Hidden from the client by Gitwork (the team's copy still carries it). */
        val hidden: Boolean? = null,
        /** One value per `historyPeriods` entry; null where that month has no figure. */
        val history: List<Double?>? = null,
    ) {
        val id: String get() = key

        /**
         * Formatted as the web formats it (`formatMetric`), except that whole pounds lose their
         * pence: money to two places, other figures to at most two, the currency sign flush and the
         * percent sign taking no space.
         */
        val display: String
            get() {
                val value = value ?: return "\u2014"
                // £28,000, but £28,000.50: whole pounds need no pence.
                val number = when {
                    money != true -> decimal(value, 0, 2)
                    value == floor(value) -> decimal(value, 0, 0)
                    else -> decimal(value, 2, 2)
                }
                return when (unit) {
                    null, "" -> number
                    "£", "$", "€" -> unit + number
                    "%" -> "$number%"
                    else -> "$number $unit"
                }
            }

        /** The change on the previous period, as a share; null with nothing to compare (or from 0). */
        val change: Double?
            get() = if (value == null || previous == null || previous == 0.0) null else (value - previous) / abs(previous)
    }

    @Serializable(with = Meetings.Reader::class)
    data class Meetings(
        val enabled: Boolean = false,
        /** Shared meetings, newest first. */
        val meetings: List<Meeting> = emptyList(),
    ) {
        internal object Reader : ObjectReader<Meetings>("Meetings", { Meetings(optional("enabled") ?: false, list("meetings")) })
    }

    @Serializable
    data class Meeting(
        val id: String,
        val title: String,
        val startedAt: Timestamp? = null,
        val summary: String? = null,
        val decisions: List<String>? = null,
        val actions: List<Action>? = null,
    ) {
        @Serializable
        data class Action(val id: String, val title: String, val owner: String? = null, val done: Boolean? = null)
    }

    /** A section's switch, for the sections the app only links to. */
    @Serializable
    internal data class Switch(val enabled: Boolean? = null)

    /**
     * `WikiTimeline`, at the grain the client sees: phases, what's done in each, milestones. Never
     * who is doing what.
     */
    @Serializable(with = Timeline.Reader::class)
    data class Timeline(
        val blocks: List<Phase> = emptyList(),
        val milestones: List<Milestone> = emptyList(),
        /** Live work on no phase, which still counts toward done and total (`summariseDelivery`). */
        val unassigned: List<TimelineTask> = emptyList(),
    ) {
        internal object Reader : ObjectReader<Timeline>("Timeline", { Timeline(list("blocks"), list("milestones"), list("unassigned")) })
    }

    @Serializable
    data class Phase(
        val id: String,
        val name: String,
        val progress: Double? = null,
        /** Tasks per board status (`DONE`, `DOING` …). Absent on some blocks: `tasks` is then counted. */
        val statusCounts: Map<String, Int>? = null,
        val tasks: List<TimelineTask>? = null,
        val startDate: Timestamp? = null,
        val endDate: Timestamp? = null,
    ) {
        /** Tasks finished, as `doneOf` counts them: the status counts when there are some. */
        val done: Int get() = if (statusCounts != null) statusCounts["DONE"] ?: 0 else tasks.orEmpty().count { it.done == true }
        val total: Int get() = statusCounts?.values?.sum() ?: tasks.orEmpty().size

        /** Null for a phase nobody has broken into tasks: that isn't 0% done. */
        val percent: Int? get() = percent(done, total)
    }

    @Serializable
    data class TimelineTask(
        val title: String,
        val done: Boolean? = null,
        val completedAt: Timestamp? = null,
        val startedAt: Timestamp? = null,
    )

    @Serializable
    data class Milestone(val id: String, val name: String, val date: Timestamp)

    /**
     * `summariseDelivery` in `src/lib/wiki-delivery.ts`, rule for rule, so the app never disagrees
     * with the web's Delivery, Timeline header or dashboard.
     */
    data class DeliverySummary(
        val done: Int,
        val total: Int,
        /** Null when there is nothing to count (no phases, or phases with no tasks). */
        val percent: Int?,
        val phasesComplete: Int,
        val phasesInFlight: Int,
        val phasesNotStarted: Int,
        val nextMilestone: Milestone?,
        val milestonesHit: Int,
        /** Questions from the developers the client hasn't answered yet. */
        val waitingOnClient: Int,
        /** No plan at all, which is not the same as a plan that's 0% done. */
        val noTimeline: Boolean,
    )

    fun deliverySummary(now: Instant = Instant.now()): DeliverySummary {
        val phases = timeline.blocks
        val complete = phases.count { it.total > 0 && it.done == it.total }
        val inFlight = phases.count { it.total > 0 && it.done != it.total && it.done > 0 }
        val done = phases.sumOf { it.done } + timeline.unassigned.count { it.done == true }
        val total = phases.sumOf { it.total } + timeline.unassigned.size
        val upcoming = timeline.milestones.filter { it.date >= now }
        return DeliverySummary(
            done = done,
            total = total,
            percent = percent(done, total),
            phasesComplete = complete,
            phasesInFlight = inFlight,
            phasesNotStarted = phases.size - complete - inFlight,
            nextMilestone = upcoming.minByOrNull { it.date },
            milestonesHit = timeline.milestones.size - upcoming.size,
            waitingOnClient = blockers.count { !it.isAnswered },
            noTimeline = phases.isEmpty(),
        )
    }

    /** `CourseRequestCounts`: requests per status, and all of them. */
    @Serializable(with = CourseRequestCounts.Reader::class)
    data class CourseRequestCounts(val new: Int = 0, val sent: Int = 0, val added: Int = 0, val rejected: Int = 0, val total: Int = 0) {
        internal object Reader : ObjectReader<CourseRequestCounts>("CourseRequestCounts", {
            CourseRequestCounts(
                new = optional("NEW") ?: 0,
                sent = optional("SENT") ?: 0,
                added = optional("ADDED") ?: 0,
                rejected = optional("REJECTED") ?: 0,
                total = optional("total") ?: 0,
            )
        })
    }

    /** `WikiUpdatesSummary`. */
    @Serializable
    data class UpdatesSummary(val enabled: Boolean? = null, val published: Int? = null, val latest: Latest? = null) {
        @Serializable
        data class Latest(
            val subject: String,
            /** The Monday, "YYYY-MM-DD" (midnight UTC once decoded). */
            val weekStart: Timestamp? = null,
            val publishedAt: Timestamp? = null,
        )
    }
}

private fun percent(done: Int, total: Int): Int? = if (total == 0) null else (done.toDouble() / total * 100).roundToInt()

/** A figure as this phone writes numbers. */
internal fun decimal(value: Double, least: Int, most: Int): String = NumberFormat.getNumberInstance().apply {
    maximumFractionDigits = most
    minimumFractionDigits = least
}.format(value)

/** A wiki section, by the id the web uses for it (`?section=`), in the sidebar's order. */
enum class WikiSectionId(val id: String, val title: String, val group: WikiSectionGroup) {
    TIMELINE("timeline", "Timeline", WikiSectionGroup.OVERVIEW),
    DELIVERY("delivery", "Delivery", WikiSectionGroup.OVERVIEW),
    ROUNDUP("roundup", "RoundUp", WikiSectionGroup.OVERVIEW),
    UPDATES("updates", "Updates", WikiSectionGroup.OVERVIEW),
    MEETINGS("meetings", "Meetings", WikiSectionGroup.OVERVIEW),
    TEAM("team", "Team", WikiSectionGroup.OVERVIEW),
    BOARD("board", "Plan", WikiSectionGroup.TOGETHER),
    INTAKE("intake", "Requests", WikiSectionGroup.TOGETHER),
    LAUNCHPAD("launchpad", "Launchpad", WikiSectionGroup.TOGETHER),
    SUPPORT("support", "Support", WikiSectionGroup.TOGETHER),
    COURSE_REQUESTS("course-requests", "Course requests", WikiSectionGroup.TOGETHER),
    METRICS("metrics", "Metrics", WikiSectionGroup.NUMBERS),
    INSIGHTS("insights", "Charts", WikiSectionGroup.NUMBERS),
    GOLF_DATA("golf-data", "Golf data", WikiSectionGroup.NUMBERS),
    COMPARISONS("comparisons", "Comparisons", WikiSectionGroup.PLANS),
    ESTIMATES("estimates", "Estimates", WikiSectionGroup.PLANS),
    COSTS("costs", "Running costs", WikiSectionGroup.PLANS),
    INVOICES("invoices", "Invoices", WikiSectionGroup.PLANS),
    PLATFORMS("platforms", "Platforms", WikiSectionGroup.PRODUCT),
    MONITORS("monitors", "Monitors", WikiSectionGroup.PRODUCT),
    CHANGELOG("changelog", "Changelog", WikiSectionGroup.PRODUCT),
    DOCUMENTS("documents", "Resources", WikiSectionGroup.PRODUCT),
    DESIGN_SYSTEM("design-system", "Design system", WikiSectionGroup.DOCS),
    PAGES("pages", "Pages", WikiSectionGroup.DOCS),
    CODE_HANDOVER("code-handover", "Code handover", WikiSectionGroup.DOCS),

    /** The six doc pages share one row, as on the web (`DOC_PAGE_SECTIONS`, §76). */
    DOCS("docs", "Docs", WikiSectionGroup.DOCS);

    companion object {
        /** From a link's `?section=`; null for one this version doesn't know. */
        fun of(id: String?): WikiSectionId? = entries.firstOrNull { it.id == id }
    }
}

/** `WIKI_SECTION_GROUPS`, in the web's order. */
enum class WikiSectionGroup(val id: String, val title: String) {
    OVERVIEW("overview", "Overview"),
    TOGETHER("together", "Working together"),
    NUMBERS("numbers", "Numbers"),
    PLANS("plans", "Plans & costs"),
    PRODUCT("product", "Product"),
    DOCS("docs", "Docs & handover"),
}

/**
 * `GET /api/clients/{slug}/wiki/invoices` (§390). Admins and HR only: anyone else is refused, and
 * the app then leaves Invoices out of the wiki.
 */
@Serializable(with = WikiInvoices.Reader::class)
data class WikiInvoices(
    /** ok · no_folder · unavailable · nested · error */
    val state: String,
    val invoices: List<Invoice> = emptyList(),
    val partial: Boolean? = null,
    val message: String? = null,
) {
    internal object Reader : ObjectReader<WikiInvoices>("WikiInvoices", {
        WikiInvoices(optional("state") ?: "error", list("invoices"), optional("partial"), optional("message"))
    })

    @Serializable
    data class Invoice(
        /** The Drive file id: what opens it. */
        val id: String,
        val name: String,
        val number: String? = null,
        /** "YYYY-MM-DD". */
        val date: Timestamp? = null,
        val amount: Amount? = null,
        /** The subfolder it sits in, e.g. "2026". */
        val path: String? = null,
        val mimeType: String? = null,
        val size: Long? = null,
    )

    @Serializable
    data class Amount(
        /** In pence or cents, so a total never drifts. */
        val minor: Long,
        val currency: String,
    ) {
        val value: Double get() = minor / 100.0
    }
}

/**
 * `POST /api/me/web-session`: a link that opens one wiki page in the browser already signed in. It
 * works once, for a minute, so ask for it when the page is about to open (§442).
 */
@Serializable
data class WebSessionLink(val url: String)

object WikiApi {
    /**
     * The wiki, the team's copy or the client's own, without course requests, board cards or code file contents,
     * which the web also loads on their own.
     */
    fun wiki(door: WikiDoor): Endpoint<ClientWiki> =
        get(door.root, "courseRequests" to "0", "board" to "0", "code" to "0")

    fun invoices(door: WikiDoor): Endpoint<WikiInvoices> = get(door.path("invoices"))

    /** [page] is the plain address of the page ([wikiUrl]). */
    fun webSession(page: HttpUrl): Endpoint<WebSessionLink> =
        send(HttpMethod.POST, "api/me/web-session", mapOf("path" to page.encodedPath + page.encodedQuery?.let { "?$it" }.orEmpty()))
}

/**
 * Paths to the wiki's files, for `ApiClient.download` and the image loader (both send the app's
 * token to Foundry, and only to Foundry).
 */
object WikiFiles {
    fun document(door: WikiDoor, id: String): String = door.path("documents/${id.urlPathEncoded}/file")
    fun invoice(door: WikiDoor, fileId: String): String = door.path("invoices/file/${fileId.urlPathEncoded}")
    fun requestImage(door: WikiDoor, requestId: String): String =
        door.path("intake-items/${requestId.urlPathEncoded}/image")
    fun commentImage(door: WikiDoor, requestId: String, commentId: String): String =
        door.path("intake-items/${requestId.urlPathEncoded}/comments/${commentId.urlPathEncoded}/image")
    fun launchpadFile(door: WikiDoor, itemId: String, fileId: String): String =
        door.path("launchpad/items/${itemId.urlPathEncoded}/files/${fileId.urlPathEncoded}")
}

/**
 * The client's wiki on the web (`/wiki/<slug>?section=…&page=…`, §385, §399): opens on that section
 * for the team in Portal, and for a client on their own copy.
 */
fun HttpUrl.wikiUrl(clientSlug: String, section: String? = null, page: String? = null): HttpUrl =
    newBuilder().addPathSegment("wiki").addPathSegment(clientSlug).apply {
        if (section != null) addQueryParameter("section", section)
        if (page != null) addQueryParameter("page", page)
    }.build()

/** A place in a client's own copy: the address their link has, which asks for their sign-in. */
fun HttpUrl.wikiUrl(wiki: PortalSession.Wiki, section: String? = null, page: String? = null): HttpUrl =
    newBuilder().addPathSegment("wiki").addPathSegment(wiki.slug).addPathSegment(wiki.token).apply {
        if (section != null) addQueryParameter("section", section)
        if (page != null) addQueryParameter("page", page)
    }.build()
