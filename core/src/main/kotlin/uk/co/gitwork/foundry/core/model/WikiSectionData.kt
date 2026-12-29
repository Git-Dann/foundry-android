package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.ElementReader
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.ObjectReader
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.readList
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.urlPathEncoded
import java.text.Normalizer

/**
 * `GET /api/clients/{slug}/wiki/course-requests`: every course request, newest first. The wiki
 * leaves them out (`courseRequests=0`) because one client has thousands; the section loads them on
 * its own, as the web does (§140). Decoded leniently: a row that can't be read is dropped.
 */
@Serializable(with = WikiCourseRequests.Reader::class)
data class WikiCourseRequests(val requests: List<CourseRequest>) {
    internal object Reader : ElementReader<WikiCourseRequests>("WikiCourseRequests", { json, element ->
        WikiCourseRequests(json.readList(CourseRequest.serializer(), element))
    })

    /** `CourseRequestRecord`. */
    @Serializable(with = CourseRequest.Reader::class)
    data class CourseRequest(
        val id: String,
        val courseName: String,
        val country: String? = null,
        /** NEW · SENT · ADDED · REJECTED */
        val status: String = "NEW",
        val notes: String? = null,
        /** When it was last marked Sent; null for rows from before that was recorded. */
        val sentAt: Timestamp? = null,
        val createdAt: Timestamp? = null,
        val updatedAt: Timestamp? = null,
    ) {
        internal object Reader : ObjectReader<CourseRequest>("CourseRequest", {
            CourseRequest(
                id = required("id"),
                courseName = optional("courseName") ?: "",
                country = optional("country"),
                status = optional<String>("status")?.uppercase() ?: "NEW",
                notes = optional("notes"),
                sentAt = moment("sentAt"),
                createdAt = moment("createdAt"),
                updatedAt = moment("updatedAt"),
            )
        })

        /** The country, unless an intake bug left an id in it (`safeCountry`). */
        val cleanCountry: String? get() = country?.takeUnless { it.isBlank() || uuid.matches(it) }

        /**
         * The first line of real detail in the notes, without the feed's "Via Big Wedge API" line
         * (`notesPreviewOf`).
         */
        val notesPreview: String?
            get() {
                val lines = notes?.lines() ?: return null
                val kept = if (lines.first().lowercase().startsWith("via big wedge api")) lines.drop(1) else lines
                return kept.joinToString("\n").trim().substringBefore("\n").ifEmpty { null }
            }

        /** "Course, Country": what the team pastes into the course provider (`copyLines`). */
        val copyLine: String get() = listOfNotNull(courseName.trim(), cleanCountry).filter { it.isNotEmpty() }.joinToString(", ")
    }

    /**
     * How many requests name each course, by request id, spellings folded together
     * (`computeCourseDemand`): a course asked for once isn't demand; three golfers is.
     */
    fun demand(): Map<String, Int> =
        requests.groupBy { request -> courseKey(request.courseName).ifEmpty { " " + request.id } }.values
            .flatMap { group -> group.map { it.id to group.size } }.toMap()
}

private val uuid = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
private val accents = Regex("\\p{Mn}+")
private val punctuation = Regex("[^a-z0-9]+")
private val designator = Regex(
    "\\s+(golf and country club|golf country club|golf club|golf course|golf centre|golf center|golf complex|country club|golf links|golf|gc)$",
)

/** `courseKey`: lower case, no accents or punctuation, without "The" and "Golf Club" and the like. */
internal fun courseKey(name: String): String {
    val folded = Normalizer.normalize(name, Normalizer.Form.NFD).replace(accents, "").lowercase().replace("ß", "ss")
    var key = folded.replace(punctuation, " ").trim().removePrefix("the ")
    while (true) {
        // Again until nothing changes: "X Golf Club Golf" is in the real data.
        val shorter = key.replace(designator, "").trim()
        if (shorter == key) return key.replace(" ", "")
        key = shorter
    }
}

object CourseRequestsApi {
    fun list(door: WikiDoor): Endpoint<WikiCourseRequests> = get(door.path("course-requests"))

    /** NEW · SENT · ADDED · REJECTED */
    fun setStatus(door: WikiDoor, id: String, status: String): Endpoint<WikiCourseRequests.CourseRequest> =
        send(HttpMethod.PATCH, door.path("course-requests/${id.urlPathEncoded}"), mapOf("status" to status))
}

/**
 * `GET /api/clients/{slug}/wiki/updates` (§147): the client's copy of what happened week by week,
 * the weekly updates the team published, and where things stand now (`UpdatesView`).
 */
@Serializable(with = WikiUpdates.Reader::class)
data class WikiUpdates(
    val weeks: List<Week> = emptyList(),
    val state: State = State(),
    val published: List<Published> = emptyList(),
    /** Sources that couldn't be read just now, so the weeks may be missing some of it. */
    val failed: List<String> = emptyList(),
    val readAt: Timestamp? = null,
) {
    internal object Reader : ObjectReader<WikiUpdates>("WikiUpdates", {
        WikiUpdates(list("weeks"), optional("state") ?: State(), list("published"), list("failed"), moment("readAt"))
    })

    @Serializable(with = Week.Reader::class)
    data class Week(
        /** The Monday, "YYYY-MM-DD". */
        val start: String,
        /** "This week", "Last week", or "Week of 7 Dec". */
        val label: String? = null,
        /** "3 done, 1 released", or "Quiet". */
        val summary: String? = null,
        val items: List<Item> = emptyList(),
    ) {
        internal object Reader : ObjectReader<Week>("UpdatesWeek", {
            Week(required("start"), optional("label"), optional("summary"), list("items"))
        })

        val id: String get() = start
    }

    /** Something that happened: a task done or started, a release, a request, a meeting, an outage. */
    @Serializable
    data class Item(
        val id: String,
        /** done · started · shipped · request · meeting · incident · document · blocked */
        val kind: String,
        val at: Timestamp? = null,
        val title: String,
        val detail: String? = null,
        val group: String? = null,
    )

    @Serializable(with = State.Reader::class)
    data class State(
        val inProgress: List<OpenTask> = emptyList(),
        val upNext: List<OpenTask> = emptyList(),
        val waitingOnClient: List<Waiting> = emptyList(),
        val nextRelease: NextRelease? = null,
    ) {
        internal object Reader : ObjectReader<State>("UpdatesState", {
            State(list("inProgress"), list("upNext"), list("waitingOnClient"), optional("nextRelease"))
        })

        val isEmpty: Boolean get() = inProgress.isEmpty() && upNext.isEmpty() && waitingOnClient.isEmpty() && nextRelease == null
    }

    @Serializable
    data class OpenTask(val id: String, val title: String, val group: String? = null, val dueDate: Timestamp? = null)

    @Serializable
    data class Waiting(
        val id: String,
        val title: String,
        /** What's needed from the client. */
        val need: String? = null,
        val since: Timestamp? = null,
    )

    @Serializable
    data class NextRelease(val label: String, val endDate: Timestamp? = null, val done: Int, val total: Int)

    /** A weekly update as it was sent: frozen, so the client's record never changes. */
    @Serializable
    data class Published(
        val id: String,
        /** The Monday, "YYYY-MM-DD". */
        val weekStart: String,
        val subject: String,
        val body: String,
        val publishedAt: Timestamp? = null,
        /** First name only. */
        val publishedBy: String? = null,
    )
}
