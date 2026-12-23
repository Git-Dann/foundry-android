package uk.co.gitwork.foundry.core.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.serializer
import java.time.Instant

/**
 * Reads an object field by field, so one the server renames or changes blanks itself and not the
 * whole answer.
 */
internal class LenientReader(val json: Json, val fields: JsonObject) {
    /** The value, or null when it's missing, null or not the expected shape. */
    inline fun <reified T : Any> optional(key: String): T? = fields[key]?.let { json.readOrNull(serializer<T>(), it) }

    /** [optional], for a date. */
    fun moment(key: String): Instant? = fields[key]?.let { json.readOrNull(TimestampSerializer, it) }

    /** The list, without the entries that can't be read; empty when the list itself can't be. */
    inline fun <reified T : Any> list(key: String): List<T> = json.readList(serializer<T>(), fields[key])

    /** A field the record is no use without. */
    inline fun <reified T : Any> required(key: String): T =
        optional<T>(key) ?: throw SerializationException("Missing $key, or not the expected shape")

    /** There, and not null, whatever shape it is. */
    fun has(key: String): Boolean = fields[key].let { it != null && it !is JsonNull }
}

internal fun <T : Any> Json.readOrNull(serializer: KSerializer<T>, element: JsonElement): T? {
    val kind = serializer.descriptor.kind
    if (kind is PrimitiveKind || kind == SerialKind.ENUM) {
        // Asked for text or a number and handed an object, kotlinx fails with an index error rather
        // than a decoding one. It also reads "3" as a number, which would hide a changed field.
        if (element !is JsonPrimitive || element.isString != (kind == PrimitiveKind.STRING || kind == SerialKind.ENUM)) return null
    }
    // A decoding failure is always an IllegalArgumentException (SerializationException is one).
    return if (element is JsonNull) null
    else try { decodeFromJsonElement(serializer, element) } catch (_: IllegalArgumentException) { null }
}

internal fun <T : Any> Json.readList(serializer: KSerializer<T>, element: JsonElement?): List<T> =
    (element as? JsonArray)?.mapNotNull { readOrNull(serializer, it) }.orEmpty()

/** For a record the app only receives, read by hand from its JSON. */
internal abstract class ElementReader<T>(name: String, private val read: (Json, JsonElement) -> T) : KSerializer<T> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("uk.co.gitwork.foundry.$name")

    override fun deserialize(decoder: Decoder): T {
        val input = decoder as? JsonDecoder ?: throw SerializationException("${descriptor.serialName} is only read from JSON")
        return read(input.json, input.decodeJsonElement())
    }

    override fun serialize(encoder: Encoder, value: T): Unit = throw SerializationException("${descriptor.serialName} is never sent")
}

/** The same, for an object. */
internal abstract class ObjectReader<T>(name: String, read: LenientReader.() -> T) : ElementReader<T>(name, { json, element ->
    LenientReader(json, element as? JsonObject ?: throw SerializationException("$name isn't an object")).read()
})
