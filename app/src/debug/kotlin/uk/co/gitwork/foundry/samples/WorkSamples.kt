package uk.co.gitwork.foundry.samples

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.amara
import uk.co.gitwork.foundry.samples.World.day
import uk.co.gitwork.foundry.samples.World.dayAt
import uk.co.gitwork.foundry.samples.World.ines
import uk.co.gitwork.foundry.samples.World.me
import uk.co.gitwork.foundry.samples.World.priya
import uk.co.gitwork.foundry.samples.World.string
import uk.co.gitwork.foundry.samples.World.tom
import java.io.ByteArrayOutputStream

/**
 * To-dos, tasks and boards. It keeps what's changed, so moving a card or ticking a to-do in a
 * development build lasts until the app is closed; [reset] starts it over.
 */
object WorkSamples {
    /** A business with nothing in it yet, for photographing the empty pages. */
    var isEmpty = false
    private var made = 0
    private var items = linkedMapOf<String, JsonObject>()
    private var lists = linkedMapOf<String, JsonObject>()
    private var tasks = linkedMapOf<String, JsonObject>()
    private var comments = linkedMapOf<String, JsonArray>()

    fun reset(empty: Boolean = false) {
        isEmpty = empty
        items = (if (empty) emptyList() else startItems()).associateByTo(linkedMapOf()) { it.text("id")!! }
        lists = (if (empty) emptyList() else startLists()).associateByTo(linkedMapOf()) { it.text("id")!! }
        tasks = (if (empty) emptyList() else startTasks()).associateByTo(linkedMapOf()) { it.text("id")!! }
        comments = if (empty) linkedMapOf() else linkedMapOf("t1" to parse(startComments).jsonArray)
    }

    fun answer(request: SampleRequest): String? = synchronized(this) { myWork(request) ?: task(request) ?: around(request) }

    private fun myWork(request: SampleRequest): String? {
        request.match("api/my-work")?.let { return """{"items":[${items.values.joinToString()}],"lists":[${lists.values.joinToString()}]}""" }
        request.match("api/my-work/items", "POST")?.let {
            val item = parse("""{"id":"m-new${++made}","status":"TODO","orderKey":$made,"source":"MANUAL","createdAt":"${ago(0.0)}"}""").jsonObject + request.json
            return keep(items, JsonObject(item)).let { """{"item":$it}""" }
        }
        request.match("api/my-work/items/{}", "PATCH")?.let { (id) ->
            val item = JsonObject((items[id] ?: return null) + request.json)
            val finished = JsonObject(item + ("completedAt" to if (item.text("status") == "DONE") JsonPrimitive(ago(0.0)) else JsonNull))
            return """{"item":${keep(items, finished)}}"""
        }
        request.match("api/my-work/items/{}", "DELETE")?.let { (id) -> items.remove(id); return "{}" }
        request.match("api/my-work/lists", "POST")?.let {
            return """{"list":${keep(lists, parse("""{"id":"l-new${++made}","name":${request.json["name"]},"orderKey":$made}""").jsonObject)}}"""
        }
        request.match("api/my-work/lists/{}", "PATCH")?.let { (id) -> return """{"list":${keep(lists, JsonObject(lists[id]!! + request.json))}}""" }
        request.match("api/my-work/lists/{}", "DELETE")?.let { (id) -> lists.remove(id); return "{}" }
        return null
    }

    private fun task(request: SampleRequest): String? {
        request.match("api/tasks")?.let {
            val archived = request.query["archived"] == "true"
            return tasks.values.filter { task ->
                task.text("parentId") == null && (task.text("archivedAt") != null) == archived &&
                    (request.query["clientId"] == null || task["client"]!!.jsonObject.text("id") == request.query["clientId"]) &&
                    (request.query["assigneeId"] != "me" || task["assignees"]!!.jsonArray.any { it.jsonObject.text("id") == "me" })
            }.joinToString(prefix = "[", postfix = "]") { (it - "description" - "acceptanceCriteria" - "blockedReason" - "blockedResponse").let(::JsonObject).toString() }
        }
        request.match("api/tasks", "POST")?.let {
            val sent = request.json
            val client = World.clients.first { it.id == sent.text("clientId") }
            val new = parse("""{"id":"t-new${++made}","client":${client.ref},"title":"","status":"BACKLOG","orderKey":$made,"assignees":[]}""").jsonObject
            return keep(tasks, changed(new, sent)).toString()
        }
        request.match("api/tasks/{}")?.let { (id) ->
            val task = tasks[id] ?: return null
            val subtasks = tasks.values.filter { it.text("parentId") == id }
            val extra = mapOf(
                "comments" to (comments[id] ?: JsonArray(emptyList())), "subtasks" to JsonArray(subtasks),
                "attachments" to parse(if (id == "t1") """[{"id":"p1","mime":"image/png","filename":"Checkout.png"},{"id":"p2","mime":"image/png","filename":"Error.png"}]""" else "[]"),
            )
            return JsonObject(task + extra).toString()
        }
        request.match("api/tasks/{}", "PATCH")?.let { (id) -> return keep(tasks, changed(tasks[id] ?: return null, request.json)).toString() }
        request.match("api/tasks/{}/move", "POST")?.let { (id) -> return keep(tasks, JsonObject((tasks[id] ?: return null) + (request.json - "beforeId"))).toString() }
        request.match("api/tasks/{}", "DELETE")?.let { (id) -> tasks.remove(id); return "{}" }
        request.match("api/tasks/{}/comments", "POST")?.let { (id) ->
            val comment = parse("""{"id":"k-new${++made}","author":${me.ref},"body":${request.json["body"]},"createdAt":"${ago(0.0)}"}""")
            comments[id] = JsonArray(comments[id].orEmpty() + comment)
            return comment.toString()
        }
        request.match("api/tasks/{}/client-feedback")?.let { (id) -> return """{"feedback":${if (id == "t1") feedback else "[]"}}""" }
        request.match("api/tasks/{}/client-feedback", "POST")?.let {
            return """{"entry":{"id":"f-new${++made}","kind":"comment","body":${request.json["body"]},"authorName":"Dana Rowe","side":"team","createdAt":"${ago(0.0)}"}}"""
        }
        request.match("api/tasks/{}/attachments", "POST")?.let { return """{"id":"p${System.nanoTime()}","mime":"image/jpeg","filename":"Photo.jpg"}""" }
        request.match("api/tasks/{}/attachments/{}")?.let { (_, id) -> return picture(if (id == "p1") "#0F766E" else "#B91C1C") }
        return null
    }

    private fun around(request: SampleRequest): String? = when {
        request.match("api/releases") != null -> if (isEmpty) "[]" else """[{"id":"r1","version":"2.4","name":"Payments"},{"id":"r2","version":"2.5","name":"Bookings"}]"""
        request.match("api/feature-blocks") != null -> if (isEmpty) "[]" else """[{"id":"b1","name":"Checkout"},{"id":"b2","name":"Accounts"},{"id":"b3","name":"Appointments"}]"""
        request.match("api/board-columns") != null ->
            if (request.query["clientId"] == "c-harbour" && !isEmpty) """[{"id":"col-qa","name":"With the client","stage":"IN_REVIEW"}]""" else "[]"
        request.match("api/backstage/team") != null -> World.people.joinToString(prefix = "[", postfix = "]") { person ->
            """{"id":"${person.id}","name":${string(person.name)},"avatarUrl":${photo(person)},"role":"${person.role}",
            "assignedClientIds":[${World.clients.filter { person in it.team }.joinToString { "\"${it.id}\"" }}]}"""
        }
        request.match("api/dispatch/draft") != null -> """{"ready":true}"""
        request.match("api/dispatch/draft", "POST") != null -> """{"text":${string(draft)},"sources":[{"kind":"meeting","id":"s1","label":"Weekly catch-up, 12 March"},{"kind":"request","id":"s2","label":"Saved cards fail at checkout"}]}"""
        else -> null
    }

    /** What the server does with a change: ids in, names back out. */
    private fun changed(task: JsonObject, sent: JsonObject): JsonObject {
        val next = task.toMutableMap()
        sent.forEach { (key, value) ->
            val id = (value as? JsonPrimitive)?.contentOrNull
            when (key) {
                "assigneeIds" -> next["assignees"] = JsonArray(value.jsonArray.map { person -> parse(World.people.first { it.id == person.jsonPrimitive.content }.ref) })
                "releaseId" -> next["release"] = if (id == null) JsonNull else parse(if (id == "r1") """{"id":"r1","version":"2.4","name":"Payments"}""" else """{"id":"r2","version":"2.5","name":"Bookings"}""")
                "featureBlockId" -> next["featureBlock"] = if (id == null) JsonNull else parse("""{"id":"$id","name":"${mapOf("b1" to "Checkout", "b2" to "Accounts")[id] ?: "Appointments"}"}""")
                "archived" -> next["archivedAt"] = if (id == "true") JsonPrimitive(ago(0.0)) else JsonNull
                "dueDate" -> next["dueDate"] = if (id == null) JsonNull else JsonPrimitive("${id}T00:00:00.000Z")
                "flag" -> next["flag"] = if (value is JsonNull) JsonNull else parse("""{"at":"${ago(0.0)}","by":${me.ref},"note":${value.jsonObject["note"] ?: JsonNull}}""")
                "clientId" -> {}
                else -> next[key] = value
            }
        }
        return JsonObject(next)
    }

    private fun keep(kept: MutableMap<String, JsonObject>, one: JsonObject): JsonObject = one.also { kept[it.text("id")!!] = it }
    private fun parse(text: String): JsonElement = Json.parseToJsonElement(text)
    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private val SampleRequest.json: JsonObject get() = parse(body).jsonObject
    private val World.Person.ref: String get() = """{"id":"$id","name":${string(name)},"avatarUrl":${photo(this)}}"""
    private val World.Client.ref: String get() = """{"id":"$id","name":${string(name)},"slug":"$slug"}"""

    private fun startLists() = listOf("l1" to "Hiring", "l2" to "House").mapIndexed { index, (id, name) -> parse("""{"id":"$id","name":"$name","orderKey":$index}""").jsonObject }

    private fun startItems(): List<JsonObject> {
        var order = 0
        fun item(id: String, title: String, due: Long? = null, time: String? = null, list: String? = null, repeat: String? = null, note: String? = null, done: Boolean = false) = parse(
            """{"id":"$id","title":${string(title)},"note":${string(note)},"listId":${string(list)},"dueDate":${string(due?.let(::day))},"dueTime":${string(time)},
            "repeat":${string(repeat)},"status":"${if (done) "DONE" else "TODO"}","orderKey":${order++},"completedAt":${string(if (done) ago(3.0) else null)},"source":"MANUAL","createdAt":"${ago(90.0)}"}""",
        ).jsonObject
        return listOf(
            item("m1", "Send the VAT return", due = -2),
            item("m2", "Call the accountant about the new lease", due = 0, time = "15:00", note = "Ask about the break clause, and whether the deposit moves with us."),
            item("m3", "Post the Friday round-up", due = 0, repeat = "WEEKLY"),
            item("m4", "Read Kofi\u2019s portfolio before his review", due = 0, list = "l1"),
            item("m5", "Book train to Leeds", due = 1, time = "09:30"),
            item("m6", "Interview: senior developer", due = 3, time = "11:00", list = "l1"),
            item("m7", "Renew passport", due = 9, list = "l2"),
            item("m8", "Find a better chair"),
            item("m9", "Ask Priya which photos she wants for the studio page, and whether the old ones can go"),
            item("m10", "Write the job advert", list = "l1", done = true),
            item("m11", "Pay the plumber", due = 0, list = "l2", done = true),
        )
    }

    private fun startTasks(): List<JsonObject> {
        var order = 0
        fun task(
            id: String, client: String, title: String, status: String, vararg people: World.Person, due: Long? = null, column: String? = null, priority: String = "MEDIUM",
            isPublic: Boolean = false, extra: String = "",
        ) = parse(
            """{"id":"$id","client":${World.client(client)!!.ref},"title":${string(title)},"status":"$status","assignees":[${people.joinToString { it.ref }}],"boardColumnId":${string(column)},
            "priority":"$priority","orderKey":${order++},"dueDate":${string(due?.let(::dayAt))},"itemType":${string(if (isPublic) "FEATURE" else null)}$extra}""",
        ).jsonObject
        val h = "harbour-health"
        return listOf(
            task(
                "t1", h, "Checkout fails on saved cards", "DOING", me, amara, due = 1, priority = "HIGH", isPublic = true,
                extra = ""","label":"BACKEND","estimateHours":6,"startedAt":"${ago(30.0)}","release":{"id":"r1","version":"2.4","name":"Payments"},"featureBlock":{"id":"b1","name":"Checkout"},
                "clientSignOff":"go_ahead","subtaskCount":3,"subtaskDoneCount":1,"commentCount":3,"attachmentCount":2,"description":${string(description)},"acceptanceCriteria":${string(criteria)}""",
            ),
            task("t3", h, "Reset link expires too soon", "DOING", tom, due = -1, extra = ""","startedAt":"${ago(24.0 * 7)}""""),
            task("t4", h, "Show the clinic\u2019s opening hours on the booking page, with bank holidays", "DOING", amara, tom, priya, due = 6, isPublic = true, extra = ""","startedAt":"${ago(20.0)}""""),
            task("t5", h, "Text reminders the day before an appointment", "TODO", ines, due = 4, isPublic = true),
            task("t6", h, "Move the image store", "TODO", me, priority = "LOW", due = 0),
            task("t7", h, "Clinic photos for the home page", "TODO", me, isPublic = true, extra = ""","blockedReason":"Can you send the clinic photos, at least 2,000 pixels wide?","flag":null"""),
            task("t8", h, "Speed up the appointments list", "TODO", extra = ""","flag":{"at":"${ago(20.0)}","by":${priya.ref},"note":"Harbour asked about this twice on Tuesday."}"""),
            task("t9", h, "Large text on the sign-in page", "IN_REVIEW", amara, due = 2, extra = ""","startedAt":"${ago(50.0)}""""),
            task("t10", h, "New booking confirmation email", "IN_REVIEW", me, due = 3, column = "col-qa", isPublic = true, extra = ""","startedAt":"${ago(40.0)}""""),
            task("t11", h, "Accept Apple Pay and Google Pay", "BACKLOG", isPublic = true),
            task("t12", h, "Patient surveys", "BACKLOG"),
            task("t13", h, "Fix the footer links", "DONE", tom, due = -3),
            task("t14", h, "Old cookie banner", "DONE", extra = ""","archivedAt":"${ago(400.0)}""""),
            task("t15", h, "Christmas opening hours", "DONE", extra = ""","archivedAt":"${ago(900.0)}""""),
            task("s1", h, "Reproduce it on a real card", "DONE", me, extra = ""","parentId":"t1""""),
            task("s2", h, "Refresh the saved token before charging", "DOING", amara, extra = ""","parentId":"t1""""),
            task("s3", h, "Test with an expired card", "TODO", me, extra = ""","parentId":"t1""""),
            task("t2", "northwind-outdoors", "Route sharing for walkers", "TODO", me, due = 2, isPublic = true),
            task("t16", "northwind-outdoors", "Offline maps", "DOING", ines, me, due = 8, extra = ""","startedAt":"${ago(70.0)}""""),
        )
    }

    private val description = """
        Paying with a **saved card** ends on "Something went wrong". New cards are fine.

        - Started after the 2.3 release
        - Only when the card was saved more than 30 days ago
    """.trimIndent()
    private val criteria = """
        - [x] A saved card pays first time
        - [ ] An expired card asks for a new one
    """.trimIndent()
    private val draft = """
        Paying with a card saved more than 30 days ago fails, because the saved token has run out by then.

        - Refresh the token before the charge
        - If the bank refuses it, ask for the card again and say why
        - Keep the basket as it was
    """.trimIndent()

    private val startComments = """[
        {"id":"k1","author":${priya.ref},"body":"@[Dana Rowe](me) can you check the wording on the error before we ship?","createdAt":"${ago(26.0)}"},
        {"id":"k2","author":${amara.ref},"body":"It\u2019s the token. They last 30 days and we never refresh them. See `payments/charge.ts`.","createdAt":"${ago(5.0)}"},
        {"id":"k3","author":${me.ref},"body":"Good find. Wording is fine by me.","createdAt":"${ago(1.5)}"}]"""
    private val feedback = """[
        {"id":"f1","kind":"comment","body":"Two patients rang about this today, can it go first?","authorName":"Helen Marsh","side":"client","createdAt":"${ago(30.0)}"},
        {"id":"f2","kind":"go_ahead","body":null,"authorName":"Helen Marsh","side":"client","createdAt":"${ago(28.0)}"}]"""

    /** A plain phone screen in one colour: enough to see a picture is there and isn't stretched. */
    private fun picture(colour: String): String {
        val bitmap = Bitmap.createBitmap(300, 600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(colour) }
        canvas.drawRect(0f, 0f, 300f, 90f, paint)
        canvas.drawRoundRect(30f, 480f, 270f, 540f, 30f, 30f, paint)
        paint.color = Color.parseColor("#E5E7EB")
        for (y in listOf(140f, 200f, 260f, 320f)) canvas.drawRoundRect(30f, y, 270f, y + 36f, 10f, 10f, paint)
        val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return "data:image/png;base64," + Base64.encodeToString(png, Base64.NO_WRAP)
    }

    // Last, so the texts above are there to use.
    init { reset() }
}

fun workSamples(request: SampleRequest): String? = WorkSamples.answer(request)
