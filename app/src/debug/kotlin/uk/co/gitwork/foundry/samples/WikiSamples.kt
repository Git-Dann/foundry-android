package uk.co.gitwork.foundry.samples

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.string
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Tidewater’s wiki, with something in every section. Every other client’s has just been set up. */
fun wikiSamples(request: SampleRequest): String? {
    val parts = request.path.split("/")
    if (parts.getOrNull(1) != "clients" || parts.getOrNull(3) != "wiki") return if (request.match("api/releases") != null) releases else null
    val client = World.client(parts[2]) ?: return null
    val full = client.slug == "tidewater"
    val rest = parts.drop(4).joinToString("/")
    if (request.method == "POST" && rest.endsWith("/comments")) return """{"id":"new","authorKind":"TEAM","authorName":"Dana Rowe","body":"On it","createdAt":"${at(0)}"}"""
    if (request.method != "GET") return changed(request, client, parts.last { it !in setOf("run", "maintenance", "acknowledge", "updates") })
    return when {
        rest.isEmpty() -> if (full) wiki(client) else newWiki(client)
        rest == "board" -> if (full) plan() else """{"lanes":[],"releases":[],"keyDates":[]}"""
        rest == "course-requests" -> if (full) courseRequests() else "[]"
        rest == "updates" -> if (full) updates() else """{"clientName":${string(client.name)},"failed":[],"state":{},"published":[],"weeks":[]}"""
        rest == "invoices" -> if (full) invoices() else """{"state":"no_folder","invoices":[]}"""
        rest == "meetings" -> """{"meetings":[{"id":"mt1","title":"Spring release planning","startedAt":"${at(5)}","shared":true},
            {"id":"mt4","title":"Shop returns walkthrough","startedAt":"${at(12)}","shared":false},{"id":"mt5","title":"Pricing chat","startedAt":"${at(19)}","shared":false},
            {"id":"mt2","title":"Monthly check-in","startedAt":"${at(33)}","shared":true}]}"""
        rest == "mentionables" -> client.team.joinToString(",", """{"people":[""", "]}") { """{"id":"${it.id}","name":${string(it.name)},"kind":"TEAM"}""" }
        rest.endsWith("/image") -> client.logo
        else -> null
    }
}

/** What the thing with this id would be with the change made: enough for the app to carry on. */
private fun changed(request: SampleRequest, client: World.Client, id: String): String? {
    fun find(json: JsonElement): JsonObject? = when (json) {
        is JsonObject -> if ((json["id"] as? JsonPrimitive)?.contentOrNull == id) json else json.values.firstNotNullOfOrNull(::find)
        is JsonArray -> json.firstNotNullOfOrNull(::find)
        else -> null
    }
    val old = find(Json.parseToJsonElement("[${wiki(client)},${courseRequests()}]")) ?: return null
    val change = runCatching { Json.parseToJsonElement(request.body) as? JsonObject }.getOrNull()
    return JsonObject(old + change.orEmpty().filterKeys { it in old }).toString()
}

internal fun at(daysAgo: Number): String = ago(daysAgo.toDouble() * 24)
private fun month(back: Long): String = YearMonth.now().minusMonths(back).toString()
private fun mondayOf(weeksAgo: Long): LocalDate = LocalDate.now(ZoneOffset.UTC).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(weeksAgo)
private fun monday(weeksAgo: Long): String = mondayOf(weeksAgo).toString()
private fun weekLabel(weeksAgo: Long): String = "Week of " + mondayOf(weeksAgo).format(DateTimeFormatter.ofPattern("d MMM", Locale.UK))

private fun history(ok: Int, slow: Int = 0, down: Int = 0): String = (0 until ok + slow + down).joinToString(",", "[", "]") { index ->
    val status = if (index == ok + slow / 2 && down > 0) "DOWN" else if (index % 9 == 4 && slow > 0) "DEGRADED" else "UP"
    """{"status":"$status","latencyMs":${180 + index % 7 * 20},"checkedAt":"${at((40 - index) / 24.0)}"}"""
}

private fun newWiki(client: World.Client) = """
{"clientId":"${client.id}","clientName":${string(client.name)},"clientSlug":"${client.slug}","gitworkSections":true,"hiddenSections":[],"pages":[],
"freePages":{"enabled":true,"pages":[]},"changelog":[],"intakeEnabled":true,"intakeItems":[],"monitors":{"enabled":true,"monitors":[],"incidents":[]},
"clientPlatforms":{"enabled":true,"platforms":[]},"teamEnabled":true,"team":[],"documents":{"enabled":true,"documents":[]},"metrics":{"enabled":true,"metrics":[]},
"meetings":{"enabled":true,"meetings":[]},"board":{"enabled":true},"updates":{"enabled":true},"deliveryEnabled":true}
"""

internal fun wiki(client: World.Client) = """
{"clientId":"${client.id}","clientName":${string(client.name)},"clientSlug":"${client.slug}","website":"https://tidewater.example",
"updatedAt":"${at(0.2)}","gitworkSections":true,"hiddenSections":[],
"headerLinks":{"platformName":"Shoreline","productionUrl":"https://app.tidewater.example","stagingUrl":"https://staging.tidewater.example"},
"pages":[
  {"id":"d1","type":"IA_GUIDE","title":"","sortOrder":0,"updatedAt":"${at(30)}","content":"# Information architecture\n\nShoreline has four tabs: **Explore**, **Trips**, **Shop** and **Account**.\n\n## Explore\n\n- Map of routes near you\n- Saved routes\n  - Offline packs\n- Conditions, updated hourly\n\n## Trips\n\n1. Plan a trip\n2. Invite friends\n3. Share the plan as a link"},
  {"id":"d2","type":"RUNBOOK","title":"Runbook","sortOrder":4,"updatedAt":"${at(12)}","content":"# When the app is down\n\n1. Check the **Monitors** page.\n2. Look at the API health endpoint.\n\n```\ncurl https://api.tidewater.example/health\n```\n\n> Call the on-call developer if it’s down for more than five minutes.\n\n| Service | Owner | Restart |\n|---|---|---|\n| API | Inês Duarte | Automatic |\n| Search | Kofi Mensah | By hand |"},
  {"id":"d3","type":"API_DOCS","title":"API Docs","sortOrder":2,"updatedAt":"${at(20)}","content":{"description":"The Shoreline API serves the app and the website.","environment":"production","specVersion":"2.1",
    "servers":[{"url":"https://api.tidewater.example/v2","label":"Production"}],
    "endpoints":[
      {"tag":"Routes","method":"GET","path":"/routes","auth":false,"summary":"Routes near a point","parameters":[{"name":"lat","in":"query","required":true,"description":"Latitude"},{"name":"lng","in":"query","required":true,"description":"Longitude"}],"responseExample":"{ \"routes\": [] }"},
      {"tag":"Routes","method":"POST","path":"/routes/{id}/save","auth":true,"summary":"Save a route for offline use"},
      {"tag":"Trips","method":"GET","path":"/trips","auth":true,"summary":"The signed-in person’s trips"}]}}
],
"freePages":{"enabled":true,"pages":[
  {"id":"p1","title":"Launch checklist","content":"Everything that has to be true before the spring release goes out.\n\n- [x] App Store screenshots approved\n- [x] Privacy labels updated\n- [ ] Press kit sent\n- [ ] Support team briefed","teamOnly":false,"updatedByName":"Kofi Mensah","createdAt":"${at(40)}","updatedAt":"${at(2)}"},
  {"id":"p2","title":"FAQ","content":"Answers to what the Tidewater team asks most.\n\n## How do I add a new route?\n\nRoutes are added in the admin panel under **Content → Routes**. They appear in the app within an hour.\n\n## Who do I call if the app is down?\n\nRaise a request marked **Urgent**. The on-call developer is told straight away.\n\n## Can we change the map style?\n\nYes. Send the new style to the team and it ships in the next release.","teamOnly":false,"updatedByName":"Inês Duarte","createdAt":"${at(60)}","updatedAt":"${at(9)}"},
  {"id":"p3","title":"Handover notes","content":"Internal notes for the team only.\n\n### Accounts\n\nThe Apple account is in Tidewater’s name.","teamOnly":true,"updatedByName":"Tom Ellery","createdAt":"${at(90)}","updatedAt":"${at(25)}"}]},
"changelog":[
  {"id":"ch1","platform":"IOS","version":"3.4.0","title":"Offline maps","body":"Download a region’s routes and maps to use without signal.\n\n- Packs up to 500 MB\n- Updates over Wi-Fi only","releasedAt":"${at(3)}","status":"PENDING"},
  {"id":"ch2","platform":"ANDROID","version":"3.4.0","title":"Offline maps","body":"The same offline packs as on iPhone.","releasedAt":"${at(3)}","status":"PENDING"},
  {"id":"ch3","platform":"IOS","version":"3.3.2","title":"Faster route search","body":"Search results now appear as you type.","releasedAt":"${at(21)}","status":"APPROVED","approvedAt":"${at(20)}","approvedByName":"Ana Moreno"},
  {"id":"ch4","platform":"WEB","version":"3.3.2","title":"Trip sharing links","body":"Share a trip plan with anyone, even without the app.","releasedAt":"${at(21)}","status":"APPROVED","approvedAt":"${at(20)}","approvedByName":"Ana Moreno"},
  {"id":"ch5","platform":"ALL","version":"3.3.0","title":"New look for Explore","body":"A cleaner map and bigger route cards.","releasedAt":"${at(48)}","status":"APPROVED"}],
"intakeEnabled":true,
"intakeCategories":[{"id":"ios","label":"iOS app","mapsTo":"BUG"},{"id":"design","label":"Design","mapsTo":"DESIGN"},{"id":"content","label":"Content","mapsTo":"TASK"},{"id":"shop","label":"Shop","mapsTo":"FEEDBACK"}],
"intakeItems":[
  {"id":"r1","type":"BUG","title":"Map goes blank after switching to Trips","description":"On a Pixel 10, switching from Explore to Trips and back leaves the map grey until the app restarts.","priority":"HIGH","requestedBy":"Ana Moreno","categoryLabel":"iOS app","stage":"IN_PROGRESS","status":"PROMOTED","taskId":"t2","hasImage":false,"device":"Pixel 10","osVersion":"Android 17","createdAt":"${at(4)}","updatedAt":"${at(0.5)}",
   "comments":[
     {"id":"m1","authorKind":"TEAM","authorName":"Inês Duarte","body":"Thanks, I can reproduce it. It’s the map view being released too early. Fix is in review.","createdAt":"${at(3)}"},
     {"id":"m2","authorKind":"CLIENT","authorName":"Ana Moreno","body":"Great, will it be in 3.4?","createdAt":"${at(2)}"},
     {"id":"m3","authorKind":"TEAM","authorName":"Inês Duarte","body":"Yes, it’s going in 3.4.0.","createdAt":"${at(0.5)}"}]},
  {"id":"r2","type":"FEEDBACK","title":"Bigger buttons on the route card","description":"People on the path with gloves find the Save button hard to hit.","priority":"MEDIUM","requestedBy":"Ana Moreno","categoryLabel":"Design","stage":"REVIEWING","status":"TRIAGED","createdAt":"${at(6)}","updatedAt":"${at(5)}","comments":[]},
  {"id":"r3","type":"TASK","title":"Add the autumn routes","description":"Twelve new routes for the autumn campaign.","priority":"LOW","requestedBy":"Ana Moreno","categoryLabel":"Content","stage":"SCHEDULED","status":"PROMOTED","taskId":"t9","createdAt":"${at(10)}","updatedAt":"${at(8)}"},
  {"id":"r4","type":"BUG","title":"Receipt emails show the wrong currency","description":"Euro orders were showing £.","priority":"HIGH","requestedBy":"Ana Moreno","categoryLabel":"Shop","stage":"DONE","status":"PROMOTED","taskId":"t8","createdAt":"${at(30)}","updatedAt":"${at(22)}",
   "comments":[{"id":"m4","authorKind":"TEAM","authorName":"Kofi Mensah","body":"Fixed and deployed.","createdAt":"${at(22)}"},{"id":"m5","authorKind":"CLIENT","authorName":"Ana Moreno","deleted":true,"createdAt":"${at(21)}"}]}],
"blockers":[
  {"taskId":"b1","title":"Which countries get the spring sale?","blockedReason":"We need the list before the sale banner can be built.","blockedAt":"${at(2)}","category":"Shop"}],
"monitors":{"enabled":true,
  "monitors":[
    {"id":"mo1","name":"Website","type":"HTTP","target":"https://tidewater.example","enabled":true,"environment":"production","status":"UP","checkedAt":"${at(0.003)}","latencyMs":212,"statusCode":200,"intervalMinutes":5,"uptime":{"d1":100,"d7":99.9,"d30":99.8},"avgLatencyMs":224.6,"history":${history(40)},"ssl":{"expiresAt":"${at(-64)}","issuer":"Let’s Encrypt"},"domain":{"name":"tidewater.example","expiresAt":"${at(-210)}"}},
    {"id":"mo2","name":"Shoreline API","type":"HTTP","target":"https://api.tidewater.example/health","enabled":true,"environment":"production","status":"DEGRADED","checkedAt":"${at(0.002)}","latencyMs":1840,"statusCode":200,"intervalMinutes":1,"uptime":{"d1":98.6,"d7":99.4,"d30":99.6},"avgLatencyMs":610,"history":${history(30, slow = 10, down = 1)},"error":"Slower than 1,500 ms"},
    {"id":"mo3","name":"Nightly export","type":"HEARTBEAT","enabled":true,"status":"UP","checkedAt":"${at(0.4)}","intervalMinutes":1440,"uptime":{"d1":100,"d7":100,"d30":96.7},"heartbeat":{"lastPingAt":"${at(0.4)}","lastPingOk":true,"graceMinutes":60}},
    {"id":"mo4","name":"Staging","type":"HTTP","target":"https://staging.tidewater.example","enabled":false,"environment":"staging","status":"UP","checkedAt":"${at(6)}","uptime":{"d1":null,"d7":null,"d30":99.1}}],
  "incidents":[
    {"id":"i1","monitorName":"Shoreline API","kind":"flaky","title":"Shoreline API is slow","status":"INVESTIGATING","startedAt":"${at(0.08)}","acknowledgedAt":"${at(0.06)}","acknowledgedByName":"Inês Duarte",
     "updates":[{"id":"u1","status":"INVESTIGATING","message":"Search queries are slow. Looking at the database.","authorName":"Inês Duarte","createdAt":"${at(0.06)}"}]},
    {"id":"i2","monitorName":"Website","kind":"down","title":"Website was down","status":"RESOLVED","startedAt":"${at(12)}","resolvedAt":"${at(11.98)}",
     "updates":[{"id":"u2","status":"RESOLVED","message":"The certificate renewed and the site came back.","authorName":"Kofi Mensah","createdAt":"${at(11.98)}"}]}]},
"clientPlatforms":{"enabled":true,"platforms":[
  {"id":"pl1","name":"Shoreline for iPhone","platformType":"iOS App Store","url":"https://apps.apple.com/app/id000000000","hasLogins":true,"renewsOn":"${at(-120)}","renewalNote":"Apple Developer Program, paid by Tidewater."},
  {"id":"pl2","name":"Shoreline for Android","platformType":"Google Play","url":"https://play.google.com/store/apps/details?id=example.tidewater","hasLogins":true},
  {"id":"pl3","name":"Website","platformType":"Web","url":"https://tidewater.example","stagingUrl":"https://staging.tidewater.example","repoUrl":"https://github.com/example/tidewater-web","hasLogins":false,
   "links":[{"label":"Admin panel","url":"https://admin.tidewater.example"}]},
  {"id":"pl4","name":"Shoreline API","platformType":"API","url":"https://api.tidewater.example","hasLogins":true}]},
"teamEnabled":true,
"productTeam":[
  {"key":"u4","name":"Priya Shah","avatarUrl":${photo(World.priya)},"profile":{"role":"Product lead","location":"Manchester","tagline":"Keeps the roadmap honest.","about":"Priya has led product at Gitwork for four years, mostly on outdoor and travel apps."}}],
"team":[
  {"key":"u1","name":"Inês Duarte","avatarUrl":${photo(World.ines)},"profile":{"role":"iOS developer","location":"Leeds","tagline":"SwiftUI and maps."}},
  {"key":"u2","name":"Kofi Mensah","avatarUrl":${photo(World.kofi)},"profile":{"role":"Backend developer","location":"Bristol"}},
  {"key":"u3","name":"Tom Ellery","avatarUrl":${photo(World.tom)},"profile":{"role":"Android developer","location":"Remote"}}],
"documents":{"enabled":true,"documents":[
  {"id":"doc1","title":"Brand guidelines","kind":"FILE","fileName":"Tidewater brand guidelines.pdf","fileSize":4200000,"addedAt":"${at(80)}"},
  {"id":"doc2","title":"App designs","kind":"LINK","url":"https://www.figma.com/file/example","host":"figma.com","addedAt":"${at(70)}"},
  {"id":"doc3","title":"Statement of work","kind":"FOUNDRY","url":"/docs/example-token","addedAt":"${at(120)}"},
  {"id":"doc4","title":"Route photography","kind":"FILE","fileName":"Routes.zip","fileSize":88000000,"addedAt":"${at(15)}"}]},
"metrics":{"enabled":true,"source":"analytics","sourceLabel":"Product analytics","period":"${month(1)}","previousPeriod":"${month(2)}","capturedAt":"${at(0.3)}",
  "historyPeriods":["${month(6)}","${month(5)}","${month(4)}","${month(3)}","${month(2)}","${month(1)}"],
  "metrics":[
    {"key":"mau","label":"Monthly active people","value":48210,"previous":44120,"group":"Audience","history":[31000,33500,36900,40100,44120,48210]},
    {"key":"new","label":"New sign-ups","value":6120,"previous":6480,"group":"Audience","history":[4100,4800,5200,5900,6480,6120]},
    {"key":"retention","label":"30-day retention","value":41.5,"unit":"%","previous":39.8,"group":"Audience","history":[35.2,36.1,37.4,38.9,39.8,41.5]},
    {"key":"revenue","label":"Shop revenue","value":28450.5,"unit":"£","money":true,"previous":25100,"group":"Shop","history":[18200,19900,21400,23800,25100,28450.5]},
    {"key":"orders","label":"Orders","value":1204,"previous":1110,"group":"Shop","history":[820,880,960,1040,1110,1204]},
    {"key":"crash","label":"Crash-free sessions","value":99.6,"unit":"%","previous":99.4,"hidden":true,"history":[99.1,99.2,99.3,99.3,99.4,99.6]}],
  "monthToDate":{"period":"${month(0)}","capturedAt":"${at(0.3)}","metrics":[
    {"key":"mau","label":"Active people so far","value":39870},
    {"key":"revenue","label":"Shop revenue so far","value":21730,"unit":"£","money":true}]}},
"meetings":{"enabled":true,"meetings":[
  {"id":"mt1","title":"Spring release planning","startedAt":"${at(5)}","summary":"Agreed the scope of 3.4: offline maps on both platforms, with trip sharing following in 3.5.","decisions":["Offline packs capped at 500 MB","Release on both stores the same day"],
   "actions":[{"id":"a1","title":"Send the list of sale countries","owner":"Ana Moreno","done":false},{"id":"a2","title":"Draft the release notes","owner":"Priya Shah","done":true}]},
  {"id":"mt2","title":"Monthly check-in","startedAt":"${at(33)}","summary":"Numbers are up month on month. Retention is the focus for the new year.","decisions":["Add a retention figure to Metrics"],"actions":[]}]},
"invoicesEnabled":true,
"launchpad":${launchpad()},"insights":{"enabled":true},"costs":{"enabled":false},"estimates":{"enabled":true},"comparisons":{"enabled":false},
"board":{"enabled":true},
"updates":{"enabled":true,"published":2,"latest":{"subject":"Offline maps are with Apple","weekStart":"${monday(0)}","publishedAt":"${at(1)}"}},"support":{"enabled":false},"codeHandover":{"enabled":false},
"roundupEnabled":false,"deliveryEnabled":true,"designSystem":{"name":"Tidewater"},
"courseRequestCounts":{"NEW":3,"SENT":2,"ADDED":2,"REJECTED":1,"total":8},
"timeline":{
  "blocks":[
    {"id":"tb1","name":"Discovery and design","progress":100,"startDate":"${at(90)}","endDate":"${at(60)}","statusCounts":{"BACKLOG":0,"TODO":0,"DOING":0,"IN_REVIEW":0,"UI_DONE":0,"DONE":6},
     "tasks":[{"title":"Route card designs","done":true,"completedAt":"${at(70)}"},{"title":"Offline flow prototype","done":true,"completedAt":"${at(64)}"}]},
    {"id":"tb2","name":"Offline maps","progress":70,"startDate":"${at(55)}","endDate":"${at(-5)}","statusCounts":{"BACKLOG":0,"TODO":1,"DOING":2,"IN_REVIEW":1,"UI_DONE":0,"DONE":6},
     "tasks":[{"title":"Download a region","done":true,"completedAt":"${at(20)}"},{"title":"Packs update over Wi-Fi","done":true,"completedAt":"${at(9)}"},{"title":"Storage settings screen","done":false,"startedAt":"${at(3)}"},{"title":"Fix the blank map after switching tabs","done":false,"startedAt":"${at(2)}"},{"title":"Android parity","done":false}]},
    {"id":"tb3","name":"Trip sharing","progress":0,"startDate":"${at(-5)}","endDate":"${at(-40)}","statusCounts":{"BACKLOG":4,"TODO":2,"DOING":0,"IN_REVIEW":0,"UI_DONE":0,"DONE":0},
     "tasks":[{"title":"Share a trip as a link","done":false},{"title":"Web page for shared trips","done":false}]},
    {"id":"tb4","name":"Spring sale","progress":0,"startDate":"${at(-30)}","endDate":"${at(-50)}","statusCounts":{},"tasks":[]}],
  "milestones":[
    {"id":"ms1","name":"Designs signed off","date":"${at(60)}"},
    {"id":"ms2","name":"3.4 on both stores","date":"${at(-9)}"},
    {"id":"ms3","name":"Trip sharing beta","date":"${at(-45)}"}],
  "unassigned":[{"title":"Update the privacy labels","done":true,"completedAt":"${at(6)}"},{"title":"Brief the support team","done":false}]}}
"""

internal fun launchpad() = """
{"enabled":true,"assigned":true,"templateName":"Mobile app","enabledModules":["store","access"],
"structure":{"modules":[
  {"id":"store","title":"App Stores","alwaysOn":true,"fields":[
    {"id":"l1","type":"checklist_item","label":"Apple Developer account","helper":"In the business’s own name, with Gitwork invited as an admin.","ownedByClient":true},
    {"id":"l2","type":"checklist_item","label":"Google Play Console","ownedByClient":true},
    {"id":"l3","type":"checklist_item","label":"App Store screenshots","ownedByClient":false},
    {"id":"l4","type":"select","label":"Who answers App Store reviews?","options":[{"id":"client","label":"Tidewater"},{"id":"team","label":"Gitwork"}]},
    {"id":"l5","type":"email","label":"Support email shown in the stores"}]},
  {"id":"access","title":"Access","fields":[
    {"id":"l6","type":"checklist_item","label":"Domain and DNS access","helper":"Whoever manages tidewater.example can add us.","ownedByClient":true},
    {"id":"l7","type":"checklist_item","label":"Shop admin login","ownedByClient":true,"custom":true}]},
  {"id":"legal","title":"Legal","alwaysOn":true,"fields":[
    {"id":"l8","type":"legal_doc","label":"Privacy policy","docKey":"privacy"}]}]},
"answers":{"l5":"help@tidewater.example"},
"items":[
  {"itemId":"l1","status":"PROVIDED","link":"https://developer.apple.com/account","updatedAt":"${at(20)}"},
  {"itemId":"l3","status":"PROVIDED","files":[{"id":"lf1","filename":"Screenshots.zip","size":4800000,"uploadedByName":"Priya Shah"}]},
  {"itemId":"l6","status":"NEEDED","note":"Ana is finding out who holds the domain."}],
"docs":[{"docKey":"privacy","title":"Privacy policy","body":"## What we collect\n\nShoreline stores your saved routes and trips.","status":"EDITED"}]}
"""

private val releaseNames = mapOf("r33" to "3.3.2", "r34" to "3.4.0 Offline maps", "r35" to "3.5.0 Trip sharing")

private fun card(id: String, title: String, status: String, release: String?, vararg people: String) = """
{"id":"$id","title":"$title","itemType":"feature","priority":"MEDIUM","status":"$status","release":${release?.let { """{"id":"$it","label":"${releaseNames[it]}"}""" }},"orderKey":1,
"people":[${people.joinToString(",") { string(it) }}]}"""

private fun lane(key: String, label: String, canAdd: Boolean, vararg cards: String) =
    """{"key":"$key","label":"$label","stage":"$key","columnId":null,"canAdd":$canAdd,"groups":[{"releaseId":null,"cards":[${cards.joinToString(",")}]}]}"""

internal fun plan(): String {
    val lanes = listOf(
        lane("BACKLOG", "Backlog", true, card("t10", "Trip photos", "BACKLOG", null)),
        lane("TODO", "To do", true, card("t3", "Share a trip as a link", "TODO", "r35", "Kofi M."), card("t11", "Web page for shared trips", "TODO", "r35"), card("t4", "Android parity", "TODO", "r34", "Tom E.")),
        lane("DOING", "Doing", false, card("t1", "Storage settings screen", "DOING", "r34", "In\u00EAs D.", "Tom E.")),
        lane("IN_REVIEW", "In review", false, card("t2", "Fix the blank map after switching tabs", "IN_REVIEW", "r34", "In\u00EAs D.")),
        lane("DONE", "Done", false, card("t5", "Download a region", "DONE", "r34", "In\u00EAs D."), card("t6", "Packs update over Wi-Fi", "DONE", "r34", "Tom E."), card("t7", "Faster route search", "DONE", "r33", "Kofi M.")),
    ).joinToString(",")
    return """{"enabled":true,"lanes":[$lanes],"releases":[
      {"id":"r34","label":"3.4.0 Offline maps","startDate":"${at(55)}","endDate":"${at(-9)}","cards":5,"done":2},
      {"id":"r35","label":"3.5.0 Trip sharing","startDate":"${at(-10)}","endDate":"${at(-45)}","hidden":true,"cards":2,"done":0},
      {"id":"r33","label":"3.3.2","startDate":"${at(50)}","endDate":"${at(21)}","cards":1,"done":1}],
      "keyDates":[{"id":"k1","title":"Spring sale starts","date":"${at(-30)}","note":null,"imported":false}]}"""
}

private val releases get() = """[{"id":"r34","version":"3.4.0","name":"Offline maps","startDate":"${at(55)}","endDate":"${at(-9)}","timelineHidden":false},
    {"id":"r35","version":"3.5.0","name":"Trip sharing","startDate":"${at(-10)}","endDate":"${at(-45)}","timelineHidden":true},
    {"id":"r33","version":"3.3.2","name":null,"startDate":"${at(50)}","endDate":"${at(21)}","timelineHidden":false}]"""

internal fun courseRequests() = """
[{"id":"cr1","courseName":"Loch Arden Golf Club","country":"Scotland","status":"NEW","notes":"Via the partner API, golfer 1182\nPlays there every weekend.","createdAt":"${at(1)}","updatedAt":"${at(1)}"},
 {"id":"cr2","courseName":"Loch Arden","country":"Scotland","status":"NEW","createdAt":"${at(3)}","updatedAt":"${at(3)}"},
 {"id":"cr3","courseName":"The Loch Arden Golf Course","country":"Scotland","status":"REJECTED","notes":"No scorecard available yet.","createdAt":"${at(9)}","updatedAt":"${at(4)}"},
 {"id":"cr4","courseName":"Pinewood Heath","country":"England","status":"NEW","createdAt":"${at(5)}","updatedAt":"${at(5)}"},
 {"id":"cr5","courseName":"Costa Brava Links","country":"Spain","status":"SENT","sentAt":"${at(6)}","createdAt":"${at(12)}","updatedAt":"${at(6)}"},
 {"id":"cr6","courseName":"Harbour View GC","country":"Ireland","status":"SENT","sentAt":"${at(6)}","createdAt":"${at(14)}","updatedAt":"${at(6)}"},
 {"id":"cr7","courseName":"Meadowbank","country":"England","status":"ADDED","createdAt":"${at(40)}","updatedAt":"${at(20)}"},
 {"id":"cr8","courseName":"Kestrel Downs Golf Centre","country":"Wales","status":"ADDED","createdAt":"${at(44)}","updatedAt":"${at(21)}"}]
"""

internal fun updates() = """
{"clientName":"Tidewater","from":"${at(42)}","readAt":"${at(0.01)}","failed":[],
"state":{
  "inProgress":[{"id":"t1","title":"Storage settings screen","group":"Offline maps","dueDate":"${at(-3)}"},{"id":"t2","title":"Fix the blank map after switching tabs","group":"Offline maps","dueDate":"${at(1)}"}],
  "upNext":[{"id":"t3","title":"Share a trip as a link","group":"Trip sharing","dueDate":null},{"id":"t4","title":"Android parity","group":"Offline maps","dueDate":"${at(-10)}"}],
  "waitingOnClient":[{"id":"b1","title":"Which countries get the spring sale?","need":"The list of countries, so the sale banner can be built.","since":"${at(2)}"}],
  "nextRelease":{"label":"3.4.0","endDate":"${at(-9)}","done":6,"total":10}},
"published":[
  {"id":"pu1","weekStart":"${monday(0)}","subject":"Offline maps are with Apple","body":"Hi Ana,\n\nOffline maps went to Apple for review on Tuesday, with Android following on Friday. The blank-map bug you raised is fixed in the same build.\n\nNext week we start on trip sharing.\n\nPriya","publishedAt":"${at(1)}","publishedBy":"Priya"},
  {"id":"pu2","weekStart":"${monday(4)}","subject":"Designs signed off","body":"Thanks for signing off the route cards. Build starts Monday.","publishedAt":"${at(26)}","publishedBy":"Priya"}],
"weeks":[
  {"start":"${monday(0)}","label":"This week","summary":"2 done · 1 release · 1 request","items":[
    {"id":"w1","kind":"shipped","at":"${at(2)}","title":"3.4.0 sent to Apple","detail":"iOS","group":null,"section":"changelog"},
    {"id":"w2","kind":"done","at":"${at(2)}","title":"Packs update over Wi-Fi","detail":null,"group":"Offline maps","section":"board"},
    {"id":"w3","kind":"done","at":"${at(1)}","title":"Update the privacy labels","detail":null,"group":null,"section":"board"},
    {"id":"w4","kind":"request","at":"${at(1)}","title":"Bigger buttons on the route card","detail":"Feedback","group":null,"section":"intake"}]},
  {"start":"${monday(1)}","label":"Last week","summary":"1 done · 1 outage · 1 blocker","items":[
    {"id":"w5","kind":"started","at":"${at(9)}","title":"Storage settings screen","detail":null,"group":"Offline maps","section":"board"},
    {"id":"w6","kind":"incident","at":"${at(11)}","title":"Website was down","detail":"Back after 3 minutes","group":null,"section":"monitors"},
    {"id":"w7","kind":"blocked","at":"${at(10)}","title":"Which countries get the spring sale?","detail":null,"group":"Shop","section":"board"},
    {"id":"w8","kind":"done","at":"${at(8)}","title":"Download a region","detail":null,"group":"Offline maps","section":"board"}]},
  {"start":"${monday(2)}","label":"${weekLabel(2)}","summary":"Nothing recorded","items":[]},
  {"start":"${monday(3)}","label":"${weekLabel(3)}","summary":"Nothing recorded","items":[]},
  {"start":"${monday(4)}","label":"${weekLabel(4)}","summary":"1 meeting","items":[
    {"id":"w9","kind":"meeting","at":"${at(26)}","title":"Spring release planning","detail":null,"group":null,"section":"meetings"}]}]}
"""

internal fun invoices() = """
{"state":"ok","invoices":[
  {"id":"f1","name":"INV-0142 Tidewater.pdf","number":"INV-0142","date":"${at(8)}","amount":{"minor":1260000,"currency":"GBP"},"path":"2026","mimeType":"application/pdf","size":82000},
  {"id":"f2","name":"INV-0131 Tidewater.pdf","number":"INV-0131","date":"${at(38)}","amount":{"minor":1260000,"currency":"GBP"},"path":"2026","mimeType":"application/pdf","size":81000},
  {"id":"f3","name":"INV-0120 Tidewater.pdf","number":"INV-0120","date":"${at(69)}","amount":{"minor":945000,"currency":"GBP"},"path":"2026","mimeType":"application/pdf","size":79000}]}
"""
