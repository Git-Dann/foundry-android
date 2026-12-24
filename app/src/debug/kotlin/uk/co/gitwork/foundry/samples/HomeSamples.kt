package uk.co.gitwork.foundry.samples

import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.day
import uk.co.gitwork.foundry.samples.World.dayAt
import uk.co.gitwork.foundry.samples.World.string
import java.time.LocalDate
import java.time.ZoneId

/** Home's blocks and the pages behind them: the calendar, messages, people and monitors. */
fun homeSamples(request: SampleRequest): String? {
    request.match("api/messages/{}")?.let { (id) -> return messages.firstOrNull { "\"id\":\"$id\"" in it }?.let { """{"message":$it}""" } }
    return when {
        request.match("api/hq/needs-you") != null -> needsYou
        request.match("api/tasks/attention") != null -> attention
        request.match("api/tasks/standup") != null -> myDay
        request.match("api/tasks/standup", "POST") != null -> """{"amPushedAt":"${ago(0.0)}","pmPushedAt":null,"posted":2,"slackFailures":[]}"""
        request.match("api/tasks/rollup") != null -> roster
        request.match("api/pulse/stats") != null ->
            """{"totalScans":24,"completedScans":22,"avgHealthScore":78.4,"awaitingFollowUp":3,"totalCriticalGaps":5,"healthTiers":{"green":12,"amber":7,"red":3}}"""
        request.match("api/backstage/leave") != null && request.query["scope"] == "team" && request.query["status"] == "PENDING" -> leave
        request.match("api/backstage/expenses") != null && request.query["scope"] == "team" && request.query["status"] == "SUBMITTED" -> expenses
        request.match("api/backstage/calendar/events") != null -> agenda
        request.match("api/messages") != null -> messages.filter { ("\"isAuthor\":true" in it) == (request.query["sent"] == "1") }.joinToString(",", """{"messages":[""", """],"nextCursor":null}""")
        request.match("api/team") != null -> World.people.joinToString(",", """{"members":[""", "]}") { """{"userId":"${it.id}","name":${string(it.name)},"email":"${it.name.substringBefore(' ').lowercase()}@rowe.example","role":"${it.role}"}""" }
        request.match("api/staff") != null -> staff
        request.match("api/monitors", "POST") != null -> """{"started":true,"alreadyRunning":false}"""
        request.match("api/monitors") != null -> monitors
        else -> null
    }
}

private val needsYou by lazy {
    fun item(id: String, severity: String, title: String, detail: String, why: String, client: String?, href: String, action: String, actions: String = "", hold: String = "null", hours: Double = 3.0) =
        """{"id":"$id","source":"${id.substringBefore(':')}","severity":"$severity","title":${string(title)},"detail":${string(detail)},"why":${string(why)},"clientName":${string(client)},
        "href":"$href","action":"$action","since":"${ago(hours)}","fingerprint":"f","actions":[$actions],"hold":$hold}"""
    val items = listOf(
        item("monitors:i1", "critical", "Booking API is down", "It has timed out for 12 minutes.", "A production monitor is down and nobody has said they\u2019re on it.", "Harbour Health",
            "/app/portal/harbour-health/wiki#monitors", "Open", """{"kind":"acknowledge","clientSlug":"harbour-health","incidentId":"i1"},{"kind":"post-update","clientSlug":"harbour-health","incidentId":"i1"}""", hours = 0.2),
        item("requests:r1", "warn", "Change the shipping copy on the basket page", "\u201CIt still says three to five days.\u201D", "A client request with no reply for a day.", "Northwind Outdoors",
            "/app/portal/northwind-outdoors/wiki#intake", "Triage", """{"kind":"create-task","clientSlug":"northwind-outdoors","requestId":"r1"},{"kind":"mark-dealt-with","clientSlug":"northwind-outdoors","requestId":"r1"}""", hours = 27.0),
        item("commitments:k1", "info", "Send Tidewater the revised plan", "From the call on Tuesday.", "Something you said you\u2019d do.", "Tidewater", "/app/backstage/commitments", "Review",
            """{"kind":"accept-commitment","commitmentId":"k1"},{"kind":"dismiss-commitment","commitmentId":"k1"}""", hours = 50.0),
        item("docs:d1", "info", "Juniper Studio opened the proposal twice", "", "Opened, with no answer yet.", "Juniper Studio", "/app/docs/d1", "Follow up", hours = 30.0),
        item("pulse:p1", "info", "Beacon Energy\u2019s score fell to 66", "", "A scan found new critical gaps.", "Beacon Energy", "/app/pulse/s1", "Review", hold = """{"state":"snoozed","until":"${ago(-20.0)}"}"""),
    )
    """{"items":[${items.joinToString(",")}],"checked":["monitors","requests","docs"],"failed":["Slack"],"readAt":"${ago(0.0)}"}"""
}

private fun task(id: String, title: String, status: String, due: Long?, slug: String): String {
    val client = World.client(slug)!!
    return """{"id":"$id","title":${string(title)},"status":"$status","dueDate":${due?.let { "\"${dayAt(it)}\"" } ?: "null"},"client":{"id":"${client.id}","name":${string(client.name)},"slug":"$slug"},"priority":"HIGH"}"""
}

private val doing by lazy {
    listOf(
        task("t1", "Checkout fails on saved cards", "DOING", 1, "harbour-health"), task("t2", "Route sharing for walkers", "DOING", 3, "northwind-outdoors"),
        task("t3", "Tidy the settings page on small phones", "DOING", null, "tidewater"),
    )
}

private val attention by lazy {
    val overdue = listOf(task("t8", "Agree the January plan", "TODO", -2, "harbour-health"), task("t9", "Reply about the cookie banner", "DOING", -5, "juniper-studio"))
    """{"overdue":[${overdue.joinToString(",")}],"overdueCount":2,"doing":[${doing.joinToString(",")}],"dueSoonCount":1,"doingCount":9}"""
}

private val myDay by lazy {
    val done = listOf(task("t5", "Fix the date picker", "DONE", null, "harbour-health"))
    val upcoming = listOf(task("t6", "Opening hours on the contact page", "TODO", 4, "tidewater"))
    """{"update":{"amPushedAt":null,"pmPushedAt":null},"isMonday":${LocalDate.now().dayOfWeek.value == 1},"suggestedWeekPlan":"Finish the saved cards fix","doing":[${doing.joinToString(",")}],"done":[${done.joinToString(",")}],"upcoming":[${upcoming.joinToString(",")}],"fromPlanTotal":4}"""
}

private val roster by lazy {
    val people = World.people.drop(1)
    people.mapIndexed { index, it ->
        """{"user":{"id":"${it.id}","name":${string(it.name)},"avatarUrl":null},"amPushedAt":${if (index != 3) "\"${ago(4.0)}\"" else "null"},"pmPushedAt":${if (index < 1) "\"${ago(0.5)}\"" else "null"},"doingCount":3,"doneCount":1}"""
    }.joinToString(",", """{"allPushed":false,"devs":[""", "]}")
}

private fun who(person: World.Person) = """{"id":"${person.id}","name":${string(person.name)},"avatarUrl":null}"""

private val leave by lazy {
    """[{"id":"l1","user":${who(World.amara)},"type":"ANNUAL","startDate":"${dayAt(11)}","endDate":"${dayAt(15)}","workingDays":5,"reason":"A week away with family.","status":"PENDING"},
    {"id":"l2","user":${who(World.kofi)},"type":"OTHER","startDate":"${dayAt(6)}","endDate":"${dayAt(6)}","workingDays":0.5,"reason":null,"status":"PENDING"}]"""
}

private val expenses by lazy {
    """[{"id":"e1","user":${who(World.priya)},"amount":64.2,"currency":"GBP","category":"TRAVEL","vendor":"Avanti West Coast","occurredOn":"${dayAt(-3)}","notes":"Workshop at Harbour Health","hasReceipt":true,"status":"SUBMITTED"}]"""
}

private val agenda by lazy {
    fun at(day: Long, hour: Int, minute: Int = 0) = LocalDate.now().plusDays(day).atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant()
    fun event(id: String, title: String, start: String, end: String, extra: String, allDay: Boolean = false) =
        """{"id":"$id","title":${string(title)},"start":"$start","end":"$end","allDay":$allDay$extra}"""
    val meet = ""","meetLink":"https://meet.example.com/abc","htmlLink":"https://calendar.example.com/e","attendees":4"""
    listOf(
        event("a1", "Weekly catch-up with Harbour Health", ago(0.1), ago(-0.9), meet),
        event("a2", "Late planning", at(0, 23, 30).toString(), at(0, 23, 55).toString(), ""","location":"14 Mill Lane, Leeds","attendees":1"""),
        event("a3", "Team day", day(1), day(2), "", allDay = true),
        event("a4", "Design review", at(1, 10).toString(), at(1, 10, 45).toString(), meet),
        event("a5", "Tidewater demo", at(4, 15).toString(), at(4, 16).toString(), meet),
        event("a6", "One to one with Priya", at(8, 9, 30).toString(), at(8, 10).toString(), ""","attendees":1"""),
    ).joinToString(",", """{"connected":true,"events":[""", "]}")
}

private val messages by lazy {
    fun message(id: String, subject: String, body: String, author: World.Person, to: List<World.Person>, hours: Double, read: Boolean) =
        """{"id":"$id","subject":${string(subject)},"body":${string(body)},"createdAt":"${ago(hours)}","author":{"id":"${author.id}","name":${string(author.name)},"email":"a@rowe.example"},
        "recipients":[${to.mapIndexed { index, it -> """{"userId":"${it.id}","name":${string(it.name)},"email":"b@rowe.example","readAt":${if (index < 2) "\"${ago(1.0)}\"" else "null"}}""" }.joinToString(",")}],
        "readAt":${if (read) "\"${ago(1.0)}\"" else "null"},"isAuthor":${author == World.me}}"""
    listOf(
        message("m1", "Plans for the new year", "Here\u2019s who is covering what over the break. Have a read and tell me if anything clashes.\n\nThe sheet is at https://example.com/cover and I\u2019m on priya@rowe.example.", World.priya, listOf(World.me, World.tom), 2.0, false),
        message("m2", "Harbour Health access", "Tom has the new keys. Ask him if you need them.", World.amara, listOf(World.me), 30.0, true),
        message("m3", "Friday lunch", "On us this week. Shout by Thursday if you can\u2019t make it.", World.me, World.people.drop(1), 50.0, false),
    )
}

private val staff by lazy {
    fun person(who: World.Person, title: String, department: String?, type: String, stack: String?, manager: String?) = """{"key":"${who.id}","recordId":"s-${who.id.removePrefix("u-")}","name":${string(who.name)},
        "email":"${who.name.substringBefore(' ').lowercase()}@rowe.example","avatarUrl":null,"jobTitle":${string(title)},"department":${string(department)},"employmentType":"$type","startDate":"2024-03-04T00:00:00.000Z",
        "managerName":${string(manager)},"primaryStack":${string(stack)},"currentClients":[${World.clients.filter { who in it.team }.joinToString(",") { """{"name":${string(it.name)},"slug":"${it.slug}"}""" }}]}"""
    listOf(
        person(World.me, "Founder", null, "EMPLOYEE", null, null), person(World.priya, "Delivery lead", "Delivery", "EMPLOYEE", null, "Dana Rowe"),
        person(World.amara, "Android developer", "Engineering", "EMPLOYEE", "Kotlin", "Priya Shah"), person(World.tom, "Back-end developer", "Engineering", "CONTRACTOR", "Node.js", "Priya Shah"),
        person(World.ines, "Front-end developer", "Engineering", "EMPLOYEE", "React", "Priya Shah"), person(World.kofi, "iOS developer", "Engineering", "CONTRACTOR", "Swift", "Priya Shah"),
    ).joinToString(",", """{"people":[""", "]}")
}

private val monitors by lazy {
    fun monitor(id: String, name: String, status: String, extra: String = "", environment: String = "production", stale: Boolean = false) =
        """{"id":"$id","name":${string(name)},"target":"https://$id.example.com","environment":"$environment","status":"$status","stale":$stale,"checkedAt":"${ago(if (stale) 25.0 else 0.05)}"$extra}"""
    fun client(slug: String, vararg monitors: String) = World.client(slug)!!.let { """{"clientId":"${it.id}","slug":"$slug","name":${string(it.name)},"monitors":[${monitors.joinToString(",")}]}""" }
    val clients = listOf(
        client("harbour-health",
            monitor("b", "Booking API", "DOWN", ""","error":"Timed out","downSince":"${ago(0.2)}","uptime24h":97.4"""), monitor("c", "Website", "UP", ""","latencyMs":240,"uptime24h":100"""),
            monitor("d", "Admin", "DEGRADED", ""","latencyMs":2840,"uptime24h":99.1""", "staging")),
        client("northwind-outdoors", monitor("e", "Shop", "UP", stale = true)), client("tidewater", monitor("f", "Customer app", "UP", ""","latencyMs":182,"uptime24h":100""")),
        client("juniper-studio"), client("orchard-lane"), client("beacon-energy"),
    )
    """{"clients":[${clients.joinToString(",")}],"incidents":[{"id":"i1","monitorName":"Booking API","kind":"down","title":"Booking API is down","startedAt":"${ago(0.2)}","acknowledgedAt":"${ago(0.1)}",
    "acknowledgedByName":"Priya","clientSlug":"harbour-health","clientName":"Harbour Health"}],"readAt":"${ago(0.0)}","openableClientIds":null}"""
}
