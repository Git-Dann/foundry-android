package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.JsonObjectReader
import uk.co.gitwork.foundry.core.api.ObjectReader
import uk.co.gitwork.foundry.core.api.SkippingBadItems
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.lenient
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.required
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.urlPathEncoded

/**
 * `GET /api/clients/{slug}/wiki/board`: the client's Plan, read as the web's Timeline reads it:
 * releases, each with the cards going into it (`WikiBoardSection`).
 */
@Serializable
data class WikiPlan(
    @Serializable(with = SkippingBadItems::class) val lanes: List<Lane> = emptyList(),
    @Serializable(with = SkippingBadItems::class) val releases: List<Release> = emptyList(),
    @Serializable(with = SkippingBadItems::class) val keyDates: List<KeyDate> = emptyList(),
) {
    @Serializable(with = WikiPlanLaneReader::class)
    data class Lane(
        /** A status, or the id of one of the client's own columns. */
        val key: String,
        val label: String,
        val stage: TaskStatus,
        /** The client's own column, when this is one. */
        val columnId: String? = null,
        /** New cards can start here: the early lanes only. */
        val canAdd: Boolean = false,
        val groups: List<Group> = emptyList(),
    ) {
        val cards: List<Card> get() = groups.flatMap { it.cards }
    }

    @Serializable
    data class Group(@Serializable(with = SkippingBadItems::class) val cards: List<Card> = emptyList())

    @Serializable
    data class Release(
        val id: String,
        val label: String,
        /** The version it's shown as, and its own name. */
        val version: String? = null,
        val name: String? = null,
        val startDate: Timestamp? = null,
        val endDate: Timestamp? = null,
        /** Hidden from the client's Timeline. */
        val hidden: Boolean? = null,
        /**
         * Every product card in it and how many are done, counted before the Done column is cut to
         * its newest 50.
         */
        val cards: Int? = null,
        val done: Int? = null,
    )

    /** Only its id and title are needed: a detail that changes shape loses that detail, not the card. */
    @Serializable(with = WikiPlanCardReader::class)
    data class Card(
        val id: String,
        val title: String,
        /** feature, subitem, bug or feedback; null for a plain task. */
        val itemType: String? = null,
        val priority: String? = null,
        val status: TaskStatus,
        val release: ReleaseRef? = null,
        val orderKey: Double? = null,
        val dueDate: String? = null,
        /** First names and initials. */
        val people: List<String>? = null,
        val description: String? = null,
        // What the client's own card shows. The team opens the task itself instead.
        /** approved, go_ahead or changes_requested, from the latest answer. */
        val signOff: String? = null,
        val feedbackCount: Int? = null,
        val acceptanceCriteria: String? = null,
        val subtasks: List<Subtask> = emptyList(),
        /** Ids of its pictures, oldest first. */
        val images: List<String> = emptyList(),
        /** How far the work under it has got. */
        val progress: Progress? = null,
        /** One of the client's product cards, not one of the team's own dev tasks. */
        val isCard: Boolean? = null,
        val addedByClient: Boolean? = null,
        /** Off the Timeline. */
        val hidden: Boolean? = null,
        val laneKey: String? = null,
    ) {
        @Serializable data class ReleaseRef(val id: String, val label: String? = null)
        @Serializable data class Subtask(val title: String, val done: Boolean, val id: String? = null)

        /** The dev tasks linked to it. */
        @Serializable data class Progress(val linked: Int, val done: Int)

        /** "YYYY-MM-DD", as the board means it: a day, not a moment. */
        val dueDay: String? get() = dueDate?.take(10)

        /**
         * `clientMayActOn`: their product cards and what they added. The team's own dev tasks, when
         * shown, are only a title.
         */
        val isClients: Boolean get() = isCard == true || addedByClient == true
        val signedOff: WikiSignOff? get() = WikiSignOff.of(signOff)

        /** Approve for work that's ready to look at, Go ahead for work not started or under way. */
        val yes: WikiSignOff get() = if (status == TaskStatus.IN_REVIEW || status == TaskStatus.DONE) WikiSignOff.APPROVED else WikiSignOff.GO_AHEAD

        /** Ready to look at, and not answered since. */
        val waitsOnClient: Boolean
            get() = isClients && status == TaskStatus.IN_REVIEW && signedOff != WikiSignOff.APPROVED && signedOff != WikiSignOff.CHANGES
    }

    @Serializable
    data class KeyDate(val id: String, val title: String, val date: Timestamp, val note: String? = null)

    /** A release and its cards, or the cards in no release ([release] null). */
    data class Stage(val release: Release?, val cards: List<Card>) {
        val id: String get() = release?.id ?: "none"
        val total: Int get() = maxOf(release?.cards ?: 0, cards.size)

        /** Of [total]. The server's count covers product cards; the loaded cards cover the rest. */
        val done: Int get() {
            val loaded = cards.count { it.status == TaskStatus.DONE }
            return if ((release?.cards ?: 0) > cards.size) maxOf(release?.done ?: 0, loaded) else loaded
        }
        val isDone: Boolean get() = total > 0 && done >= total
    }

    /**
     * Releases in the server's order, then what has no release. Cards still to do come first, the
     * furthest along at the top. An empty release shows only while it has dates.
     */
    val stages: List<Stage> get() {
        val cards = lanes.flatMap { it.groups }.flatMap { it.cards }.sortedBy { order.indexOf(it.status) }
        val known = releases.map { it.id }.toSet()
        val inRelease = releases.mapNotNull { release ->
            val own = cards.filter { it.release?.id == release.id }
            if (own.isEmpty() && release.startDate == null && release.endDate == null) null else Stage(release, own)
        }
        val loose = cards.filter { it.release == null || it.release.id !in known }
        return if (loose.isEmpty()) inRelease else inRelease + Stage(null, loose)
    }

    /** The Plan with one card's status changed where it stands; the same Plan when it isn't here. */
    fun withStatus(status: TaskStatus, cardId: String): WikiPlan = copy(
        lanes = lanes.map { lane ->
            lane.copy(groups = lane.groups.map { group ->
                Group(group.cards.map { if (it.id == cardId) it.copy(status = status) else it })
            })
        },
    )

    /** Every card, column by column. */
    val cards: List<Card> get() = lanes.flatMap { it.cards }
    fun card(id: String): Card? = cards.firstOrNull { it.id == id }

    /** The column a card is in. */
    fun laneOf(id: String): Lane? = lanes.firstOrNull { lane -> lane.cards.any { it.id == id } }

    /**
     * The Plan with a card where it now belongs: in its column, by its order. Used for a move before
     * the server has answered, and for the server's own copy once it has.
     */
    fun placing(card: Card, laneKey: String): WikiPlan = without(card.id).let { plan ->
        plan.copy(lanes = plan.lanes.map { lane ->
            if (lane.key != laneKey) return@map lane
            val placed = card.copy(laneKey = laneKey, status = lane.stage)
            val group = lane.groups.indexOfFirst { it.cards.isNotEmpty() && it.cards[0].release?.id == card.release?.id }
            if (group < 0) return@map lane.copy(groups = lane.groups + Group(listOf(placed)))
            lane.copy(groups = lane.groups.mapIndexed { at, own ->
                if (at != group) return@mapIndexed own
                val before = own.cards.indexOfFirst { (it.orderKey ?: 0.0) > (card.orderKey ?: Double.MAX_VALUE) }
                Group(own.cards.toMutableList().apply { add(if (before < 0) size else before, placed) })
            })
        })
    }

    fun without(cardId: String): WikiPlan =
        copy(lanes = lanes.map { lane -> lane.copy(groups = lane.groups.map { group -> Group(group.cards.filter { it.id != cardId }) }) })

    /** The order key that puts a card just before [next] in a column (at its end when null). */
    fun orderKey(laneKey: String, next: String?, moving: String): Double {
        val cards = lanes.firstOrNull { it.key == laneKey }?.cards.orEmpty().filter { it.id != moving }.sortedBy { it.orderKey ?: 0.0 }
        val at = cards.indexOfFirst { it.id == next }
        if (at < 0) return (cards.lastOrNull()?.orderKey ?: 0.0) + 1
        val after = cards[at].orderKey ?: 0.0
        return if (at == 0) after - 1 else ((cards[at - 1].orderKey ?: 0.0) + after) / 2
    }

    companion object {
        private val order = listOf(TaskStatus.IN_REVIEW, TaskStatus.DOING, TaskStatus.TODO, TaskStatus.BACKLOG, TaskStatus.DONE)
    }
}

internal object WikiPlanLaneReader : JsonObjectReader<WikiPlan.Lane>("WikiPlan.Lane") {
    private val groups = SkippingBadItems(WikiPlan.Group.serializer())
    override fun read(json: JsonObject): WikiPlan.Lane {
        val key: String = json.required("key")
        return WikiPlan.Lane(
            key = key,
            label = json.lenient("label") ?: key,
            stage = json.lenient("stage") ?: TaskStatus.TODO,
            columnId = json.lenient("columnId"),
            canAdd = json.lenient("canAdd") ?: false,
            groups = json["groups"]?.let { FoundryJson.decodeFromJsonElement(groups, it) }.orEmpty(),
        )
    }
}

internal object WikiPlanCardReader : ObjectReader<WikiPlan.Card>("WikiPlan.Card", {
    WikiPlan.Card(
        id = required("id"),
        title = required("title"),
        itemType = optional("itemType"),
        priority = optional("priority"),
        status = optional("status") ?: TaskStatus.TODO,
        release = optional("release"),
        orderKey = optional("orderKey"),
        dueDate = optional("dueDate"),
        people = optional("people"),
        description = optional("description"),
        signOff = optional("signOff"),
        feedbackCount = optional("feedbackCount"),
        acceptanceCriteria = optional("acceptanceCriteria"),
        subtasks = list("subtasks"),
        images = list("images"),
        progress = optional("progress"),
        isCard = optional("isCard"),
        addedByClient = optional("addedByClient"),
        hidden = optional("hidden"),
        laneKey = optional("laneKey"),
    )
})

/** `POST .../wiki/board/cards`. */
@Serializable
data class WikiCardDraft(
    val title: String = "",
    /** feature, bug or feedback. */
    val itemType: String = "feature",
    /** The lane it starts in: a status, or a column's id. */
    val laneKey: String = "TODO",
    val releaseId: String? = null,
    val priority: String = "MEDIUM",
    val description: String? = null,
)

/**
 * The card as it now is. Null when a client's bug or feedback became a request instead: that's where
 * the team picks those up.
 */
@Serializable
data class WikiCardReply(val card: WikiPlan.Card? = null, val request: Made? = null) {
    @Serializable data class Made(val id: String, val title: String)
}

/** A release as the team edits it: `GET /api/releases?clientId=`. The Plan itself only has its label. */
@Serializable
data class WikiRelease(
    val id: String,
    val version: String,
    val name: String? = null,
    val startDate: Timestamp? = null,
    val endDate: Timestamp? = null,
    val timelineHidden: Boolean? = null,
)

/**
 * What to send for a release. A date left as it was isn't sent, so a phone in another time zone
 * can't move it; one taken away is sent as null.
 */
data class WikiReleaseDraft(
    /** Only for a new one. */
    val clientId: String? = null,
    val version: String,
    val name: String,
    val start: Day,
    val end: Day,
    /** Only an existing release can be hidden. */
    val hidden: Boolean? = null,
) {
    sealed interface Day {
        data object Unchanged : Day
        data object None : Day
        /** "YYYY-MM-DD". */
        data class On(val day: String) : Day
    }

    /** As the client's own route takes it: `hidden`, and no client id (`boardReleaseCreateSchema` is strict). */
    internal fun toBoardJson(): JsonObject = buildJsonObject {
        put("version", version)
        put("name", name)
        putDay("startDate", start)
        putDay("endDate", end)
        hidden?.let { put("hidden", it) }
    }

    fun toJson(): JsonObject = buildJsonObject {
        clientId?.let { put("clientId", it) }
        put("version", version)
        put("name", name)
        putDay("startDate", start)
        putDay("endDate", end)
        hidden?.let { put("timelineHidden", it) }
    }

    private fun JsonObjectBuilder.putDay(key: String, day: Day) {
        when (day) {
            Day.Unchanged -> {}
            Day.None -> put(key, JsonNull)
            is Day.On -> put(key, day.day)
        }
    }
}

object WikiPlanApi {
    fun plan(door: WikiDoor): Endpoint<WikiPlan> = get(door.path("board"))
    fun addCard(door: WikiDoor, draft: WikiCardDraft): Endpoint<WikiCardReply> =
        send(HttpMethod.POST, door.path(door.cards), draft)

    fun releases(clientId: String): Endpoint<List<WikiRelease>> = get("api/releases", "clientId" to clientId)
    fun addRelease(draft: WikiReleaseDraft): Endpoint<WikiRelease> = send(HttpMethod.POST, "api/releases", draft.toJson())
    fun editRelease(id: String, draft: WikiReleaseDraft): Endpoint<WikiRelease> = send(HttpMethod.PATCH, "api/releases/${id.urlPathEncoded}", draft.toJson())
    /** Its cards stay on the board, in no release. */
    fun deleteRelease(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/releases/${id.urlPathEncoded}")
}
