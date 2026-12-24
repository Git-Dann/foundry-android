package uk.co.gitwork.foundry.samples

import uk.co.gitwork.foundry.core.model.Dispatch
import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.day
import uk.co.gitwork.foundry.samples.World.string

/** Dispatch's brief, its chats, and an answer that proposes something. */
fun dispatchSamples(request: SampleRequest): String? = when {
    request.match("api/dispatch/brief") != null -> brief(request.query["clientSlug"].orEmpty())
    request.match("api/dispatch/conversations") != null -> conversations
    request.match("api/dispatch/conversations/{}") != null -> conversation
    request.match("api/dispatch/chat", "POST") != null -> answer
    request.match("api/dispatch/actions/{}", "POST") != null ->
        if ("\"cancel\"" in request.body) """{"status":"cancelled","message":""}""" else """{"status":"done","message":"Task created","taskIds":["t9"]}"""
    else -> null
}

private fun brief(slug: String): String? {
    val client = World.client(slug)
    if (client == null && slug != Dispatch.COMPANY_SLUG) return null
    if (slug == "orchard-lane") return """{"client":{"slug":"$slug","name":"Orchard Lane"},"stats":[],"needsYou":[],"nothingMine":"Nothing on Orchard Lane is assigned to you.",
        "team":null,"unassigned":2,"focus":null,"week":"0 done, 2 new in the last 7 days","suggestions":[
        {"id":"assign","title":"Who should take the unassigned work?","reason":"2 open tasks with nobody on them","prompt":"Suggest who should pick up the unassigned tasks."}]}"""
    return """{"client":{"slug":"${client?.slug ?: Dispatch.COMPANY_SLUG}","name":${string(client?.name ?: "Whole company")}},"stats":[
        {"key":"open","value":"14","label":"yours open","tone":"neutral","prompt":"What are my open tasks, most urgent first?"},
        {"key":"week","value":"5","label":"this week","tone":"brand","prompt":"What are my tasks this week?"},
        {"key":"attention","value":"2","label":"need a look","tone":"warning","prompt":"Which of my tasks are overdue, stuck or blocked?"},
        {"key":"release","value":"2.4","label":"ships in 6 days","tone":"neutral","prompt":"Where is release 2.4 up to?"}],
        "needsYou":[
        {"id":"t1","title":"Checkout fails on saved cards","clientSlug":"harbour-health","reason":"Overdue 2 days","tone":"danger"},
        {"id":"t2","title":"Route sharing for walkers","clientSlug":"northwind-outdoors","reason":"Waiting on the client","tone":"warning"},
        {"id":"t3","title":"Tidy the booking emails","clientSlug":"harbour-health","reason":"In review","tone":"neutral"}],
        "nothingMine":null,"team":null,"unassigned":3,"focus":null,"week":"9 done, 6 new in the last 7 days","suggestions":[
        {"id":"unstick","title":"Get \u201CCheckout fails on saved cards\u201D moving","reason":"In progress for 6 days","prompt":"What is holding up the checkout fix?"},
        {"id":"release-notes","title":"Release notes for 2.4","reason":"Ships Tuesday \u00B7 11 of 14 done","prompt":"Write client-friendly release notes for 2.4."},
        {"id":"changed","title":"What\u2019s changed this week?","reason":"9 done, 6 new in the last 7 days","prompt":"What has changed in the last 7 days?"}]}"""
}

private val conversations by lazy {
    fun chat(id: String, client: String, title: String?, hours: Double) = """{"id":"$id","clientId":"$client","title":${string(title)},"updatedAt":"${ago(hours)}"}"""
    val chats = listOf(
        chat("d1", "c-harbour", "What\u2019s left before the booking release?", 1.5),
        chat("d2", "", "Who has room for new work next week?", 22.0),
        chat("d3", "c-northwind", "Draft a reply about the shipping copy", 49.0),
        chat("d4", "c-tidewater", null, 170.0),
    )
    """{"available":true,"company":true,"conversations":${chats.joinToString(",", "[", "]")}}"""
}

const val DISPATCH_ANSWER = "Three things are left before **2.4** ships on Tuesday:\n\n" +
    "1. [Checkout fails on saved cards](/app/portal/harbour-health/tasks?task=t1) is still open, with **Amara**.\n" +
    "2. The booking emails are in review.\n3. Nobody has checked the prices.\n\nThe first one is the risk. Do you want a task for the price check?"

private val conversation by lazy {
    val harbour = World.client("harbour-health")!!
    """{"id":"d1","title":"What\u2019s left before the booking release?","client":{"id":"${harbour.id}","slug":"${harbour.slug}","name":"${harbour.name}"},"timeline":[
    {"type":"question","text":"What\u2019s left before the booking release?","at":"${ago(1.6)}","pictures":0},
    {"type":"answer","text":${string(DISPATCH_ANSWER)},"at":"${ago(1.58)}"},
    {"type":"question","text":"Yes please, for Friday","at":"${ago(1.55)}","pictures":0},
    {"type":"action","id":"a1","kind":"create_tasks","title":"Create a task on Harbour Health","lines":["Check the prices on the booking page \u00B7 you \u00B7 due ${day(2)}"],"status":"done","message":"Task created","at":"${ago(1.5)}"},
    {"type":"answer","text":"Done. It\u2019s on the board, due Friday.","at":"${ago(1.49)}"}]}"""
}

private fun event(name: String, data: String) = "event: $name\ndata: $data\n\n"

private val answer by lazy {
    event("conversation", """{"id":"d9"}""") + event("status", """{"text":"Reading the board"}""") +
        DISPATCH_ANSWER.chunked(24).joinToString("") { event("text", """{"delta":${string(it)}}""") } +
        event(
            "sources",
            """[{"kind":"task","id":"t1","label":"Checkout fails on saved cards","href":"/app/portal/harbour-health/tasks?task=t1"},
            {"kind":"release","id":"r24","label":"Release 2.4","href":"/app/portal/harbour-health/wiki#releases"},{"kind":"meeting","id":"m1","label":"Weekly, 16 Dec","href":null}]""".replace("\n", ""),
        ) +
        event("action", """{"id":"a9","kind":"create_tasks","title":"Create a task on Harbour Health","lines":["Check the prices on the booking page \u00B7 you (suggested: Tom) \u00B7 due ${day(2)}","Your client will see this."]}""") +
        event("done", "{}")
}
