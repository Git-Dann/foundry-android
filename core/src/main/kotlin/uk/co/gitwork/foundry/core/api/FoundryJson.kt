package uk.co.gitwork.foundry.core.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The one Json for Foundry.
 *
 * Unknown keys are ignored so the web can add fields. A missing nullable field reads as null, and a
 * null is left out when sending. Where the server treats `null` as "clear this", build the body as a
 * `JsonObject` with `JsonNull`, which is always written.
 */
val FoundryJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

/** A moment from the server. Milliseconds always; a bare day ("2026-12-22") is midnight UTC. */
typealias Timestamp = @Serializable(with = TimestampSerializer::class) Instant

object TimestampSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("FoundryTimestamp", PrimitiveKind.STRING)
    private val format = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(format.format(value))

    override fun deserialize(decoder: Decoder): Instant {
        val text = decoder.decodeString()
        return parse(text) ?: throw SerializationException("Not an ISO 8601 date: $text")
    }

    fun parse(text: String): Instant? =
        runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
            ?: text.takeIf { it.length == 10 }?.let { day ->
                runCatching { LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant() }.getOrNull()
            }
}
