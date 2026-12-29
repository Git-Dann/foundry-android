package uk.co.gitwork.foundry.samples

import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.string

/** Who you are, the bell, the client list and search: what every screen leans on. */
fun shellSamples(request: SampleRequest): String? = when {
    request.match("api/me") != null -> if (Samples.asHr) hr else me
    request.match("api/staff/me/public-profile") != null ->
        """{"enabled":true,"slug":"dana-rowe","headline":"Founder, Rowe & Co","bookingUrl":"","preview":{"name":"Dana Rowe","company":"Rowe & Co"}}"""
    request.match("api/clients") != null -> clients
    request.match("api/notifications/unread-count") != null -> """{"unread":2,"byTab":{"for-you":2,"clients":1,"monitoring":0}}"""
    request.match("api/notifications") != null -> notifications[request.query["tab"]] ?: "[]"
    request.match("api/search") != null -> search(request.query["q"].orEmpty())
    else -> null
}

private const val me = """{"me":{"id":"me","email":"dana@rowe.example","name":"Dana Rowe","avatarUrl":null,"role":"SUPER_ADMIN","roleLabel":"Super Admin",
"permissions":["clients","dispatch.use"],"hrCoversEveryone":true,"showDevRates":true,"workspaceModules":null,"isPlatformAdmin":false,
"home":{"preset":"agency","blocks":["today","needs-you","desk","standups","clients","mail","calendar","pulse","docs","launchpad","team-leave","expenses","hr"],"tabs":true,"own":false},
"workspace":{"id":"w1","slug":"rowe","name":"Rowe & Co","productName":"Foundry","isGitwork":true,"accentHex":null}}}"""

/** Someone who looks after people and expenses, without Portal. */
private val hr = me.replace("SUPER_ADMIN", "STAFF").replace("Super Admin", "People & office").replace("""["clients","dispatch.use"]""", """["backstage","backstage.approve","hr.manage","codeclear"]""")
    .replace("agency", "hr").replace(""""clients","mail",""", """"mail",""")

private val clients by lazy {
    val health = listOf("green", "amber", "green", "red", "green", "green")
    World.clients.mapIndexed { index, client ->
        """{"id":"${client.id}","slug":"${client.slug}","name":${string(client.name)},"status":"ACTIVE","logoUrl":${string(client.logo)},"brandColour":"${client.colour}",
        "devCount":${client.team.count { it.role == "DEVELOPER" }},"people":[${client.team.joinToString { """{"id":"${it.id}","name":${string(it.name)},"avatarUrl":null}""" }}],
        "health":{"level":"${health[index]}","reasons":[]},"pulseHealthScore":${listOf(84, 71, 92, 58, 77, 66)[index]},
        "launchpad":${if (index == 1) """{"percent":60,"needed":4}""" else "null"},"engagementType":"${listOf("RETAINER", "FIXED_SCOPE", "ROLLING", "PHASED", "RETAINER", "ROLLING")[index]}",
        "updatedAt":"${ago(index * 9.0)}","retainerDays":${if (index == 0) 20 else "null"},"retainerDaysUsed":${if (index == 0) 12.5 else "null"}}"""
    }.joinToString(",", """{"clients":[""", "]}")
}

private val notifications by lazy {
    fun item(id: String, event: String, title: String, body: String?, url: String, hours: Double, read: Boolean = false, count: Int = 1, action: String = "null") =
        """{"id":"$id","event":"$event","title":${string(title)},"body":${string(body)},"count":$count,"read":$read,"actionUrl":"$url","updatedAt":"${ago(hours)}","action":$action}"""
    fun action(category: String, type: String, id: String) = """{"category":"$category","target":{"type":"$type","id":"$id","clientSlug":"harbour-health"}}"""
    mapOf(
        "for-you" to listOf(
            item("n1", "tasks.mentioned", "Priya Shah mentioned you", "Can you check the wording on the checkout page before we ship?", "/app/portal/harbour-health/tasks?task=t1", 0.4, action = action("TASK", "task", "t1")),
            item("n2", "backstage.leave_submitted", "Amara Okafor asked for leave", "5 days, from 4 January", "/app/backstage?area=approvals", 2.0, action = action("LEAVE", "leave", "l1")),
            item("n3", "clients.monitor_alert", "Booking API is down", "Harbour Health, production", "/app/portal/harbour-health/wiki#monitors", 5.0, read = true, action = action("MONITOR", "incident", "i1")),
            item("n4", "tasks.assigned", "You were assigned 3 tasks", "Harbour Health", "/app/portal/harbour-health/tasks", 26.0, read = true, count = 3),
            item("n5", "team.message", "Plans for the new year", "A short note on who is covering what over the break.", "/app/messages/m1", 30.0, read = true, action = action("MESSAGE", "message", "m1")),
        ),
        "clients" to listOf(
            item("c1", "wiki.board_activity", "Ana moved 2 cards on the Plan", "Harbour Health", "/app/portal/harbour-health/wiki#board", 1.0, count = 2),
            item("c2", "meetings.notes_ready", "Notes are ready for Weekly catch-up", "Harbour Health", "/app/portal/harbour-health", 20.0, read = true),
        ),
    ).mapValues { it.value.joinToString(",", "[", "]") }
}

private fun search(query: String): String {
    val hits = listOf(
        """{"id":"t1","group":"Tasks","title":"Checkout fails on saved cards","hint":"Harbour Health \u00B7 In progress","href":"/app/portal/harbour-health/tasks?task=t1"}""",
        """{"id":"t2","group":"Tasks","title":"Route sharing for walkers","hint":"Northwind Outdoors \u00B7 To do","href":"/app/portal/northwind-outdoors/tasks?task=t2"}""",
        """{"id":"r1","group":"Requests","title":"Change the shipping copy","hint":"Northwind Outdoors \u00B7 New","href":"/app/portal/northwind-outdoors/wiki#intake"}""",
        """{"id":"m1","group":"Meetings","title":"Harbour Health weekly","hint":"Tue 16 Dec","href":"/app/portal/harbour-health"}""",
        """{"id":"p1","group":"People","title":"Priya Shah","hint":"Delivery lead","href":"/app/staff/s-priya"}""",
    ).filter { it.contains(query, ignoreCase = true) }
    return """{"query":${string(query)},"hits":${hits.joinToString(",", "[", "]")},"failed":[]}"""
}
