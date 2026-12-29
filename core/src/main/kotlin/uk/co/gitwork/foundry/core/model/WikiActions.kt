package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.serializer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.ObjectReader
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.TimestampSerializer
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.upload
import uk.co.gitwork.foundry.core.api.urlPathEncoded
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.util.UUID

// What a team member can change in a client's wiki, as the web's routes take it
// (`src/app/api/clients/[slug]/wiki/**`). Each answers with the record as it now stands, so the
// screen shows what the server kept rather than what it was asked for.

/**
 * What the signed-in person may do in a wiki, by the same rules the routes enforce. The server
 * still decides; this only keeps a control it would refuse off the screen.
 */
data class WikiRights(
    /** Launchpad, Meetings and Updates (`canManageClients`). */
    val manages: Boolean,
    /** Turning a request into a task (Admin and above). */
    val promotes: Boolean,
    /** The changelog and the Plan's cards (Developer and above). */
    val writes: Boolean,
    /** Monitors: everyone but guests. */
    val monitors: Boolean,
    /**
     * A client in their own wiki: they answer, approve, add and edit what's theirs, and never see
     * the team's controls.
     */
    val isClient: Boolean = false,
) {
    /** Filing requests and replying to them, and writing in Pages: the team and the client alike. */
    val files: Boolean get() = writes || isClient

    /** The Launchpad's answers, files and ticks, which are the client's to give. */
    val answers: Boolean get() = manages || isClient

    /** The Plan's cards. */
    val plans: Boolean get() = writes || isClient

    companion object {
        /** `src/app/api/wiki/[token]`: what a signed-in client may do. */
        val client = WikiRights(manages = false, promotes = false, writes = false, monitors = false, isClient = true)

        fun of(me: Me?): WikiRights {
            val guest = me == null || me.role == "GUEST"
            return WikiRights(
                manages = !guest && me.can("clients.manage"),
                promotes = me?.isAdmin == true,
                writes = !guest,
                monitors = !guest,
            )
        }

        /** Everything, for the made-up wiki in screenshots. */
        val all = WikiRights(manages = true, promotes = true, writes = true, monitors = true)
    }
}

// Requests

/** `POST …/intake-items`. The server puts the signed-in person down as who raised it. */
@Serializable
data class WikiRequestDraft(
    /** BUG · FEEDBACK · TASK · DESIGN */
    val type: String = "FEEDBACK",
    val title: String = "",
    val description: String? = null,
    /** LOW · MEDIUM · HIGH */
    val priority: String = "MEDIUM",
    val categoryId: String? = null,
    val device: String? = null,
) {
    companion object {
        /** `REQUEST_MAX_TITLE`. */
        const val MAX_TITLE = 180
    }
}

/** The statuses a person sets. What a request that became a task shows comes from the task. */
enum class WikiRequestStatus(
    val wire: String,
    val title: String,
    /** The stage the server derives for a request without a task (`deriveRequestStage`). */
    val stage: String,
) {
    NEW("NEW", "New", "NEW"),
    REVIEWING("TRIAGED", "Reviewing", "REVIEWING"),
    DEALT_WITH("CLOSED", "Dealt with", "CLOSED"),
}

/** The status as the picker has it; a request that became a task counts as being reviewed. */
val ClientWiki.Request.chosenStatus: WikiRequestStatus
    get() = when {
        isDealtWith -> WikiRequestStatus.DEALT_WITH
        status?.uppercase() == "NEW" || (status == null && stage?.uppercase() == "NEW") -> WikiRequestStatus.NEW
        else -> WikiRequestStatus.REVIEWING
    }

/**
 * The status to send. Reopening a request that already has a task goes back to PROMOTED, so it
 * isn't left looking as though nobody had picked it up.
 */
fun ClientWiki.Request.wireStatus(choice: WikiRequestStatus): String =
    if (choice != WikiRequestStatus.DEALT_WITH && isTask) "PROMOTED" else choice.wire

/** `POST …/promote`: the request, and the task it became. */
@Serializable
data class WikiPromotion(val item: ClientWiki.Request? = null, val taskId: String)

@Serializable
private data class WikiReplyBody(val body: String, val mentionIds: List<String>? = null)

object WikiRequestsApi {
    fun add(door: WikiDoor, draft: WikiRequestDraft): Endpoint<ClientWiki.Request> =
        send(HttpMethod.POST, door.path("intake-items"), draft)

    fun setStatus(door: WikiDoor, id: String, status: String): Endpoint<ClientWiki.Request> =
        send(HttpMethod.PATCH, path(door, id), mapOf("status" to status))

    /** The screenshot on a request: a JPEG of up to 8 MB. */
    fun attachImage(door: WikiDoor, id: String, jpeg: ByteArray): Endpoint<ClientWiki.Request> =
        upload(HttpMethod.POST, "${path(door, id)}/image", jpeg, field = "file", filename = "Screenshot.jpg", mimeType = "image/jpeg")

    fun delete(door: WikiDoor, id: String): Endpoint<Empty> = request(HttpMethod.DELETE, path(door, id))

    fun promote(door: WikiDoor, id: String): Endpoint<WikiPromotion> =
        send(HttpMethod.POST, "${path(door, id)}/promote", JsonObject(emptyMap()))

    /** Who can be @mentioned in a reply. */
    fun mentionables(door: WikiDoor): Endpoint<WikiMentionables> = get(door.path("mentionables"))

    /**
     * A reply: words, a screenshot, or both. With a screenshot they go up in one request, so a
     * reply never exists with neither (`readReplyInput`).
     */
    fun reply(
        door: WikiDoor,
        id: String,
        body: String,
        mentions: List<WikiMentionable> = emptyList(),
        jpeg: ByteArray? = null,
    ): Endpoint<ClientWiki.Comment> {
        val path = "${path(door, id)}/comments"
        val mentionIds = WikiMentionable.named(body, mentions).map { it.id }
        if (jpeg == null) return send(HttpMethod.POST, path, WikiReplyBody(body, mentionIds.ifEmpty { null }))
        val boundary = "Foundry-${UUID.randomUUID()}"
        val form = ByteArrayOutputStream()
        fun write(text: String) = form.write(text.toByteArray())
        write("--$boundary\r\nContent-Disposition: form-data; name=\"body\"\r\n\r\n$body\r\n")
        if (mentionIds.isNotEmpty()) {
            write("--$boundary\r\nContent-Disposition: form-data; name=\"mentionIds\"\r\n\r\n${FoundryJson.encodeToString(mentionIds)}\r\n")
        }
        write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"Screenshot.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n")
        form.write(jpeg)
        write("\r\n--$boundary--\r\n")
        return Endpoint(
            HttpMethod.POST, path, serializer(), body = form.toByteArray(),
            contentType = "multipart/form-data; boundary=$boundary", timeoutSeconds = 120,
        )
    }

    private fun path(door: WikiDoor, id: String) = door.path("intake-items/${id.urlPathEncoded}")
}

/** Someone who can be @mentioned on a client's requests: the team, and the client's own people. */
@Serializable
data class WikiMentionable(
    val id: String,
    val name: String,
    /** TEAM · CLIENT */
    val kind: String,
) {
    val isClient: Boolean get() = kind == "CLIENT"

    companion object {
        /** Of those picked, the ones whose "@Name" is still in the text. The server takes eight at most. */
        fun named(text: String, picked: List<WikiMentionable>): List<WikiMentionable> =
            picked.filter { "@${it.name}" in text }.take(8)

        /** Names starting with what was typed first, then any word starting with it. */
        fun matching(query: String, people: List<WikiMentionable>, limit: Int = 4): List<WikiMentionable> {
            val typed = query.trim().lowercase()
            fun rank(name: String): Int? = when {
                name.lowercase().startsWith(typed) -> 0
                name.lowercase().split(' ').any { it.startsWith(typed) } -> 1
                else -> null
            }
            return people.mapNotNull { person -> rank(person.name)?.let { person to it } }
                .sortedWith(compareBy({ it.second }, { it.first.name }))
                .map { it.first }.take(limit)
        }
    }
}

@Serializable
data class WikiMentionables(val people: List<WikiMentionable>)

// Monitors

/** Which of a client's environments a monitor watches. The client only ever sees production's. */
@Serializable
enum class WikiMonitorEnvironment(val wire: String, val title: String) {
    @SerialName("production") PRODUCTION("production", "Production"),
    @SerialName("staging") STAGING("staging", "Staging"),
    @SerialName("development") DEVELOPMENT("development", "Development"),
    @SerialName("testing") TESTING("testing", "Testing"),
}

/**
 * `POST …/monitors` and `PATCH …/monitors/[id]`: only what this form sets, so anything set on the
 * web (a keyword, headers, an expected status) stays as it is.
 */
@Serializable
data class WikiMonitorDraft(
    val name: String = "",
    /** Null for a heartbeat, whose type and address are fixed. */
    val type: Kind? = Kind.HTTP,
    val target: String? = "",
    val environment: WikiMonitorEnvironment = WikiMonitorEnvironment.PRODUCTION,
    val intervalMinutes: Int = 5,
) {
    @Serializable
    enum class Kind(val title: String) { HTTP("Website or API"), TCP("Port") }

    /**
     * Trimmed, with https:// where a website's address has no scheme. Null when something is
     * missing or the address can't be checked.
     */
    val ready: WikiMonitorDraft?
        get() {
            val name = name.trim().ifEmpty { return null }
            var address = target.orEmpty().trim()
            when (type) {
                null -> return copy(name = name, target = null)
                Kind.HTTP -> {
                    if ("://" !in address) address = "https://$address"
                    // Only http and https parse at all.
                    val url = address.toHttpUrlOrNull() ?: return null
                    if ('.' !in url.host) return null
                }
                Kind.TCP -> {
                    val parts = address.split(':')
                    if (parts.size != 2 || parts[0].isEmpty() || parts[1].toIntOrNull() !in 1..65535) return null
                }
            }
            return copy(name = name, target = address)
        }

    companion object {
        /** The form, filled in from a monitor that exists. */
        fun of(monitor: ClientWiki.Monitor): WikiMonitorDraft {
            val kind = Kind.entries.firstOrNull { it.name == monitor.type?.uppercase() }
            return WikiMonitorDraft(
                name = monitor.name,
                type = kind,
                target = if (kind == null) null else monitor.target.orEmpty(),
                environment = WikiMonitorEnvironment.entries.firstOrNull { it.wire == monitor.environment?.lowercase() }
                    ?: WikiMonitorEnvironment.PRODUCTION,
                intervalMinutes = monitor.intervalMinutes ?: 5,
            )
        }
    }
}

/** `INCIDENT_STATUSES`, in the web's words. */
@Serializable
enum class WikiIncidentStatus(val wire: String, val title: String) {
    @SerialName("investigating") INVESTIGATING("investigating", "Investigating"),
    @SerialName("identified") IDENTIFIED("identified", "Identified"),
    @SerialName("monitoring") MONITORING("monitoring", "Monitoring a fix"),
    @SerialName("resolved") RESOLVED("resolved", "Resolved"),
}

@Serializable
private data class WikiIncidentBody(
    val status: WikiIncidentStatus,
    val message: String,
    val isPublic: Boolean,
    val action: String = "update",
)

object WikiMonitorsApi {
    /**
     * The answer waits for the check: up to 15 seconds for a site that's down, then 25 more from a
     * second place. Giving up sooner calls a monitor that was added a failure.
     */
    private const val CHECK_SECONDS = 60L

    /** Adds it and checks it once, so it answers with how it's doing. */
    fun add(door: WikiDoor, draft: WikiMonitorDraft): Endpoint<ClientWiki.Monitor> =
        send(HttpMethod.POST, door.path("monitors"), draft, timeoutSeconds = CHECK_SECONDS)

    fun edit(door: WikiDoor, id: String, draft: WikiMonitorDraft): Endpoint<ClientWiki.Monitor> =
        send(HttpMethod.PATCH, path(door, id), draft)

    fun delete(door: WikiDoor, id: String): Endpoint<Empty> = request(HttpMethod.DELETE, path(door, id))

    /** Checks it now, and answers with what it found. */
    fun run(door: WikiDoor, id: String): Endpoint<ClientWiki.Monitor> =
        request(HttpMethod.POST, "${path(door, id)}/run", timeoutSeconds = CHECK_SECONDS)

    fun setEnabled(door: WikiDoor, id: String, enabled: Boolean): Endpoint<ClientWiki.Monitor> =
        send(HttpMethod.PATCH, path(door, id), mapOf("enabled" to enabled))

    /** Pauses its alerts until then; null ends maintenance now, so it has to be written rather than left out. */
    fun setMaintenance(door: WikiDoor, id: String, until: Instant?, note: String?): Endpoint<ClientWiki.Monitor> =
        send(HttpMethod.PATCH, path(door, id), buildJsonObject {
            put("maintenanceUntil", until?.let { FoundryJson.encodeToJsonElement(TimestampSerializer, it) } ?: JsonNull)
            put("maintenanceNote", JsonPrimitive(note.takeIf { until != null }))
        })

    /** Says someone is on it. */
    fun acknowledgeIncident(door: WikiDoor, id: String): Endpoint<ClientWiki.Incident> =
        send(HttpMethod.POST, incidentPath(door, id), mapOf("action" to "acknowledge"))

    /** Posts an update: Resolved closes the incident, any other status reopens a closed one. */
    fun updateIncident(door: WikiDoor, id: String, status: WikiIncidentStatus, message: String, isPublic: Boolean): Endpoint<ClientWiki.Incident> =
        send(HttpMethod.POST, incidentPath(door, id), WikiIncidentBody(status, message, isPublic))

    private fun path(door: WikiDoor, id: String) = door.path("monitors/${id.urlPathEncoded}")
    private fun incidentPath(door: WikiDoor, id: String) = door.path("monitors/incidents/${id.urlPathEncoded}")
}

// Changelog

/** `POST …/changelog`. */
@Serializable
data class WikiChangeDraft(
    /** IOS · ANDROID · FIRESTICK · WEB · ALL */
    val platform: String = "IOS",
    val version: String = "",
    val title: String = "",
    val body: String? = null,
    /** "YYYY-MM-DD" */
    val releasedAt: String? = null,
    /** PENDING waits for the client's approval. */
    val status: String = "PENDING",
)

/** `PATCH …/changelog/[id]`. The platform can't change. An empty body clears it; a date left out stays. */
@Serializable
data class WikiChangeEdit(val version: String, val title: String, val body: String, val releasedAt: String? = null)

object WikiChangelogApi {
    fun add(door: WikiDoor, draft: WikiChangeDraft): Endpoint<ClientWiki.ChangelogEntry> =
        send(HttpMethod.POST, door.path("changelog"), draft)

    fun edit(door: WikiDoor, id: String, edit: WikiChangeEdit): Endpoint<ClientWiki.ChangelogEntry> =
        send(HttpMethod.PATCH, path(door, id), edit)

    fun setApproved(door: WikiDoor, id: String, approved: Boolean): Endpoint<ClientWiki.ChangelogEntry> =
        send(HttpMethod.PATCH, path(door, id), mapOf("status" to if (approved) "APPROVED" else "PENDING"))

    fun delete(door: WikiDoor, id: String): Endpoint<Empty> = request(HttpMethod.DELETE, path(door, id))

    private fun path(door: WikiDoor, id: String) = door.path("changelog/${id.urlPathEncoded}")
}

// Meetings

/** `GET …/meetings`: every recent meeting with notes, and whether the client can see it. */
@Serializable(with = WikiMeetingChoices.Reader::class)
data class WikiMeetingChoices(val meetings: List<Choice>) {
    internal object Reader : ObjectReader<WikiMeetingChoices>("WikiMeetingChoices", { WikiMeetingChoices(list("meetings")) })

    @Serializable
    data class Choice(val id: String, val title: String, val startedAt: Timestamp? = null, val shared: Boolean)
}

@Serializable
private data class WikiMeetingShareBody(val meetingId: String, val shared: Boolean)

object WikiMeetingsApi {
    fun choices(door: WikiDoor): Endpoint<WikiMeetingChoices> = get(door.path("meetings"))

    fun share(door: WikiDoor, id: String, shared: Boolean): Endpoint<Empty> =
        send(HttpMethod.PATCH, door.path("meetings"), WikiMeetingShareBody(id, shared))
}

// Updates

/** `POST …/updates`: one week's update. Publishing a week that already has one replaces it. */
@Serializable
data class WikiUpdateDraft(
    /** The Monday, "YYYY-MM-DD". */
    val weekStart: String,
    val subject: String,
    val body: String,
) {
    /** Why it can't go out, in a sentence (`publishProblem`); null when it can. */
    val problem: String?
        get() = when {
            subject.isBlank() -> "Give the update a subject."
            subject.length > 200 -> "The subject is too long (200 characters at most)."
            body.isBlank() -> "The update is empty."
            body.length > 20_000 -> "The update is too long (20,000 characters at most)."
            else -> null
        }

    companion object {
        /** The Monday of a date's week in UTC, "YYYY-MM-DD", as the server names a week. */
        fun week(date: Instant, weeksAgo: Int = 0): String =
            date.atZone(ZoneOffset.UTC).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .minusWeeks(weeksAgo.toLong()).toString()
    }
}

/**
 * `POST /api/clients/{slug}/weekly-update`: Foundry's draft of the week, to edit before it goes
 * out. Nothing is sent by asking for it.
 */
@Serializable
data class WikiWeeklyDraft(val draft: Draft) {
    @Serializable
    data class Draft(val subject: String, val body: String)
}

object WikiUpdatesApi {
    fun list(door: WikiDoor): Endpoint<WikiUpdates> = get(door.path("updates"))

    fun publish(door: WikiDoor, draft: WikiUpdateDraft): Endpoint<WikiUpdates.Published> =
        send(HttpMethod.POST, door.path("updates"), draft)

    /** Takes an update off the client's wiki. Kept on the server, never deleted. */
    fun unpublish(door: WikiDoor, id: String): Endpoint<Empty> =
        request(HttpMethod.DELETE, door.path("updates/${id.urlPathEncoded}"))

    fun draft(clientSlug: String, lastWeek: Boolean): Endpoint<WikiWeeklyDraft> =
        send(HttpMethod.POST, "api/clients/${clientSlug.urlPathEncoded}/weekly-update", mapOf("week" to if (lastWeek) "last" else "this"))
}
