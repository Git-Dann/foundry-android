package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.urlPathEncoded

/**
 * A client as the list shows it (`GET /api/clients`, `toClientListItem` on the server).
 *
 * Money fields (`monthlyCost`, `retainerDays`…) are null unless the person may see client
 * financials. Show them only when they're present **and** the workspace has dev rates switched on
 * (`Me.showDevRates`), the same two checks the web makes. Nothing here assumes access.
 */
@Serializable
data class ClientSummary(
    val id: String,
    val slug: String,
    val name: String,
    /** ACTIVE · LEAD · PAUSED · ARCHIVED … kept as text so a new status can't break decoding. */
    val status: String,
    val logoUrl: String? = null,
    /** The brand's colour from its design system (`#RRGGBB`), when it has one. */
    val brandColour: String? = null,
    val devCount: Int? = null,
    val people: List<Person>? = null,
    /** Green / amber / red, with the reasons, when Foundry has a view on it. */
    val health: Health? = null,
    /** The latest Pulse score; null when the person can't see Pulse. */
    val pulseHealthScore: Int? = null,
    val launchpad: Launchpad? = null,
    /** FIXED_SCOPE · PHASED · ROLLING · RETAINER; absent on clients derived from proposals. */
    val engagementType: String? = null,
    val endDate: Timestamp? = null,
    val updatedAt: Timestamp? = null,
    // Money: null unless the person may see client financials.
    val monthlyCost: MonthlyCost? = null,
    val retainerDays: Double? = null,
    val retainerDaysUsed: Double? = null,
) {
    @Serializable
    data class Person(val id: String, val name: String, val avatarUrl: String? = null)

    @Serializable
    data class Health(
        /** green · amber · red */
        val level: String,
        val reasons: List<String>,
    )

    @Serializable
    data class Launchpad(val percent: Int, val needed: Int)

    @Serializable
    data class MonthlyCost(val amount: Double, val currency: String)

    /** "Retainer", "Fixed scope"… for the engagement type, or null. */
    val engagementLabel: String?
        get() = when (engagementType) {
            "FIXED_SCOPE" -> "Fixed scope"
            "PHASED" -> "Phased"
            "ROLLING" -> "Rolling"
            "RETAINER" -> "Retainer"
            else -> null
        }
}

@Serializable
data class ClientList(val clients: List<ClientSummary>)

@Serializable
data class ClientReply(val client: ClientSummary)

/** What the phone's client form holds. */
data class ClientDraft(
    val name: String = "",
    val website: String = "",
    val contactName: String = "",
    val contactEmail: String = "",
    val contactPhone: String = "",
    val city: String = "",
    val country: String = "",
    val engagementType: String? = null,
    /** A new logo, as the web saves one: a `data:` URL. Null leaves the logo as it is. */
    val logo: String? = null,
) {
    constructor(record: ClientDetail.Record) : this(
        name = record.name,
        website = record.website.orEmpty(),
        contactName = record.primaryContactName.orEmpty(),
        contactEmail = record.primaryContactEmail.orEmpty(),
        contactPhone = record.primaryContactPhone.orEmpty(),
        city = record.city.orEmpty(),
        country = record.country.orEmpty(),
        engagementType = record.engagementType,
    )

    /** Only what differs. A field that was emptied is sent empty, which clears it. */
    fun changes(before: ClientDraft?): ClientChanges {
        val old = before ?: ClientDraft()
        return ClientChanges(buildJsonObject {
            fun changed(key: String, field: (ClientDraft) -> String) {
                val now = field(this@ClientDraft).trim()
                if (now != field(old)) put(key, JsonPrimitive(now))
            }
            changed("name") { it.name }
            changed("website") { it.website }
            changed("primaryContactName") { it.contactName }
            changed("primaryContactEmail") { it.contactEmail }
            changed("primaryContactPhone") { it.contactPhone }
            changed("city") { it.city }
            changed("country") { it.country }
            if (logo != null) put("logoUrl", JsonPrimitive(logo))
            // A null here is written, and clears it.
            if (engagementType != old.engagementType) put("engagementType", JsonPrimitive(engagementType))
        })
    }
}

/** What the client form sends, made by [ClientDraft.changes]. */
@ConsistentCopyVisibility
data class ClientChanges internal constructor(internal val body: JsonObject)

@Serializable
private data class ClientPause(val status: String, val pauseNote: String? = null)

/** A client that was deleted: kept as it was, off every list, until it's restored. */
@Serializable
data class DeletedClient(
    val id: String,
    val name: String,
    val slug: String,
    val logoUrl: String? = null,
    val deletedAt: Timestamp,
)

@Serializable
data class DeletedClientList(val clients: List<DeletedClient>)

object ClientsApi {
    /**
     * Active clients the person can open (the server scopes it to their assignments). [status] asks for others:
     * `INACTIVE` is paused ones, and `LEAD` comes back empty for anyone but a Super Admin.
     */
    fun list(search: String? = null, status: String? = null): Endpoint<ClientList> =
        get("api/clients", "search" to search?.takeIf { it.isNotEmpty() }, "status" to status)

    /** Adding and editing need `clients.manage`. Renaming a client changes its address (`slug`). */
    fun add(changes: ClientChanges): Endpoint<ClientReply> = send(HttpMethod.POST, "api/clients", changes.body)
    fun edit(slug: String, changes: ClientChanges): Endpoint<ClientReply> =
        send(HttpMethod.PATCH, "api/clients/${slug.urlPathEncoded}", changes.body)

    /** ⚠️ The server also ends everyone's place on the client, and making it active again doesn't put them back. */
    fun pause(slug: String, note: String?): Endpoint<ClientReply> = status(slug, ClientPause("INACTIVE", note))
    fun activate(slug: String): Endpoint<ClientReply> = status(slug, ClientPause("ACTIVE"))

    /** Needs `clients.manage`. */
    fun deleted(): Endpoint<DeletedClientList> = get("api/clients/deleted")

    /**
     * Takes it off every list and its team off it. Everything on it is kept, and [restore] brings it
     * back (without the team). Deleting one for good stays on the web, for Super Admins.
     */
    fun delete(slug: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/clients/${slug.urlPathEncoded}")
    fun restore(slug: String): Endpoint<Empty> = request(HttpMethod.POST, "api/clients/${slug.urlPathEncoded}/restore")

    private fun status(slug: String, body: ClientPause): Endpoint<ClientReply> =
        send(HttpMethod.POST, "api/clients/${slug.urlPathEncoded}/status", body)
}

val Me.canManageClients: Boolean get() = hasProduct("clients") && role != "GUEST" && can("clients.manage")
