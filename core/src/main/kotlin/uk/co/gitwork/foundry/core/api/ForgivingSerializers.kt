package uk.co.gitwork.foundry.core.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonTransformingSerializer

/** An enum named as the server names it, where a word newer than this app reads as [fallback]. */
internal abstract class ForgivingEnumSerializer<E : Enum<E>>(name: String, private val entries: List<E>, private val fallback: E) : KSerializer<E> {
    override val descriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: E) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): E {
        val word = decoder.decodeString()
        return entries.firstOrNull { it.name == word } ?: fallback
    }
}

/** A list where `null` reads as empty. Give the property a default for when it's missing altogether. */
internal abstract class NullAsEmptyListSerializer<T : Any>(item: KSerializer<T>) : JsonTransformingSerializer<List<T>>(ListSerializer(item)) {
    override fun transformDeserialize(element: JsonElement): JsonElement = if (element is JsonNull) JsonArray(emptyList()) else element
}

/** A list that leaves out an item it can't read, rather than failing whole. */
internal abstract class SkippingListSerializer<T : Any>(private val item: KSerializer<T>) : JsonTransformingSerializer<List<T>>(ListSerializer(item)) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonArray) JsonArray(element.filter { FoundryJson.readOrNull(item, it) != null }) else element
}

/** Null when it isn't what [item] reads. */
internal fun <T : Any> Json.readOrNull(item: KSerializer<T>, element: JsonElement): T? = try {
    decodeFromJsonElement(item, element)
} catch (_: IllegalArgumentException) { // SerializationException is one of these
    null
}
