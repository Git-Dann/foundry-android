package uk.co.gitwork.foundry.samples

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

internal const val PORTAL_EMAIL = "ana@tidewater.example"
internal const val PORTAL_TOKEN = "sample-"

/** How many wikis the sample client's email opens, for a test to change. */
@Volatile var portalWikis: Int = 1

/** Only what a single-section link would send, when a test wants one. */
@Volatile var portalSections: List<String>? = null

private val everything = listOf("delivery", "updates", "meetings", "team", "board", "intake", "launchpad", "course-requests", "metrics", "insights", "invoices", "platforms", "monitors", "changelog", "documents", "design-system", "pages", "ia", "runbook", "api-docs")

/** The same sample client as the team sees, as their own public copy: what they may see, and their own cards. */
internal fun portalSamples(request: SampleRequest): String? {
    if (request.path == "api/auth/mobile-password") return """{"error":"Wrong email or password."}"""
    if (request.path == "api/portal/login") return World.clients.sortedByDescending { it.slug == "tidewater" }.take(portalWikis)
        .joinToString(",", """{"wikis":[""", "]}") { """{"clientName":"${it.name}","slug":"${it.slug}","url":"/wiki/${it.slug}/$PORTAL_TOKEN${it.slug}"}""" }
    val parts = request.path.split("/")
    val client = World.client(parts[2].removePrefix(PORTAL_TOKEN)) ?: return null
    val rest = parts.drop(3)
    val cards by lazy { cards(Json.parseToJsonElement(clientPlan())) }
    return when {
        rest.isEmpty() -> publicCopy(client)
        rest == listOf("board") -> clientPlan()
        rest == listOf("invoices") -> invoices()
        rest == listOf("updates") -> updates()
        rest == listOf("course-requests") -> courseRequests()
        rest == listOf("mentionables") -> client.team.joinToString(",", """{"people":[""", "]}") { """{"id":"${it.id}","name":"${it.name}","kind":"TEAM"}""" }
        rest.contains("images") || rest.lastOrNull() == "image" -> if (request.method == "GET") client.logo else "{}"
        rest.lastOrNull() == "feedback" -> if (request.method == "GET") """{"feedback":${if (rest[2] == "t2") thread else "[]"}}"""
            else """{"entry":{"id":"new","kind":"comment","body":"Sent","authorName":"Ana Moreno","side":"client","createdAt":"${at(0)}"}}"""
        rest.size >= 3 && rest[1] == "tasks" -> cards.firstOrNull { (it["id"] as? JsonPrimitive)?.contentOrNull == rest[2] }?.let { """{"card":$it}""" }
        else -> if (request.method == "GET") null else "{}"
    }
}

private fun publicCopy(client: World.Client): String {
    val wiki = Json.parseToJsonElement(wiki(client)).jsonObject
    val shown = JsonArray((portalSections ?: everything).map(::JsonPrimitive))
    val requests = JsonArray((wiki["intakeItems"] as JsonArray) + Json.parseToJsonElement(untouched))
    // As the server does: what's kept to the team never leaves it.
    val pages = (wiki.getValue("freePages").jsonObject["pages"] as JsonArray).filter { (it.jsonObject["teamOnly"] as? JsonPrimitive)?.contentOrNull != "true" }
    val design = JsonObject((wiki["designSystem"] as? JsonObject).orEmpty() + ("logoUrl" to JsonPrimitive(client.logo)))
    return JsonObject(wiki + mapOf(
        "designSystem" to design,
        "visibleSections" to shown, "gitworkSections" to JsonPrimitive(false), "intakeItems" to requests,
        "freePages" to JsonObject(mapOf("enabled" to JsonPrimitive(true), "pages" to JsonArray(pages))),
    )).toString()
}

private val untouched get() = """{"id":"r9","type":"FEEDBACK","title":"A darker map at night","description":"","priority":"LOW","requestedBy":"Ana Moreno",
    "categoryLabel":"Design","stage":"NEW","status":"NEW","createdAt":"${at(0.1)}","updatedAt":"${at(0.1)}","comments":[]}"""

private fun cards(json: JsonElement): List<JsonObject> = when (json) {
    is JsonObject -> if ("itemType" in json) listOf(json) else json.values.flatMap(::cards)
    is JsonArray -> json.flatMap(::cards)
    else -> emptyList()
}

/** The Plan with the client's own cards marked, and one waiting for them. */
private fun clientPlan(): String {
    fun change(json: JsonElement): JsonElement = when (json) {
        is JsonArray -> JsonArray(json.map(::change))
        is JsonObject -> {
            val id = (json["id"] as? JsonPrimitive)?.contentOrNull
            if ("itemType" !in json) JsonObject(json.mapValues { change(it.value) })
            else JsonObject(json + JsonObject(extras[id].orEmpty()) + ("isCard" to JsonPrimitive(id !in setOf("t4", "t6"))))
        }
        else -> json
    }
    return change(Json.parseToJsonElement(plan())).toString()
}

private val extras: Map<String?, Map<String, JsonElement>> by lazy {
    mapOf(
        "t2" to """{"itemType":"bug","description":"Switching from **Explore** to **Trips** and back leaves the map grey until the app restarts.","dueDate":"${at(-6)}","feedbackCount":3,
            "acceptanceCriteria":"- The map redraws every time\n- Nothing is downloaded twice","images":["i1","i2"],"progress":{"linked":3,"done":3},
            "subtasks":[{"title":"Find the cause","done":true},{"title":"Fix it on Android 15 and above","done":true},{"title":"Release notes","done":false}]}""",
        "t3" to """{"description":"Send a trip to someone who doesn’t have the app."}""",
        "t1" to """{"signOff":"go_ahead"}""",
        "t5" to """{"signOff":"approved"}""",
    ).mapValues { Json.parseToJsonElement(it.value).jsonObject }
}

private val thread get() = """[
  {"id":"f1","kind":"comment","body":"It happens on my Pixel every time.","authorName":"Ana Moreno","side":"client","createdAt":"${at(4)}"},
  {"id":"f2","kind":"change","body":"Moved to In review","authorName":"Inês Duarte","side":"team","createdAt":"${at(1)}"},
  {"id":"f3","kind":"comment","body":"Fixed. Could you check it on yours?","authorName":"Inês Duarte","side":"team","createdAt":"${at(0.9)}"}]"""
