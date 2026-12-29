package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.JsonObjectReader
import uk.co.gitwork.foundry.core.api.NullsLeftOut
import uk.co.gitwork.foundry.core.api.ObjectReader
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.required
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.urlPathEncoded
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Needs you: the ranked inbox of things waiting on the person (`GET /api/hq/needs-you`).
 *
 * The server ranks the items; the app keeps its order. Snoozed and dismissed items come back too,
 * with `hold` set: the inbox shows [open] items, and the rest only when asked.
 */
@Serializable(with = NeedsYouReader::class)
data class NeedsYou(
    val items: List<NeedsYouItem>,
    /**
     * Sources that were read. A source in [failed] wasn't, so the app never says "all clear" while
     * one of them is missing.
     */
    val checked: List<String>,
    val failed: List<String>,
    val readAt: Timestamp,
) {
    val open: List<NeedsYouItem> get() = items.filter { it.isOpen }
    val snoozed: List<NeedsYouItem> get() = items.filter { it.hold?.state == NeedsYouItem.Hold.State.SNOOZED }

    /** Every source was read and nothing is open. */
    val isAllClear: Boolean get() = failed.isEmpty() && open.isEmpty()
}

/** One item this version can't read is left out, and said so; it never costs the person the inbox. */
internal object NeedsYouReader : ObjectReader<NeedsYou>("NeedsYou", {
    val sent = required<JsonArray>("items")
    val items = list<NeedsYouItem>("items")
    val failed = list<String>("failed")
    NeedsYou(items, list("checked"), if (items.size < sent.size) failed + "some items" else failed, moment("readAt") ?: Instant.now())
})

@OptIn(ExperimentalSerializationApi::class)
@KeepGeneratedSerializer
@Serializable(with = NeedsYouItemReader::class)
data class NeedsYouItem(
    /** "<source>:<subject>", stable. The key a snooze or dismissal is stored under. */
    val id: String,
    /** monitors, foreman, commitments, care, requests, docs, pulse, dispatch, slack or leads. */
    val source: String,
    val severity: Severity,
    val title: String,
    val detail: String = "",
    /** The plain-words rule that put it here. */
    val why: String = "",
    val clientName: String? = null,
    /** A web path ("/app/monitors"), or for Slack an absolute permalink. */
    val href: String = "/app",
    /** The link's verb: Open, Review, Reply, Triage, Follow up. */
    val action: String = "Open",
    val since: Timestamp? = null,
    /** Sent back with a hold: a hold lasts only while the item stays the same. */
    val fingerprint: String = "",
    @Serializable(with = NeedsYouActionsReader::class) val actions: List<NeedsYouAction> = emptyList(),
    val hold: Hold? = null,
) {
    /** Most urgent first. An unknown severity reads as the quietest one, not a decoding failure. */
    @Serializable(with = NeedsYouSeveritySerializer::class)
    enum class Severity { CRITICAL, WARN, INFO }

    @Serializable
    data class Hold(val state: State, val until: Timestamp? = null) {
        @Serializable
        enum class State {
            @SerialName("snoozed") SNOOZED,
            @SerialName("dismissed") DISMISSED,
        }
    }

    /** The screen in the app the link leads to; null when only the web has it. */
    val nativeRoute: NotificationRoute? get() = NotificationRoute.of(href)?.takeIf { it.isNative }

    val isOpen: Boolean get() = hold == null

    /** A critical item can't be held (`canHold`, web `lib/needs-you.ts`). */
    val canHold: Boolean get() = severity != Severity.CRITICAL

    /** Foreman and Commitments items have their own Dismiss, so the generic one is left off. */
    val canDismiss: Boolean get() = canHold && source != "foreman" && source != "commitments"

    /** The action that goes on the swipe and first in the menus. */
    val primaryAction: NeedsYouAction? get() = actions.firstOrNull { it.isPrimary } ?: actions.firstOrNull()
}

@OptIn(ExperimentalSerializationApi::class)
internal object NeedsYouItemReader : NullsLeftOut<NeedsYouItem>(NeedsYouItem.generatedSerializer())

internal object NeedsYouSeveritySerializer : KSerializer<NeedsYouItem.Severity> {
    override val descriptor = PrimitiveSerialDescriptor("NeedsYouSeverity", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: NeedsYouItem.Severity) = encoder.encodeString(value.name.lowercase())
    override fun deserialize(decoder: Decoder): NeedsYouItem.Severity {
        val text = decoder.decodeString()
        return NeedsYouItem.Severity.entries.firstOrNull { it.name.lowercase() == text } ?: NeedsYouItem.Severity.INFO
    }
}

/** An action the app doesn't know is skipped, not a reason to lose the whole inbox. */
internal object NeedsYouActionsReader : JsonTransformingSerializer<List<NeedsYouAction>>(ListSerializer(NeedsYouActionReader)) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonArray) JsonArray(element.filter { it !is JsonObject || NeedsYouActionReader.knows(it) }) else element
}

/** Something the person can do to an item from the inbox. Each one calls its source's own route. */
@Serializable(with = NeedsYouActionReader::class)
sealed interface NeedsYouAction {
    data class Acknowledge(val clientSlug: String, val incidentId: String) : NeedsYouAction
    data class PostUpdate(val clientSlug: String, val incidentId: String) : NeedsYouAction
    data class ForemanDismiss(val findingKey: String) : NeedsYouAction
    data class ForemanMute(val findingKey: String) : NeedsYouAction
    data class AcceptCommitment(val commitmentId: String) : NeedsYouAction
    data class DismissCommitment(val commitmentId: String) : NeedsYouAction
    data class CreateTask(val clientSlug: String, val requestId: String) : NeedsYouAction
    data class MarkDealtWith(val clientSlug: String, val requestId: String) : NeedsYouAction

    /** Named for what it does, as a button is. */
    val title: String get() = when (this) {
        is Acknowledge -> "Acknowledge"
        is PostUpdate -> "Post update"
        is ForemanDismiss, is DismissCommitment -> "Dismiss"
        is ForemanMute -> "Mute"
        is AcceptCommitment -> "Add to My work"
        is CreateTask -> "Create task"
        is MarkDealtWith -> "Mark dealt with"
    }

    /** Takes the item off the list in a way that can't be taken back from here. */
    val isDismissal: Boolean get() = this is ForemanDismiss || this is ForemanMute || this is DismissCommitment

    /** Done in one tap from a swipe. Posting an update needs words, so it opens the item instead. */
    val isPrimary: Boolean get() = this is Acknowledge || this is AcceptCommitment || this is CreateTask || this is MarkDealtWith

    /** Whether a swipe can run it: everything but an update, which needs a message. */
    val runsInOneTap: Boolean get() = this !is PostUpdate
}

internal object NeedsYouActionReader : JsonObjectReader<NeedsYouAction>("NeedsYouAction") {
    private val kinds: Map<String, (JsonObject) -> NeedsYouAction> = mapOf(
        "acknowledge" to { NeedsYouAction.Acknowledge(it.required("clientSlug"), it.required("incidentId")) },
        "post-update" to { NeedsYouAction.PostUpdate(it.required("clientSlug"), it.required("incidentId")) },
        "foreman-dismiss" to { NeedsYouAction.ForemanDismiss(it.required("findingKey")) },
        "foreman-mute" to { NeedsYouAction.ForemanMute(it.required("findingKey")) },
        "accept-commitment" to { NeedsYouAction.AcceptCommitment(it.required("commitmentId")) },
        "dismiss-commitment" to { NeedsYouAction.DismissCommitment(it.required("commitmentId")) },
        "create-task" to { NeedsYouAction.CreateTask(it.required("clientSlug"), it.required("requestId")) },
        "mark-dealt-with" to { NeedsYouAction.MarkDealtWith(it.required("clientSlug"), it.required("requestId")) },
    )

    fun knows(json: JsonObject): Boolean = json.required<String>("kind") in kinds
    override fun read(json: JsonObject): NeedsYouAction = kinds.getValue(json.required("kind"))(json)
}

sealed interface NeedsYouHold {
    data class Snooze(val until: Instant) : NeedsYouHold
    data object Dismiss : NeedsYouHold
    data object Clear : NeedsYouHold
}

/** The web's three snooze choices (`lib/needs-you.ts`), worked out in the person's own time zone. */
enum class SnoozePreset(val title: String) {
    THREE_HOURS("For 3 hours"),
    TOMORROW_MORNING("Until tomorrow"),
    NEXT_WEEK("Until next week");

    /** 3 hours from now; 8am tomorrow; 8am next Monday (a week on Monday when it's Monday). */
    fun until(now: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant {
        val today = now.atZone(zone).toLocalDate()
        return when (this) {
            THREE_HOURS -> now + Duration.ofHours(3)
            TOMORROW_MORNING -> today.plusDays(1).atTime(8, 0).atZone(zone).toInstant()
            NEXT_WEEK -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).atTime(8, 0).atZone(zone).toInstant()
        }
    }
}

@Serializable
data class NeedsYouHoldResult(val itemKey: String, val state: String? = null, val until: Timestamp? = null)

/** What to say in an incident's update. */
data class NeedsYouUpdate(val status: String, val message: String, val isPublic: Boolean)

object NeedsYouApi {
    fun inbox(): Endpoint<NeedsYou> = get("api/hq/needs-you")

    /** `POST /api/hq/needs-you/state`. There's no PATCH. */
    fun hold(hold: NeedsYouHold, item: NeedsYouItem): Endpoint<NeedsYouHoldResult> = send(
        HttpMethod.POST, "api/hq/needs-you/state",
        when (hold) {
            is NeedsYouHold.Snooze -> HoldBody("snooze", item.id, item.fingerprint, hold.until)
            NeedsYouHold.Dismiss -> HoldBody("dismiss", item.id, item.fingerprint)
            NeedsYouHold.Clear -> HoldBody("clear", item.id)
        },
    )

    /**
     * Runs an inbox action through its source's own route, as the web does
     * (`hooks/use-needs-you.ts`). Posting an update needs its words: null without them.
     */
    fun run(action: NeedsYouAction, update: NeedsYouUpdate? = null): Endpoint<Empty>? = when (action) {
        is NeedsYouAction.Acknowledge -> send(HttpMethod.POST, incident(action.clientSlug, action.incidentId), mapOf("action" to "acknowledge"))
        is NeedsYouAction.PostUpdate -> update?.let {
            val body = buildJsonObject {
                put("action", "update")
                put("status", it.status)
                put("message", it.message)
                put("isPublic", it.isPublic)
            }
            send(HttpMethod.POST, incident(action.clientSlug, action.incidentId), body)
        }
        is NeedsYouAction.ForemanDismiss -> foreman(action.findingKey, "dismiss")
        is NeedsYouAction.ForemanMute -> foreman(action.findingKey, "mute")
        is NeedsYouAction.AcceptCommitment ->
            send(HttpMethod.POST, "api/my-work/items/from-commitment", mapOf("commitmentId" to action.commitmentId))
        is NeedsYouAction.DismissCommitment ->
            send(HttpMethod.PATCH, "api/backstage/commitments/${action.commitmentId.urlPathEncoded}", mapOf("state" to "dismissed"))
        is NeedsYouAction.CreateTask ->
            send(HttpMethod.POST, intakeItem(action.clientSlug, action.requestId) + "/promote", emptyMap<String, String>())
        is NeedsYouAction.MarkDealtWith ->
            send(HttpMethod.PATCH, intakeItem(action.clientSlug, action.requestId), mapOf("status" to "CLOSED"))
    }

    private fun incident(slug: String, id: String) = "api/clients/${slug.urlPathEncoded}/wiki/monitors/incidents/${id.urlPathEncoded}"
    private fun intakeItem(slug: String, id: String) = "api/clients/${slug.urlPathEncoded}/wiki/intake-items/${id.urlPathEncoded}"
    private fun foreman(key: String, action: String): Endpoint<Empty> =
        send(HttpMethod.POST, "api/foreman/findings", ForemanBody(listOf(key), action))

    // The schema is strict: a key that isn't for this action is a 400, and nulls are left out.
    @Serializable
    private data class HoldBody(val action: String, val itemKey: String, val fingerprint: String? = null, val until: Timestamp? = null)

    @Serializable
    private data class ForemanBody(val findingKeys: List<String>, val action: String)
}
