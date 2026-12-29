package uk.co.gitwork.foundry.samples

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Base64
import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.day
import uk.co.gitwork.foundry.samples.World.dayAt
import uk.co.gitwork.foundry.samples.World.string
import java.io.ByteArrayOutputStream

/** A business that has just started, with no clients yet. For photographing the empty tab. */
var isEmptyBusiness = false

/** The Clients tab and a client's page. Harbour Health has everything on it; Orchard Lane has almost nothing. */
fun clientSamples(request: SampleRequest): String? {
    if (isEmptyBusiness && request.path.startsWith("api/clients")) return """{"clients":[]}"""
    if (request.match("api/clients") != null) return clients(request.query["status"] ?: "ACTIVE")
    if (request.match("api/clients/deleted") != null) return """{"clients":[{"id":"gone","name":"Lantern Books","slug":"lantern-books","deletedAt":"${ago(144.0)}"}]}"""
    if (request.match("api/codeclear/candidates") != null) return developers
    if (request.match("api/staff") != null) return staff
    val slug = request.path.split("/").getOrNull(2) ?: return null
    val client = World.client(slug) ?: return null
    return when {
        request.match("api/clients/{}") != null -> detail(client)
        request.match("api/clients/{}/projects") != null -> projects(client, documents = "documents" in request.query)
        request.match("api/clients/{}/facts") != null -> facts(client)
        request.match("api/clients/{}/delivery-timeline") != null -> timeline(client)
        else -> null
    }
}

/** About half of a real team has a photo; these do. Drawn here, so no real person is in them. */
private val photos: Map<String, String> by lazy {
    mapOf(
        World.priya.id to portrait("#99F6E4", "#A9714B", "#1F1A17", "#6D28D9"),
        World.amara.id to portrait("#FDE68A", "#6B4226", "#0F0D0C", "#DC2626"),
        World.tom.id to portrait("#CBD5E1", "#EBC1A5", "#8A5A2B", "#1D4ED8"),
        World.kofi.id to portrait("#BFDBFE", "#5A3825", "#0B0B0B", "#F8FAFC"),
    )
}

private fun portrait(back: String, skin: String, hair: String, top: String): String {
    val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    Canvas(bitmap).apply {
        drawColor(Color.parseColor(back))
        paint.color = Color.parseColor(hair); drawOval(RectF(68f, 40f, 188f, 170f), paint)
        paint.color = Color.parseColor(top); drawOval(RectF(34f, 184f, 222f, 360f), paint)
        paint.color = Color.parseColor(skin)
        drawRect(RectF(108f, 150f, 148f, 200f), paint)
        drawOval(RectF(80f, 62f, 176f, 182f), paint)
        paint.color = Color.parseColor(hair); drawArc(RectF(74f, 46f, 182f, 138f), 180f, 180f, true, paint)
    }
    val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    return "data:image/png;base64," + Base64.encodeToString(png, Base64.NO_WRAP)
}

internal fun photo(person: World.Person) = string(photos[person.id])

private class Extra(val status: String = "ACTIVE", val engagement: String?, val pulse: Int? = null, val month: Int? = null, val retainer: Pair<Double, Double>? = null, val launchpad: Int? = null, val ends: Long? = null)

/** By status, as the real one answers: active ones unless others are asked for. */
private fun clients(status: String): String = everyClient.filter { "\"status\":\"$status\"" in it }.joinToString(",", """{"clients":[""", "]}")

private val everyClient by lazy {
    val extras = mapOf(
        "harbour-health" to Extra(engagement = "RETAINER", pulse = 84, month = 14_200, retainer = 12.5 to 20.0),
        "northwind-outdoors" to Extra(engagement = "FIXED_SCOPE", pulse = 71, month = 6_400, launchpad = 60, ends = 74),
        "juniper-studio" to Extra(engagement = "ROLLING", pulse = 92),
        "tidewater" to Extra(engagement = "PHASED", pulse = 58, month = 21_800),
        "orchard-lane" to Extra(engagement = null),
        "beacon-energy" to Extra(engagement = "RETAINER", pulse = 66, month = 9_750, retainer = 4.0 to 10.0),
    )
    val known = World.clients.map { client ->
        val extra = extras.getValue(client.slug)
        """{"id":"${client.id}","slug":"${client.slug}","name":${string(client.name)},"status":"ACTIVE","logoUrl":${string(client.logo)},"brandColour":"${client.colour}",
        "devCount":${client.team.count { it.role == "DEVELOPER" }},"people":[${client.team.joinToString { """{"id":"${it.id}","name":${string(it.name)},"avatarUrl":${photo(it)}}""" }}],
        "pulseHealthScore":${extra.pulse},"launchpad":${extra.launchpad?.let { """{"percent":$it,"needed":4}""" }},"engagementType":${string(extra.engagement)},
        "endDate":${string(extra.ends?.let(::dayAt))},"updatedAt":"${ago(9.0)}","monthlyCost":${extra.month?.let { """{"amount":$it,"currency":"GBP"}""" }},
        "retainerDays":${extra.retainer?.second},"retainerDaysUsed":${extra.retainer?.first}}"""
    }
    val others = listOf(
        """{"id":"c-lumen","slug":"lumen-labs","name":"Lumen Labs","status":"LEAD","brandColour":"#7C3AED"}""",
        """{"id":"c-copper","slug":"copper-kettle","name":"Copper Kettle Coffee Roasters","status":"LEAD","brandColour":"#B45309"}""",
        """{"id":"c-atlas","slug":"atlas-freight","name":"Atlas Freight","status":"INACTIVE","brandColour":"#0E7490"}""",
    )
    known + others
}

private fun detail(client: World.Client): String {
    val full = client.slug != "orchard-lane"
    val titles = mapOf(
        World.amara.id to ("Lead developer" to listOf("Kotlin", "Compose", "Swift")), World.tom.id to ("Full-stack developer" to listOf("TypeScript", "Next.js", "Postgres")),
        World.ines.id to ("Designer" to listOf("Figma")), World.kofi.id to ("Back-end developer" to listOf("Go", "Postgres")),
    )
    val placed = client.team.filter { it.role == "DEVELOPER" }.mapIndexed { index, person ->
        val (title, stack) = titles.getValue(person.id)
        """{"id":"p-${person.id}","candidateId":"s-${person.id}","candidateName":${string(person.name)},"candidateJobTitle":"$title","candidateStack":[${stack.joinToString { string(it) }}],
        "candidateAvatarUrl":${photo(person)},"projectName":"Booking app","endDate":null,"allocationPercent":${if (index == 0) 100 else 60},"startDate":"${ago(24.0 * 400)}",
        "notes":${string(if (index == 0) "Leads the app and pairs with Tom on the API." else null)}}"""
    } + if (client.slug == "harbour-health") listOf(
        """{"id":"p-ines","candidateId":"s-u-ines","candidateName":${string(World.ines.name)},"candidateJobTitle":"Designer","candidateStack":["Figma"],"candidateAvatarUrl":null,
        "offBench":true,"projectName":"","endDate":null,"allocationPercent":20,"startDate":"${ago(24.0 * 20)}"}""",
    ) else emptyList()
    val contact = if (!full) "" else """"website":"https://${client.slug}.example","city":"Leeds","country":"United Kingdom","primaryContactName":"Ana Moreno",
        "primaryContactEmail":"ana@${client.slug}.example","primaryContactPhone":"+44 113 496 0000","googleDriveFolderUrl":"https://drive.google.com/drive/folders/sample",
        "slackInternalChannelName":"${client.slug}","""
    return """{"client":{"id":"${client.id}","slug":"${client.slug}","name":${string(client.name)},"status":"ACTIVE","logoUrl":${string(client.logo)},$contact
        "engagementType":${if (full) "\"RETAINER\"" else "null"},"createdAt":"${ago(24.0 * 420)}"},"lifecycle":[],"placements":[${placed.joinToString(",")}]}"""
}

private fun projects(client: World.Client, documents: Boolean): String {
    val linkable = if (!documents) "" else """"documents":[{"id":"d1","title":"Booking app, statement of work","total":48000,"currency":"GBP"},{"id":"d2","title":"Phase two proposal","total":21500,"currency":"GBP"}],"""
    val list = if (client.slug == "orchard-lane") "" else """
        {"id":"pr1","name":"Booking app 3.0","status":"ACTIVE","startDate":"${dayAt(-60)}","endDate":"${dayAt(40)}","document":{"id":"d1","title":"Booking app, statement of work"},
         "progress":{"tasks":34,"done":21,"share":0.62},"timeShare":0.6,"releases":[{"id":"r1","label":"3.0"}],
         "money":{"currency":"GBP","budget":48000,"spent":39500,"verdict":{"kind":"ahead","text":"82% of the budget spent with 62% done","tone":"warning"}}},
        {"id":"pr2","name":"Clinic portal","status":"PLANNED","startDate":"${dayAt(14)}","endDate":null,"document":null,
         "progress":{"tasks":0,"done":0,"share":null},"releases":[],"money":{"currency":"GBP","budget":12500,"spent":0,"verdict":{"kind":"none","text":"\u00A312,500 budget, nothing spent yet","tone":"neutral"},"manualBudget":{"amount":12500,"currency":"GBP"}}}"""
    return """{"canSeeMoney":true,$linkable"projects":[$list]}"""
}

private fun facts(client: World.Client): String {
    if (client.slug == "orchard-lane") return """{"pricedHidden":0,"facts":[]}"""
    val all = listOf(
        Triple("decision", "Version 3.0 goes to the stores on 13 January, after the winter campaign.", "Weekly catch-up"),
        Triple("fact", "Ana signs off designs. Mark signs off anything that touches payments.", "Kick-off"),
        Triple("decision", "Card payments first; Google Pay follows in the spring.", "Checkout scope"),
        Triple("fact", "Clinics close bookings at 17:30, except Leeds, which stays open until 20:00.", "Discovery call"),
        Triple("decision", "Reminders go by text message, not email.", "Weekly catch-up"),
    )
    return """{"pricedHidden":1,"facts":[${all.withIndex().joinToString(",") { (index, fact) ->
        """{"id":"f$index","kind":"${fact.first}","text":${string(fact.second)},"sourceType":"meeting","sourceTitle":${string(fact.third)},"sourceDate":"${ago(48.0 + index * 90)}"}"""
    }}]}"""
}

private fun timeline(client: World.Client): String {
    if (client.slug == "orchard-lane") return """{"weeks":[],"state":{"inProgress":[],"upNext":[],"waitingOnClient":[]}}"""
    val who = client.team.map { it.name.substringBefore(' ') }.let { if (it.size > 1) it else it + "Priya" }
    fun item(id: String, kind: String, hours: Double, title: String, people: List<String>, href: String? = null) =
        """{"id":"$id","kind":"$kind","at":"${ago(hours)}","title":${string(title)},"href":${string(href)},"people":[${people.joinToString { string(it) }}]}"""
    val portal = "/app/portal/${client.slug}"
    val items = listOf(
        item("i1", "shipped", 5.0, "Version 2.9.4", emptyList(), "$portal/wiki#changelog"),
        item("i2", "done", 26.0, "Saved cards at checkout", listOf(who.last()), "$portal/tasks?task=t1"),
        item("i3", "meeting", 50.0, "Weekly catch-up", emptyList()),
        item("i4", "request", 75.0, "Gift cards for clinics", emptyList(), "$portal/wiki#intake"),
        item("i5", "incident", 100.0, "Booking API was down for 6 minutes", emptyList()),
    )
    return """{"readAt":"${ago(0.0)}","weeks":[{"start":"${day(-3)}","label":"This week","items":[${items.joinToString(",")}]}],"state":{
        "inProgress":[{"id":"t1","title":"Checkout fails on saved cards","group":"3.0","people":["${who.last()}"],"dueDate":"${day(2)}"},
                      {"id":"t2","title":"Account deletion, with a week to change your mind","group":"3.0","people":["${who.first()}","${who.last()}"],"dueDate":"${day(6)}"},
                      {"id":"t3","title":"Appointment reminders","group":null,"people":["${who.first()}"],"dueDate":null}],
        "upNext":[],"waitingOnClient":[{"id":"w1","title":"Store screenshots","need":"final copy for the listing","since":"${ago(96.0)}","href":"$portal/wiki#launchpad"}],
        "nextRelease":{"label":"3.0","endDate":"${dayAt(20)}","done":21,"total":34}}}"""
}

private val developers by lazy {
    fun one(id: String, name: String, stack: String, on: List<World.Client>, photo: String?) =
        """{"id":"$id","name":${string(name)},"primaryStack":"$stack","photoUrl":${string(photo)},"currentClients":[${on.joinToString { """{"id":"${it.id}","name":${string(it.name)}}""" }}]}"""
    listOf(
        one("s-u-kofi", World.kofi.name, "Go", listOf(World.clients[2], World.clients[3]), photos[World.kofi.id]),
        one("s-mina", "Mina Alvarez", "React", emptyList(), portrait("#FBCFE8", "#D9A07A", "#3B2314", "#0F766E")),
        one("s-theo", "Theo Grant", "Swift", listOf(World.clients[1]), null),
        one("s-zara", "Zara Lindqvist", "Node.js", emptyList(), null),
        one("s-u-tom", World.tom.name, "TypeScript", listOf(World.clients[0]), photos[World.tom.id]),
    ).joinToString(",", """{"items":[""", "]}")
}

private val staff by lazy {
    World.people.joinToString(",", """{"people":[""", "]}") {
        """{"key":"${it.id}","recordId":"s-${it.id}","name":${string(it.name)},"email":"${it.id.removePrefix("u-")}@rowe.example","jobTitle":null,"currentClients":[]}"""
    }
}
