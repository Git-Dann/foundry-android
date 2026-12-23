package uk.co.gitwork.foundry.core.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

/** A list without the entries that can't be read; empty when the list itself can't be. */
internal class SkippingBadItems<T>(private val item: KSerializer<T>) : KSerializer<List<T>> {
    private val list = ListSerializer(item)
    override val descriptor: SerialDescriptor = list.descriptor
    override fun serialize(encoder: Encoder, value: List<T>) = list.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): List<T> {
        val items = (decoder as JsonDecoder).decodeJsonElement() as? JsonArray ?: return emptyList()
        return items.mapNotNull { runCatching { FoundryJson.decodeFromJsonElement(item, it) }.getOrNull() }
    }
}

/** For a type whose fields fall back to a default when the server sends null as well as nothing. */
internal abstract class NullsLeftOut<T : Any>(generated: KSerializer<T>) : JsonTransformingSerializer<T>(generated) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        if (element is JsonObject) JsonObject(element.filterValues { it !is JsonNull }) else element
}

/** A type read from its JSON object by hand. The app only ever receives these. */
internal abstract class JsonObjectReader<T : Any>(name: String) : KSerializer<T> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor(name)
    abstract fun read(json: JsonObject): T
    override fun deserialize(decoder: Decoder): T = read((decoder as JsonDecoder).decodeJsonElement().jsonObject)
    override fun serialize(encoder: Encoder, value: T): Unit = throw SerializationException("${descriptor.serialName} is only received.")
}

/** A field that must be there. */
internal inline fun <reified T> JsonObject.required(key: String): T =
    FoundryJson.decodeFromJsonElement(this[key] ?: throw SerializationException("Missing $key"))

/** A field that may be missing or null, but must read when it's there. */
internal inline fun <reified T : Any> JsonObject.optional(key: String): T? =
    this[key]?.takeIf { it !is JsonNull }?.let { FoundryJson.decodeFromJsonElement<T>(it) }

/** A field whose value is dropped when it can't be read. */
internal inline fun <reified T : Any> JsonObject.lenient(key: String): T? = runCatching { optional<T>(key) }.getOrNull()
