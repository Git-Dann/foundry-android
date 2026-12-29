package uk.co.gitwork.foundry.samples

import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.string
import java.time.LocalDate

/** How Atlas answers the pretend person. The pictures change these to show it away, or a fuller business. */
object AtlasSample {
    var isOnline = true
    /** Clients beyond the usual six. */
    var more = 0
}

private val extra = listOf(
    "Alder Physio", "Birch & Co", "Cobalt Labs", "Driftwood", "Elm Street", "Fathom", "Gable Homes", "Heron", "Iris Optics", "Jetty",
    "Kestrel", "Larkspur", "Maple Dental", "Nimbus", "Oakfield", "Pebble", "Quill Press", "Rowan Travel",
)

internal fun atlasSamples(request: SampleRequest): String? {
    if (request.match("api/v1/atlas", "POST") == null) return null
    fun has(action: String) = "\"action\":\"$action\"" in request.body
    return when {
        has("directory") -> directory()
        has("year") -> year(withMail = true)
        has("flow") -> year(withMail = false)
        has("ask") -> answer
        has("folder") -> if ("\"folder\":\"\"" in request.body) folder else """{"state":"folder","limited":false,"items":[]}"""
        else -> """{"state":"unavailable"}"""
    }
}

private fun directory(): String {
    class Flow(val created: Int, val done: Int, val open: Int)
    val flows = listOf(Flow(31, 19, 42), Flow(22, 24, 17), Flow(9, 9, 6), Flow(18, 11, 28), Flow(4, 7, 3), Flow(12, 12, 14))
    val known = World.clients.mapIndexed { index, client -> Triple(client.slug, client.name, flows[index]) }
    val others = extra.take(AtlasSample.more).mapIndexed { index, name -> Triple("extra-$index", name, Flow(index % 6, index % 5, 1 + index % 8)) }
    return """{"state":"directory","online":${AtlasSample.isOnline},"through":"${ago(0.0)}","limited":false,"sources":["meeting","wiki","page","task","document","slack","drive"],"clients":[${
        (known + others).joinToString(",") { (slug, name, flow) -> """{"slug":"$slug","name":${string(name)},"created":${flow.created},"done":${flow.done},"open":${flow.open},"linked":true}""" }
    }]}"""
}

private fun year(withMail: Boolean): String {
    val month = LocalDate.now().withDayOfMonth(1)
    val created = listOf(0, 0, 24, 38, 41, 52, 47, 63, 71, 66, 84, 58)
    val done = listOf(0, 0, 12, 30, 44, 46, 51, 55, 64, 72, 69, 61)
    val months = (0..11).joinToString(",") { index ->
        val start = month.minusMonths(11L - index)
        """{"start":"$start","until":"${if (index == 11) LocalDate.now() else start.plusMonths(1)}","mail":${if (withMail) 320 + index * 37 % 190 else null},"created":${created[index]},"done":${done[index]},"clients":${3 + index / 3}}"""
    }
    return """{"state":"ready","year":{"through":"${LocalDate.now()}","boards":6,"months":[$months]}}"""
}

private val answer by lazy {
    """{"state":"ready","sources":[
{"type":"meeting","date":"${ago(70.0)}","title":"Weekly catch-up","text":"We agreed the saved cards fix goes out first, and the new booking form waits until the clinic list is signed off."},
{"type":"slack","date":"${ago(28.0)}","title":"harbour-health","text":"The clinic list is nearly there. Two addresses still to confirm."},
{"type":"wiki","date":"${ago(300.0)}","title":"Launch plan","text":"Phase two opens booking to every clinic once the first four have run for a fortnight."}]}"""
}

private val folder = """{"state":"folder","limited":false,"items":[{"name":"Contracts","id":"f1","kind":"folder"},{"name":"Designs","id":"f2","kind":"folder"},
{"name":"Clinic list","kind":"sheet"},{"name":"Launch plan","kind":"doc"},{"name":"Kick-off deck","kind":"slides"},{"name":"Brand guide.pdf","kind":"pdf"}]}"""
