package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson

/** An answer from the server, read as the app reads it. */
inline fun <reified T> read(json: String): T = FoundryJson.decodeFromString(json)

/** What an endpoint sends. */
val Endpoint<*>.sent: JsonObject get() = FoundryJson.parseToJsonElement(body!!.decodeToString()).jsonObject

fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content
