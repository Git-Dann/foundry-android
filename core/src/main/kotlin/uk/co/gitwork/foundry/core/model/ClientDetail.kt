package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.urlPathEncoded
import java.time.Instant
import java.time.ZoneId

/**
 * `GET /api/clients/{slug}`. Only what the app shows is decoded; the record also carries
 * platforms, designs, proposals and studies, which other screens read.
 *
 * ⚠️ The server returns `retainerDays`, `retainerDaysUsed` and `bank` here to anyone who can read
 * the client, with no financial check (a known server gap). They are deliberately **not** decoded,
 * so the app can't show them by accident.
 */
@Serializable
data class ClientDetail(
    val client: Record,
    val lifecycle: List<LifecycleEvent>,
    val placements: List<Placement>,
) {
    @Serializable
    data class Record(
        val id: String,
        val slug: String,
        val name: String,
        val status: String,
        val logoUrl: String? = null,
        val website: String? = null,
        val city: String? = null,
        val country: String? = null,
        val primaryContactName: String? = null,
        val primaryContactEmail: String? = null,
        val primaryContactPhone: String? = null,
        val googleDriveFolderUrl: String? = null,
        val slackInternalChannelName: String? = null,
        val engagementType: String? = null,
        val endDate: Timestamp? = null,
        val createdAt: Timestamp? = null,
    )

    @Serializable
    data class LifecycleEvent(
        val id: String,
        val label: String,
        val detail: String,
        val at: Timestamp? = null,
        /** done · ready · waiting */
        val status: String,
        val ongoing: Boolean? = null,
    )

    /** A developer placed on the client. `offBench` people work off-billing and aren't counted. */
    @Serializable
    data class Placement(
        val id: String,
        /** Their Staff record, for taking them off the client. */
        val candidateId: String? = null,
        val candidateName: String,
        val candidateJobTitle: String? = null,
        val candidateStack: List<String>,
        val candidateAvatarUrl: String? = null,
        val offBench: Boolean? = null,
        val projectName: String,
        val endDate: Timestamp? = null,
        val allocationPercent: Int? = null,
        /** When they started on the client. */
        val startDate: Timestamp? = null,
        /** The placement's own note, as written on Staff. */
        val notes: String? = null,
    )

    /** Placements that are still running, in the order the server gave. */
    val currentPlacements: List<Placement>
        get() = Instant.now().let { now -> placements.filter { it.endDate == null || it.endDate > now } }
}

object ClientDetailApi {
    fun client(slug: String): Endpoint<ClientDetail> = get("api/clients/${slug.urlPathEncoded}")

    /** Team only: a guest gets 403. */
    fun facts(clientSlug: String): Endpoint<ClientFacts> = get("api/clients/${clientSlug.urlPathEncoded}/facts")

    /** Marks a fact wrong, for everyone, or puts it back. */
    fun hideFact(clientSlug: String, id: String, hidden: Boolean): Endpoint<Empty> =
        send(HttpMethod.PATCH, "api/clients/${clientSlug.urlPathEncoded}/facts", FactHide(id, hidden))

    /** Internal only. */
    fun deliveryTimeline(clientSlug: String, weeks: Int = 4): Endpoint<DeliveryTimeline> =
        get("api/clients/${clientSlug.urlPathEncoded}/delivery-timeline", "weeks" to weeks.toString())
}

// Projects (§150)

@Serializable
data class ClientProjects(
    val projects: List<Project>,
    val canSeeMoney: Boolean,
    /** Only when asked for ([ProjectsApi.listToEdit]). */
    val documents: List<LinkableDocument>? = null,
) {
    /** An accepted, signed or invoiced document a project can take its budget from. */
    @Serializable
    data class LinkableDocument(
        val id: String,
        val title: String,
        /** Null unless the person may see money. */
        val total: Double? = null,
        val currency: String? = null,
    )
}

@Serializable
data class Project(
    val id: String,
    val name: String,
    /** PLANNED · ACTIVE · ON_HOLD · DONE */
    val status: String,
    val startDate: Timestamp,
    val endDate: Timestamp? = null,
    val document: Linked? = null,
    val progress: Progress,
    /** How much of the time has gone, 0 to 1; null with no end date. */
    val timeShare: Double? = null,
    val releases: List<Release>,
    /** Null unless the person may see client financials. */
    val money: Money? = null,
) {
    @Serializable
    data class Linked(val id: String, val title: String)

    @Serializable
    data class Progress(
        val tasks: Int,
        val done: Int,
        /** 0 to 1, null when there are no tasks. */
        val share: Double? = null,
    )

    @Serializable
    data class Release(val id: String, val label: String)

    @Serializable
    data class Money(
        val currency: String,
        val budget: Double? = null,
        val spent: Double? = null,
        val verdict: Verdict,
        /** Typed by hand, when no document is linked. */
        val manualBudget: Budget? = null,
    ) {
        @Serializable
        data class Budget(val amount: Double, val currency: String)

        @Serializable
        data class Verdict(
            val kind: String,
            val text: String,
            /** neutral · good · warning · danger */
            val tone: String,
        )
    }

    val statusLabel: String
        get() = when (status) {
            "PLANNED" -> "Planned"
            "ACTIVE" -> "Active"
            "ON_HOLD" -> "On hold"
            "DONE" -> "Done"
            else -> status.lowercase().replaceFirstChar(Char::uppercase)
        }
}

/** A field that can be left as it is, set, or cleared (`To(null)`). */
sealed interface Change<out T : Any> {
    data object Keep : Change<Nothing>
    data class To<T : Any>(val value: T?) : Change<T>
}

data class ProjectDraft(
    val name: String,
    val status: String,
    /** "2026-12-23". Null leaves it as it is. */
    val startDate: String?,
    val endDate: Change<String>,
    /** The accepted document that sets the budget. */
    val documentId: Change<String> = Change.Keep,
    /** Null leaves it. The server refuses a typed budget alongside a document, so it's never sent with one. */
    val budget: Budget? = null,
) {
    sealed interface Budget {
        data object None : Budget
        data class Amount(val amount: Double, val currency: String) : Budget
    }

    internal fun body(): JsonObject = buildJsonObject {
        put("name", JsonPrimitive(name))
        put("status", JsonPrimitive(status))
        if (startDate != null) put("startDate", JsonPrimitive(startDate))
        if (endDate is Change.To) put("endDate", JsonPrimitive(endDate.value))
        if (documentId is Change.To) put("documentId", JsonPrimitive(documentId.value))
        if (documentId is Change.To && documentId.value != null) return@buildJsonObject
        when (budget) {
            null -> Unit
            Budget.None -> {
                put("budgetAmount", JsonNull)
                put("budgetCurrency", JsonNull)
            }
            is Budget.Amount -> {
                put("budgetAmount", JsonPrimitive(budget.amount))
                put("budgetCurrency", JsonPrimitive(budget.currency))
            }
        }
    }

    companion object {
        /** The person's own calendar day, as `2026-12-23`. */
        fun day(date: Instant, zone: ZoneId = ZoneId.systemDefault()): String = date.atZone(zone).toLocalDate().toString()
    }
}

/** Changing a project needs `clients.manage`. */
object ProjectsApi {
    fun list(clientSlug: String): Endpoint<ClientProjects> = get(path(clientSlug))

    /** With the documents a project can be linked to. */
    fun listToEdit(clientSlug: String): Endpoint<ClientProjects> = get(path(clientSlug), "documents" to "1")

    fun add(clientSlug: String, draft: ProjectDraft): Endpoint<Empty> = send(HttpMethod.POST, path(clientSlug), draft.body())
    fun edit(clientSlug: String, id: String, draft: ProjectDraft): Endpoint<Empty> =
        send(HttpMethod.PATCH, "${path(clientSlug)}/${id.urlPathEncoded}", draft.body())

    /** The server keeps it, archived. */
    fun archive(clientSlug: String, id: String): Endpoint<Empty> =
        request(HttpMethod.DELETE, "${path(clientSlug)}/${id.urlPathEncoded}")

    private fun path(slug: String) = "api/clients/${slug.urlPathEncoded}/projects"
}

// Facts and decisions (§374)

@Serializable
data class ClientFacts(
    val facts: List<ClientFact>,
    /** Facts that carry a price, left out because the person can't see prices. */
    val pricedHidden: Int,
) {
    fun hiding(id: String): ClientFacts = copy(facts = facts.filter { it.id != id })

    /** What to show: not hidden and not superseded by a newer one, newest first (the server's order). */
    val current: List<ClientFact> get() = facts.filter { it.hiddenAt == null && it.supersededById == null }
}

@Serializable
data class ClientFact(
    val id: String,
    /** fact · decision */
    val kind: String,
    val text: String,
    /** meeting · request (raw, so a new source can't break decoding) */
    val sourceType: String,
    val sourceTitle: String,
    val sourceDate: Timestamp,
    val supersededById: String? = null,
    val hiddenAt: Timestamp? = null,
) {
    val isDecision: Boolean get() = kind == "decision"
}

@Serializable
private data class FactHide(val id: String, val hidden: Boolean)

/** What happened, week by week (§142): `GET /api/clients/{slug}/delivery-timeline?weeks=N`. */
@Serializable
data class DeliveryTimeline(val weeks: List<Week>, val state: State, val readAt: Timestamp? = null) {
    @Serializable
    data class Week(
        /** YYYY-MM-DD, the Monday. */
        val start: String,
        val label: String,
        val items: List<Item>,
    ) {
        val id: String get() = start
    }

    @Serializable
    data class Item(
        val id: String,
        /** done · started · shipped · request · meeting · incident · document · blocked · tidy */
        val kind: String,
        val at: Timestamp,
        val title: String,
        val detail: String? = null,
        val href: String? = null,
        val people: List<String>,
        val group: String? = null,
    ) {
        val kindLabel: String
            get() = when (kind) {
                "done" -> "Done"
                "started" -> "Started"
                "shipped" -> "Released"
                "request" -> "Request"
                "meeting" -> "Meeting"
                "incident" -> "Outage"
                "document" -> "Document"
                "blocked" -> "Blocked"
                "tidy" -> "Tidy-up"
                else -> kind.lowercase().replaceFirstChar(Char::uppercase)
            }
    }

    @Serializable
    data class State(
        val inProgress: List<OpenTask>,
        val upNext: List<OpenTask>,
        val waitingOnClient: List<Waiting>,
        val nextRelease: NextRelease? = null,
    )

    @Serializable
    data class OpenTask(
        val id: String,
        val title: String,
        val group: String? = null,
        val people: List<String>,
        val dueDate: String? = null,
    )

    @Serializable
    data class Waiting(
        val id: String,
        val title: String,
        val need: String,
        val since: Timestamp? = null,
        val href: String? = null,
    )

    @Serializable
    data class NextRelease(val label: String, val endDate: Timestamp? = null, val done: Int, val total: Int)

    /** The most recent things first, across weeks. */
    val recent: List<Item> get() = weeks.flatMap { it.items }.sortedByDescending { it.at }
}

// Pages on the web, from the address the app talks to (`ApiClient.baseUrl`).

/** The client's page in Portal. */
fun HttpUrl.portalUrl(clientSlug: String): HttpUrl = newBuilder().addPathSegments("app/portal").addPathSegment(clientSlug).build()

/** The client's task board. */
fun HttpUrl.boardUrl(clientSlug: String): HttpUrl = portalUrl(clientSlug).newBuilder().addPathSegment("tasks").build()

// Who's on the client

/** A developer who can be put on a client, from Staff. */
@Serializable
data class Developer(
    val id: String,
    val name: String,
    val primaryStack: String? = null,
    val photoUrl: String? = null,
    val currentClients: List<Client>,
) {
    @Serializable
    data class Client(val id: String? = null, val name: String)
}

@Serializable
data class DeveloperList(val items: List<Developer>)

@Serializable
private data class NewPlacement(val clientId: String, val clientName: String, val projectName: String, val startDate: Timestamp)

@Serializable
private data class PlacementEnd(val endDate: Timestamp)

object PlacementsApi {
    /** Those with a login: a record without one is a leftover, not someone to place. */
    fun developers(): Endpoint<DeveloperList> =
        get("api/codeclear/candidates", "pageSize" to "200", "sortBy" to "name", "sortDir" to "asc", "signedIn" to "1")

    /**
     * Opens one place, worded as the web's Assign Developers does. ⚠️ The web's own call
     * (`current-clients`) replaces everything someone is on, so a stale list would take them off
     * clients.
     */
    fun place(developerId: String, clientId: String, clientName: String, from: Instant): Endpoint<Empty> = send(
        HttpMethod.POST, "api/codeclear/candidates/${developerId.urlPathEncoded}/placements",
        NewPlacement(clientId, clientName, projectName = "Active engagement", startDate = from),
    )

    /** Ends a place; it stays in their history. */
    fun end(id: String, developerId: String, on: Instant): Endpoint<Empty> = send(
        HttpMethod.PATCH, "api/codeclear/candidates/${developerId.urlPathEncoded}/placements/${id.urlPathEncoded}",
        PlacementEnd(on),
    )
}

val Me.canPlaceDevelopers: Boolean get() = hasProduct("codeclear") && role != "GUEST" && can("codeclear") && can("code.manage")
