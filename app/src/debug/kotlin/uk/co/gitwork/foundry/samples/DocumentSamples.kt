package uk.co.gitwork.foundry.samples

import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.dayAt
import uk.co.gitwork.foundry.samples.World.string

/** The library, and a document's page: who's read it, signed it and said something about it. */
fun documentSamples(request: SampleRequest): String? {
    val (id) = listOf(
        "api/proposals/{}", "api/documents/{}/analytics", "api/documents/{}/comments", "api/documents/{}/versions", "api/documents/{}/signature-requests",
    ).firstNotNullOfOrNull { request.match(it) } ?: return when {
        request.match("api/proposals") != null -> documents.joinToString(",", """{"proposals":[""", "]}") { it.json }
        request.match("api/documents/{}/comments", "POST") != null ->
            """{"comment":{"id":"new","authorKind":"WORKSPACE","authorName":"Dana Rowe","authorUserId":"me","body":"Thanks, all done.","status":"OPEN","createdAt":"${ago(0.0)}"}}"""
        request.match("api/documents/{}/share", "POST") != null -> """{"isShared":true,"shareToken":"sample-share-token-0000","url":"/docs/sample-share-token-0000"}"""
        request.match("api/documents/{}/share", "DELETE") != null -> """{"isShared":false,"shareToken":"sample-share-token-0000","url":null}"""
        request.match("api/documents/{}/suite-payment", "PATCH") != null ->
            """{"payment":{"dueAt":"${dayAt(17)}","paidAt":${if ("true" in request.body) "\"${ago(0.0)}\"" else "null"}}}"""
        request.match("api/proposals/bulk", "POST") != null -> """{"results":[]}"""
        else -> null
    }
    val document = documents.firstOrNull { it.id == id } ?: return null
    return when {
        request.path == "api/proposals/$id" -> """{"proposal":{"version":"v1.2","createdAt":"${ago(document.hours + 144)}","updatedAt":"${ago(document.hours)}",
            "status":"${document.status}","isShared":${document.isShared},"shareToken":"sample-share-token-0000"}}"""
        request.path.endsWith("/analytics") -> if (document.isShared) views(document) else """{"analytics":{"totalViews":0,"uniqueVisitors":0,"recentVisits":[]}}"""
        request.path.endsWith("/comments") -> if (document.isShared) comments else """{"comments":[]}"""
        request.path.endsWith("/versions") -> if (document.status == "DRAFT") """{"versions":[]}""" else versions
        else -> if (document.kind == "SLA") signing else """{"requests":[]}"""
    }
}

private class Document(
    val id: String, val title: String, val client: String?, val status: String, val hours: Double, val owner: World.Person, val number: String?,
    val kind: String, val access: String, val star: Boolean = false, val payment: String = "null",
) {
    val isShared get() = status in setOf("SENT", "ACCEPTED", "DECLINED")
    val json get() = """{"id":"$id","title":${string(title)},"clientName":${string(client)},"status":"$status","updatedAt":"${ago(hours)}","ownerName":${string(owner.name)},
        "documentNumber":${string(number)},"documentType":"$kind","access":"$access","isFavorite":$star,"payment":$payment}"""
}

private val documents by lazy {
    listOf(
        Document("d1", "Booking app proposal", "Harbour Health", "SENT", 1.2, World.me, "PROP-2026-031", "PROPOSAL", "owner"),
        Document("d2", "December invoice", "Northwind Outdoors", "SENT", 25.0, World.amara, "DOC-2026-112", "PRESS", "workspace", payment = """{"dueAt":"${dayAt(17)}","paidAt":null}"""),
        Document("d8", "November invoice", "Tidewater", "SENT", 70.0, World.me, "DOC-2026-104", "PRESS", "owner", payment = """{"dueAt":"${dayAt(-6)}","paidAt":null}"""),
        Document("d3", "Support and maintenance agreement for the member app", "Northwind Outdoors", "ACCEPTED", 96.0, World.me, "SLA-2026-008", "SLA", "workspace", star = true),
        Document("d4", "Kick-off notes", "Harbour Health", "DRAFT", 290.0, World.priya, null, "BRIEF", "shared"),
        Document("d5", "Studio introduction", null, "APPROVED", 480.0, World.amara, null, "DECK", "workspace"),
        Document("d9", "Timetable rebuild", "Beacon Energy", "IN_REVIEW", 600.0, World.tom, "SOW-2026-014", "SOW", "workspace"),
        Document("d6", "Offline maps change order", "Tidewater", "DECLINED", 1150.0, World.me, "CO-2026-004", "CO", "owner"),
        Document("d7", "Old website scope", "Tidewater", "ARCHIVED", 4800.0, World.me, "SOW-2026-001", "SOW", "owner"),
    )
}

private fun views(document: Document) = """{"analytics":{"totalViews":5,"uniqueVisitors":2,"firstViewedAt":"${ago(72.0)}","lastViewedAt":"${ago(2.4)}","avgDurationMs":184000,
    "sharedAt":"${ago(96.0)}","acceptedAt":${if (document.status == "ACCEPTED") "\"${ago(24.0)}\"" else "null"},"declinedAt":${if (document.status == "DECLINED") "\"${ago(24.0)}\"" else "null"},
    "recentVisits":[
    {"id":"v1","createdAt":"${ago(2.4)}","durationMs":252000,"visitorLabel":"Leeds, GB","device":"desktop","browser":"Chrome"},
    {"id":"v2","createdAt":"${ago(29.0)}","durationMs":41000,"visitorLabel":"Leeds, GB","device":"mobile","browser":"Chrome"},
    {"id":"v3","createdAt":"${ago(72.0)}","durationMs":null,"visitorLabel":"Anonymous","device":"desktop","browser":"Firefox"}]}}"""

private val comments get() = """{"comments":[
    {"id":"c1","parentId":null,"authorKind":"PUBLIC","authorName":"Mia Hart","body":"Could the first phase start a week later? We\u2019re closed until the 11th.","status":"OPEN","createdAt":"${ago(48.0)}",
     "replies":[{"id":"c2","parentId":"c1","authorKind":"WORKSPACE","authorName":"Dana Rowe","authorUserId":"me","body":"Yes, that\u2019s fine. I\u2019ll move the dates.","status":"OPEN","createdAt":"${ago(43.0)}"}]},
    {"id":"c3","parentId":null,"authorKind":"WORKSPACE","authorName":"Priya Shah","authorUserId":"u-priya","body":"Checked the timeline against the board.","status":"RESOLVED","createdAt":"${ago(72.0)}","replies":[]}]}"""

private val versions get() = """{"versions":[
    {"id":"n2","version":"v1.2","changelog":"Moved the first phase back a week","createdAt":"${ago(30.0)}"},
    {"id":"n1","version":"v1.1","changelog":null,"createdAt":"${ago(200.0)}"}]}"""

private val signing get() = """{"requests":[{"id":"r1","status":"SENT","sentAt":"${ago(72.0)}","completedAt":null,"signers":[
    {"id":"s1","name":"Mia Hart","role":"Client","status":"SIGNED","signedAt":"${ago(24.0)}"},{"id":"s2","name":"Dana Rowe","role":"Supplier","status":"PENDING","signedAt":null}]}]}"""
