package uk.co.gitwork.foundry.samples

import org.json.JSONObject
import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.dayAt
import uk.co.gitwork.foundry.samples.World.string
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.sin

/** Recordings Foundry has written up, one it's still writing and one it couldn't. */
fun noteSamples(request: SampleRequest): String? {
    received(request)?.let { return it }
    if (request.match("api/recordings") != null) {
        return (made + notes).joinToString(",", """{"recordings":[""", """],"clients":[${World.clients.joinToString(",") { """{"id":"${it.id}","name":"${it.name}","slug":"${it.slug}"}""" }}]}""") { it.json }
    }
    if (request.match("api/recordings/{}/ask", "POST") != null) {
        return """{"answer":"You agreed two things:\n\n- **Reminders** go out by text the day before.\n- Paying at the desk waits until February.\n\nPriya is sending the new wording on Friday."}"""
    }
    request.match("api/recordings/{}/audio")?.let { return tone }
    val (id) = request.match("api/recordings/{}") ?: return null
    val note = (made + notes).firstOrNull { it.id == id } ?: return null
    return """{"recording":${note.json.dropLast(1)},"summaryError":${string("Dispatch was busy.".takeIf { note.status == "ERROR" })},
        "decisions":${if (note.id == "n1") """["Reminders go out by text the day before an appointment.","Paying at the desk waits until February."]""" else "[]"},
        "analysis":${if (note.id == "n1") analysis else "null"},
        "actionItems":${if (note.id == "n1") actions else "[]"},
        "transcriptData":[${(note.said ?: lines).joinToString(",") { (voice, at, text) -> """{"speaker":"${names[voice]}","voice":"SPEAKER_0$voice","text":${string(text)},"startTime":$at,"endTime":${at + 6}}""" }}],
        "bookmarks":${if (note.id == "n1") """[{"at":21500,"words":"Then reminders come first. A text the day before, with a link to move it."},{"at":182000,"words":null}]""" else "[]"},
        "osUpload":{"id":"up-$id","audioDeleteAfter":"${dayAt(29)}","audioDeletedAt":${if (note.hours > 700) "\"${ago(1.0)}\"" else "null"}}}}"""
}

/** Takes in a recording made while pretending, so the whole way from the microphone to a note can be walked. */
private fun received(request: SampleRequest): String? {
    if (request.match("api/recordings/uploads", "POST") != null) {
        val new = JSONObject(request.body)
        val id = new.getString("clientRecordingId")
        if (made.none { it.id == id }) made += Recorded(id, new.optString("title"), 0.0, (new.getLong("durationMs") / 60_000).toInt(), "AWAITING_TRANSCRIPT", null, null, emptyList())
        return """{"uploadId":"$id","receivedSegments":[]}"""
    }
    request.match("api/recordings/uploads/{}/complete", "POST")?.let { (id) -> return """{"uploadId":"$id","recordingId":"$id"}""" }
    request.match("api/recordings/uploads/{}/transcript", "POST")?.let { (id) ->
        val segments = JSONObject(request.body).getJSONArray("segments")
        val turns = JSONObject(request.body).getJSONArray("turns")
        val said = List(segments.length()) { index ->
            val at = segments.getJSONObject(index).getDouble("start")
            val turn = (0 until turns.length()).map(turns::getJSONObject).lastOrNull { it.getDouble("start") <= at }
            Triple(turn?.getString("speaker")?.takeLast(1)?.toInt() ?: 0, at, segments.getJSONObject(index).getString("text"))
        }
        made.replaceAll { if (it.id == id) Recorded(id, it.title, it.hours, it.minutes, if (said.isEmpty()) "NO_TRANSCRIPT" else "SUMMARISED", "A sample summary. The words under Transcript are what this phone heard.".takeIf { said.isNotEmpty() }, null, said) else it }
        return "{}"
    }
    request.match("api/recordings/{}", "PATCH")?.let { (id) -> if (JSONObject(request.body).has("bookmarks") && made.any { it.id == id }) return "{}" }
    return null
}

private val made = CopyOnWriteArrayList<Recorded>()

private class Recorded(val id: String, val title: String, val hours: Double, val minutes: Int, val status: String, val summary: String?, val client: World.Client?, val said: List<Triple<Int, Double, String>>? = null) {
    val json get() = """{"id":"$id","title":${string(title)},"startedAt":"${ago(hours)}","durationMs":${minutes * 60_000},"status":"$status","summary":${string(summary)},
        "client":${client?.let { """{"id":"${it.id}","name":"${it.name}","slug":"${it.slug}"}""" } ?: "null"}}"""
}

private val notes by lazy {
    listOf(
        Recorded("n0", "Voice note, this morning", 0.3, 2, "TRANSCRIBED", null, null),
        Recorded(
            "n1", "Booking app check-in", 3.0, 4, "SUMMARISED",
            "The booking app is on track for the pilot. Patients keep missing appointments, so reminders go out by text the day before.\n\nPaying at the desk needs a new card reader and waits until February.",
            World.client("harbour-health"),
        ),
        Recorded("n2", "Ideas for the winter range page", 26.0, 6, "SUMMARISED", "Lead with the jackets, not the sale. Short films do better than stills, so ask for three.", null),
        Recorded("n3", "Tide tables: what the sailors said", 27.5, 41, "SUMMARISED", "Everyone wants the tables to work with no signal. Two people asked for a widget.", World.client("tidewater")),
        Recorded("n4", "Interview, second round", 75.0, 52, "ERROR", null, null),
        Recorded("n5", "Meter readings workshop", 900.0, 64, "SUMMARISED", "Readings come in by photo. The old form stays for people without a smartphone.", World.client("beacon-energy")),
    )
}

private val names = listOf("Dana", "Priya", "Speaker 3")

private val lines = listOf(
    Triple(0, 0.6, "Shall we start with the pilot? It goes live in two clinics on the twelfth."),
    Triple(1, 8.0, "Both clinics are ready. The one thing they keep raising is people not turning up."),
    Triple(1, 15.5, "It\u2019s about one in seven at the moment."),
    Triple(0, 21.0, "Then reminders come first. A text the day before, with a link to move it."),
    Triple(2, 29.4, "Could they pay from the same link?"),
    Triple(0, 34.0, "Not for this one. Paying at the desk needs the new card reader, and that\u2019s February."),
    Triple(1, 43.2, "Fine by me. I\u2019ll send the new wording over on Friday."),
    Triple(2, 50.0, "And I\u2019ll ask the clinics which numbers they text from."),
)

private val actions = """[
    {"id":"a1","title":"Send the reminder wording","text":"Priya will send the new wording for the text reminders on Friday.","owner":"Priya","dueDate":"${dayAt(2)}","done":false},
    {"id":"a2","title":"Ask the clinics which numbers they text from","text":"Ask both clinics which numbers they text from.","owner":null,"dueDate":null,"done":false},
    {"id":"a3","title":"Confirm the pilot date","text":"Confirm the pilot date","owner":"Dana","dueDate":null,"done":true}]"""

private val analysis = """{"people":[{"name":"Dana","role":null},{"name":"Priya","role":null}],"dates":[{"date":null,"text":"The twelfth","what":"The pilot goes live in two clinics"}],
    "followUps":[{"text":"Look at paying at the desk again in February."}],"openQuestions":[{"text":"Do reminders also go to carers?"}]}"""

/** Four minutes of a quiet, wavering hum: enough to try the player with. */
private val tone by lazy {
    val rate = 8_000
    val sound = ByteArray(rate * 240) { (128 + 24 * sin(2 * PI * 220 * it / rate) * sin(2 * PI * it / (rate * 3.0))).toInt().toByte() }
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + sound.size).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(rate).putInt(rate).putShort(1).putShort(8).put("data".toByteArray()).putInt(sound.size).array()
    "data:audio/wav;base64," + Base64.getEncoder().encodeToString(header + sound)
}
