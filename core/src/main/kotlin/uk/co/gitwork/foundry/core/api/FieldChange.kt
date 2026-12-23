package uk.co.gitwork.foundry.core.api

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder

/**
 * A field that can be cleared, in a change sent to the server. No `FieldChange` at all leaves the
 * field as it is; one holding null clears it.
 */
data class FieldChange<out T : Any>(val value: T?) {
    companion object { val clear: FieldChange<Nothing> = FieldChange(null) }
}

/** Writes nothing for a field that isn't changing, and an explicit null for one being cleared. */
fun <T : Any> JsonObjectBuilder.putChange(key: String, change: FieldChange<T>?, json: (T) -> JsonElement) {
    if (change != null) put(key, change.value?.let(json) ?: JsonNull)
}
