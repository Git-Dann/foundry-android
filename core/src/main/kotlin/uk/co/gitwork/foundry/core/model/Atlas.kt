package uk.co.gitwork.foundry.core.model

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.ObjectReader
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.text.CaselessOrder
import java.time.Instant
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

// Atlas is the second brain on the Work Mac. The app never talks to it: every request goes to
// Foundry (`POST /api/v1/atlas`), which checks who is asking and which clients they may see, and
// passes on only Work data. When the Mac is away Foundry answers what it can itself and says so.

/** Which clients the person may ask about, their last 28 days, and whether the Mac is there. */
@Serializable
data class AtlasDirectory(
    val online: Boolean,
    val through: Timestamp? = null,
    /** Only the first 200 clients came back. */
    val limited: Boolean = false,
    val clients: List<Client>,
    /** What an answer can be drawn from: meeting, wiki, page, task, document, slack, drive. */
    val sources: List<String> = emptyList(),
) {
    @Serializable
    data class Client(
        val slug: String,
        val name: String,
        /** Top-level tasks that came in, and were finished, in the last 28 days. */
        val created: Int,
        val done: Int,
        /** The backlog now. */
        val open: Int,
        /** It has a Drive folder this person may look through. */
        val linked: Boolean = false,
    )

    val created: Int get() = clients.sumOf { it.created }
    val done: Int get() = clients.sumOf { it.done }

    /** Falling furthest behind first, then the biggest backlog. */
    val byPressure: List<Client>
        get() = clients.sortedWith(compareByDescending<Client> { it.created - it.done }.thenByDescending { it.open }.thenBy(CaselessOrder) { it.name })
}

/** The business's last twelve months: totals only, never a name. */
@Serializable
data class AtlasYear(val through: String, val boards: Int, val months: List<Month>) {
    @Serializable
    data class Month(
        /** "2026-11-01"; [until] is the day after its last. */
        val start: String,
        val until: String,
        /** Null when the mailbox wasn't read, which is not the same as none. */
        val mail: Int? = null,
        val created: Int,
        val done: Int,
        val clients: Int,
    ) {
        val date: LocalDate? get() = runCatching { LocalDate.parse(start) }.getOrNull()
    }

    val hasMail: Boolean get() = months.any { it.mail != null }

    /** Months before the first recorded task are unknown, not zero, so they aren't drawn. */
    val recorded: List<Month> get() = months.dropWhile { it.created + it.done == 0 }

    /** The last two whole months, when both were recorded. */
    val comparison: Pair<Month, Month>?
        get() {
            val whole = recorded.filter { it.start.endsWith("-01") && it.until.endsWith("-01") && it.until <= through }
            return if (whole.size < 2) null else whole[whole.size - 2] to whole.last()
        }
}

/** One passage an answer rests on. */
@Serializable(with = AtlasEvidenceReader::class)
data class AtlasEvidence(val type: String, val date: Instant?, val title: String, val text: String) {
    val typeLabel: String
        get() = when (type) {
            "meeting" -> "Call"
            "wiki", "page" -> "Wiki"
            else -> type.replaceFirstChar(Char::uppercase)
        }
}

/** A passage with no readable date is still worth showing. */
internal object AtlasEvidenceReader : ObjectReader<AtlasEvidence>("AtlasEvidence", {
    AtlasEvidence(required("type"), moment("date"), required("title"), required("text"))
})

/** A client's Drive folder, read with the person's own Google sign-in. */
@Serializable
data class AtlasFolder(val limited: Boolean = false, val items: List<Item>) {
    /** [id] is set for a folder, which can be opened. */
    @Serializable
    data class Item(val name: String, val id: String? = null, val kind: String)
}

/** Every answer the route gives, told apart by `state`. */
@Serializable(with = AtlasReplyReader::class)
sealed interface AtlasReply {
    data class Directory(val directory: AtlasDirectory) : AtlasReply
    data class Folder(val folder: AtlasFolder) : AtlasReply
    /** The Mac is working on it: ask for `result` with the id until it's ready. */
    data class Waiting(val id: String?) : AtlasReply
    data class Year(val year: AtlasYear) : AtlasReply
    data class Evidence(val passages: List<AtlasEvidence>) : AtlasReply
    data object Unavailable : AtlasReply
}

internal object AtlasReplyReader : ObjectReader<AtlasReply>("AtlasReply", {
    when (required<String>("state")) {
        "directory" -> AtlasReply.Directory(json.decodeFromJsonElement(AtlasDirectory.serializer(), fields))
        "folder" -> AtlasReply.Folder(json.decodeFromJsonElement(AtlasFolder.serializer(), fields))
        "waiting" -> AtlasReply.Waiting(optional("id"))
        "ready" -> optional<AtlasYear>("year")?.let { AtlasReply.Year(it) } ?: AtlasReply.Evidence(required("sources"))
        else -> AtlasReply.Unavailable
    }
})

object AtlasApi {
    const val AWAY = "Atlas is offline. It answers when the Work Mac is awake and connected."

    // The route refuses a body with a field it doesn't expect, so each action sends exactly its own.
    private fun atlas(vararg body: Pair<String, String>): Endpoint<AtlasReply> = send(HttpMethod.POST, "api/v1/atlas", mapOf(*body))

    fun directory(): Endpoint<AtlasReply> = send(HttpMethod.POST, "api/v1/atlas", mapOf("action" to "directory"), keptAs = "atlas/directory")
    /** Twelve months from the Mac, with its email counts. */
    fun year() = atlas("action" to "year")
    /** Twelve months of tasks from Foundry alone, for when the Mac is away. */
    fun flow() = atlas("action" to "flow")
    fun ask(clientSlug: String, question: String) = atlas("action" to "ask", "client" to clientSlug, "question" to question)
    fun result(id: String) = atlas("action" to "result", "id" to id)
    fun cancel(id: String) = atlas("action" to "cancel", "id" to id)
    /** An empty folder id is the client's own folder. */
    fun folder(clientSlug: String, folder: String = "") = atlas("action" to "folder", "client" to clientSlug, "folder" to folder)

    /** Foundry takes 3 to 400 characters. */
    fun canAsk(question: String): Boolean = question.trim().length in 3..400
}

/**
 * Asks Atlas and waits for the Mac to finish, as the web does: a look every couple of seconds for up
 * to a minute and three quarters. Giving up tells Foundry to drop the question.
 */
suspend fun ApiClient.atlas(endpoint: Endpoint<AtlasReply>, every: Duration = 2200.milliseconds, atMost: Duration = 105.seconds): AtlasReply {
    // Stopping has to wait to hear the question's id, or Foundry keeps it and answers nothing else until it runs out.
    val first = withContext(NonCancellable) { sendToAtlas(endpoint) }
    if (first !is AtlasReply.Waiting) return first
    val id = first.id ?: throw ApiError.Server("Atlas couldn\u2019t answer that. Try again shortly.")
    var isDone = false
    try {
        val began = TimeSource.Monotonic.markNow()
        while (began.elapsedNow() < atMost) {
            delay(every)
            val reply = sendToAtlas(AtlasApi.result(id))
            if (reply !is AtlasReply.Waiting) { isDone = true; return reply }
        }
        throw ApiError.Transport("Atlas took too long. Try again.")
    } finally {
        // Not in this scope: it may be cancelled, and the request must still go.
        if (!isDone) CoroutineScope(Dispatchers.IO).launch { try { send(AtlasApi.cancel(id)) } catch (_: ApiError) { } }
    }
}

/** The route says little about a refusal on purpose, so the words are written here. */
private suspend fun ApiClient.sendToAtlas(endpoint: Endpoint<AtlasReply>): AtlasReply = try {
    send(endpoint)
} catch (error: ApiError) {
    throw when (error) {
        is ApiError.Server -> if (error.text == "offline") ApiError.Server(AtlasApi.AWAY) else error
        is ApiError.Rejected -> ApiError.Rejected("Atlas is still on your last question. Try again shortly.")
        else -> error
    }
}
