package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.NullsLeftOut
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.lenient
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The person's own Google Calendar: `GET /api/backstage/calendar/events`. */
@Serializable
data class Agenda(
    /** False when Google isn't connected (or has expired) for this person; [reason] says what to do. */
    val connected: Boolean,
    val reason: String? = null,
    val events: List<AgendaEvent>,
)

@OptIn(ExperimentalSerializationApi::class)
@KeepGeneratedSerializer
@Serializable(with = AgendaEventReader::class)
data class AgendaEvent(
    val id: String,
    val title: String,
    val start: Timestamp,
    /** When it ends. For an all-day event this is the first moment after it, as Google sends it. */
    val end: Timestamp,
    val allDay: Boolean,
    val location: String? = null,
    val meetLink: String? = null,
    val htmlLink: String? = null,
    /** How many other people are invited. */
    val attendees: Int = 0,
) {
    /** Whether any of it falls on that day. */
    fun isOn(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val from = day.atStartOfDay(zone).toInstant()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant()
        return start < to && (end > from || (start == end && start >= from))
    }

    fun isOver(now: Instant = Instant.now()): Boolean = end <= now
    fun isNow(now: Instant = Instant.now()): Boolean = !allDay && start <= now && now < end

    /** The call to join: a Meet link, or a link in the location (Zoom and Teams put theirs there). */
    val joinUrl: String? get() =
        meetLink?.takeIf { it.startsWith("https://") } ?: location?.let { link.find(it)?.value }

    /** Where it is, when that's a place rather than a call's address. */
    val place: String? get() = location?.takeIf { "https://" !in it }

    companion object { private val link = Regex("https://[^\\s,;>]+") }
}

@OptIn(ExperimentalSerializationApi::class)
internal object AgendaEventReader : NullsLeftOut<AgendaEvent>(AgendaEvent.generatedSerializer()) {
    /**
     * An all-day event is a calendar day ("2026-12-25"), not a moment: Christmas Day is the 25th
     * wherever the phone is, so it's read in the phone's own time zone.
     */
    override fun transformDeserialize(element: JsonElement): JsonElement {
        val json = super.transformDeserialize(element)
        if (json !is JsonObject || json.lenient<Boolean>("allDay") != true) return json
        return JsonObject(json + listOf("start", "end").mapNotNull { key ->
            val day = json.lenient<String>(key)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null
            key to JsonPrimitive(day.atStartOfDay(ZoneId.systemDefault()).toInstant().toString())
        })
    }
}

object AgendaApi {
    /** At most 62 days in one request. */
    fun events(from: Instant, to: Instant): Endpoint<Agenda> = get(
        "api/backstage/calendar/events",
        "from" to from.truncatedTo(ChronoUnit.SECONDS).toString(), "to" to to.truncatedTo(ChronoUnit.SECONDS).toString(),
    )
}
