package uk.co.gitwork.foundry.samples

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import uk.co.gitwork.foundry.samples.World.ago
import uk.co.gitwork.foundry.samples.World.day
import uk.co.gitwork.foundry.samples.World.dayAt
import uk.co.gitwork.foundry.samples.World.string
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Backstage, and the approvals Home shows from it. */
fun backstageSamples(request: SampleRequest): String? {
    val scope = request.query["scope"]
    val status = request.query["status"]
    fun month() = YearMonth.of(request.query.getValue("year").toInt(), request.query.getValue("month").toInt())
    request.match("api/backstage/expenses/{}/receipt")?.let { return receipt }
    request.match("api/backstage/leave/{}")?.let { (id) -> return leave.firstOrNull { it.id == id }?.json }
    fun sent(name: String) = Json.parseToJsonElement(request.body).jsonObject[name]?.jsonPrimitive?.contentOrNull
    // What was asked for, handed back as the request or the expense it would have become.
    if (request.match("api/backstage/leave", "POST") != null) return """{"id":"l-new","user":${person(World.me)},"type":"${sent("type")}","startDate":"${sent("startDate")}","endDate":"${sent("endDate")}",
        "halfDayStart":false,"halfDayEnd":false,"countsToAllowance":true,"workingDays":1,"reason":${string(sent("reason"))},"status":"PENDING","createdAt":"${ago(0.0)}"}"""
    if (request.match("api/backstage/expenses", "POST") != null) return """{"id":"e-new","user":${person(World.me)},"amount":${sent("amount")},"currency":"${sent("currency")}","category":"${sent("category")}",
        "vendor":${string(sent("vendor"))},"occurredOn":"${sent("occurredOn")}","notes":null,"hasReceipt":false,"status":"SUBMITTED","createdAt":"${ago(0.0)}"}"""
    return when {
        request.match("api/backstage/leave") != null ->
            leave.filter { (scope == "team" || it.who == World.me) && (status == null || it.status == status) }.joinToString(",", "[", "]") { it.json }
        request.match("api/backstage/expenses") != null ->
            expenses.filter { (scope == "all" || scope == "team" || it.first == World.me) && (status == null || "\"status\":\"$status\"" in it.second) }.joinToString(",", "[", "]") { it.second }
        request.match("api/backstage/allowance") != null -> allowance(request.query["userId"])
        request.match("api/backstage/team") != null ->
            World.people.joinToString(",", "[", "]") { """{"id":"${it.id}","name":${string(it.name)},"avatarUrl":null,"countryCode":"${if (it == World.ines) "PT" else "GB"}","role":"${it.role}"}""" }
        request.match("api/backstage/calendar") != null -> calendar(month())
        request.match("api/backstage/absences") != null -> absences
        request.match("api/backstage/absences/coverable") != null ->
            """[{"clientId":"c-harbour","clientName":"Harbour Health","taskCount":4,"assignedUserIds":["u-amara","u-tom"]},{"clientId":"c-orchard","clientName":"Orchard Lane","taskCount":1,"assignedUserIds":["u-amara"]}]"""
        request.match("api/integrations/slack/channels") != null -> """{"channels":[{"id":"C1","name":"team","isPrivate":false},{"id":"C2","name":"office","isPrivate":false}]}"""
        request.match("api/backstage/alerts") != null -> alerts
        request.match("api/backstage/calendar/connections") != null ->
            """{"selfConnected":true,"members":[{"id":"me","name":"Dana Rowe","isSelf":true},{"id":"u-priya","name":"Priya Shah","isSelf":false},{"id":"u-tom","name":"Tom Ellery","isSelf":false}]}"""
        request.match("api/backstage/calendar/team-events") != null -> events
        request.match("api/backstage/calendar/timeline") != null ->
            """{"blocks":[{"id":"b1","clientId":"c-harbour","clientName":"Harbour Health","name":"Booking rebuild","startDate":"${dayAt(-12)}","endDate":"${dayAt(9)}","progress":62}],
            "milestones":[{"id":"m1","clientId":"c-northwind","clientName":"Northwind Outdoors","name":"Route sharing live","date":"${dayAt(0)}"}]}"""
        else -> null
    }
}

private class Leave(
    val id: String, val who: World.Person, val type: String, val from: Long, val to: Long, val days: Double, val status: String,
    val reason: String? = null, val note: String? = null, val half: Boolean = false,
) {
    private val decided = status == "APPROVED" || status == "REJECTED"
    val json: String get() = """{"id":"$id","user":${person(who)},"type":"$type","startDate":"${dayAt(from)}","endDate":"${dayAt(to)}","halfDayStart":false,"halfDayEnd":$half,
        "countsToAllowance":${type == "ANNUAL"},"workingDays":$days,"reason":${string(reason)},"status":"$status",
        "approvedBy":${if (decided) """{"id":"u-priya","name":"Priya Shah"}""" else "null"},"approvedAt":${if (decided) "\"${dayAt(-6)}\"" else "null"},"rejectionNote":${string(note)},"createdAt":"${ago(200.0)}"}"""
}

private val leave = listOf(
    Leave("l1", World.amara, "ANNUAL", 11, 15, 5.0, "PENDING", "A week away with family."),
    Leave("l2", World.kofi, "OTHER", 6, 6, 0.5, "PENDING", half = true),
    Leave("l3", World.me, "ANNUAL", 18, 22, 5.0, "PENDING", "A few days by the sea."),
    Leave("l4", World.me, "ANNUAL", 40, 44, 5.0, "APPROVED"),
    Leave("l5", World.me, "ANNUAL", 30, 30, 1.0, "REJECTED", note = "It\u2019s the week of the Tidewater launch. Could you take the Monday after?"),
    Leave("l6", World.me, "SICK", -60, -59, 2.0, "APPROVED"),
    Leave("l7", World.tom, "ANNUAL", 0, 4, 3.0, "APPROVED"),
    Leave("l8", World.ines, "ANNUAL", 5, 8, 3.0, "APPROVED"),
    Leave("l9", World.priya, "UNPAID", -120, -118, 3.0, "CANCELLED"),
)

private val expenses by lazy {
    fun expense(id: String, who: World.Person, amount: Double, vendor: String?, category: String, day: Long, status: String, receipt: Boolean = true, currency: String = "GBP", notes: String? = null, note: String? = null) = who to
        """{"id":"$id","user":${person(who)},"amount":$amount,"currency":"$currency","category":"$category","vendor":${string(vendor)},"occurredOn":"${dayAt(day)}","notes":${string(notes)},
        "hasReceipt":$receipt,"receiptResolved":${status != "SUBMITTED"},"status":"$status","reviewedBy":${if (status == "SUBMITTED") "null" else """{"id":"u-priya","name":"Priya Shah"}"""},
        "reviewedAt":${if (status == "SUBMITTED") "null" else "\"${dayAt(-2)}\""},"reviewNote":${string(note)},"createdAt":"${ago(70.0)}"}"""
    listOf(
        expense("e1", World.priya, 64.2, "Avanti West Coast", "TRAVEL", -3, "SUBMITTED", notes = "Workshop at Harbour Health"),
        expense("e2", World.tom, 118.0, "Mill Lane Hotel", "ACCOMMODATION", -9, "APPROVED"),
        expense("e3", World.me, 23.4, "The Corner Cafe", "MEALS", -1, "SUBMITTED", receipt = false),
        expense("e4", World.me, 12.0, "Fontshop", "SOFTWARE", -14, "APPROVED", currency = "USD"),
        expense("e5", World.me, 48.99, null, "EQUIPMENT", -33, "REIMBURSED"),
        expense("e6", World.me, 31.5, "Harbour Taxis", "TRAVEL", -36, "REJECTED", note = "This one was already on the hotel bill."),
    )
}

private fun person(who: World.Person) = """{"id":"${who.id}","name":${string(who.name)},"avatarUrl":null}"""

private fun allowance(user: String?): String {
    val (allocated, used, pending) = when (user) {
        null, "me" -> Triple(25.0, 9.5, 5.0)
        "u-amara" -> Triple(25.0, 12.0, 5.0)
        "u-tom" -> Triple(28.0, 28.5, 0.0)
        else -> Triple(25.0, 7.0, 0.0)
    }
    val year = LocalDate.now().year
    return """{"year":$year,"periodStart":"$year-01-01","periodEnd":"$year-12-31","fromStartDate":false,"isDefaultAllowance":${allocated == 25.0},"allocated":$allocated,"used":$used,"pending":$pending,"remaining":${allocated - used}}"""
}

private val absences by lazy {
    """[{"id":"x1","userId":"u-kofi","userName":"Kofi Mensah","userAvatarUrl":null,"date":"${dayAt(0)}","endDate":"${dayAt(1)}","kind":"ILL","note":"Back as soon as I can.","createdByName":"Priya Shah",
    "slackChannelName":"#team","slackPosted":true,"coverUserId":"u-ines","coverUserName":${string(World.ines.name)},"coverClientName":"Juniper Studio","coverActive":true}]"""
}

private val alerts by lazy {
    fun who(person: World.Person) = """{"id":"${person.id}","name":${string(person.name)}}"""
    """{"windowDays":30,"alerts":[{"kind":"conflict","date":"${dayAt(5)}","users":[${who(World.ines)},${who(World.kofi)}]},
    {"kind":"holiday","name":"New Year\u2019s Day","country":"GB","date":"${dayAt(8)}","affectedMembers":[${World.people.joinToString(",", transform = ::who)}]},
    {"kind":"holiday","name":"Epiphany","country":"PT","date":"${dayAt(13)}","affectedMembers":[${who(World.ines)}]},
    {"kind":"leave","user":${who(World.tom)},"type":"ANNUAL","startDate":"${dayAt(0)}","endDate":"${dayAt(4)}"},
    {"kind":"leave","user":${who(World.ines)},"type":"ANNUAL","startDate":"${dayAt(5)}","endDate":"${dayAt(8)}"}]}"""
}

private val events by lazy {
    fun at(day: Long, hour: Int, minute: Int = 0) = LocalDate.now().plusDays(day).atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant()
    """{"events":[{"id":"g1","userId":"me","userName":"Dana Rowe","summary":"Weekly catch-up with Harbour Health","start":"${at(0, 10)}","end":"${at(0, 10, 45)}","allDay":false,"meetLink":"https://meet.example.com/abc","outOfOffice":false},
    {"id":"g2","userId":"me","userName":"Dana Rowe","summary":"Team day","start":"${day(2)}","end":"${day(3)}","allDay":true,"meetLink":null,"outOfOffice":false}]}"""
}

private fun calendar(month: YearMonth): String {
    val today = LocalDate.now()
    val first = month.atDay(1)
    val monday = first.minusDays((first.dayOfWeek.value - 1).toLong())
    val holidays = mapOf(12 to 25 to "Christmas Day", 12 to 28 to "Boxing Day (substitute day)", 1 to 1 to "New Year\u2019s Day")
    fun oneDay(date: LocalDate): String {
        val off = leave.filter { it.status == "APPROVED" && date in today.plusDays(it.from)..today.plusDays(it.to) }.joinToString(",") {
            """{"leaveRequestId":"${it.id}","userId":"${it.who.id}","userName":${string(it.who.name)},"type":"${it.type}","halfDayStart":false,"halfDayEnd":false,"isHalfDayHere":false}"""
        }
        val holiday = holidays[date.monthValue to date.dayOfMonth]?.let { """{"date":"$date","name":${string(it)},"type":"bank","country":"GB"}""" }.orEmpty()
        return """{"date":"$date","holidays":[$holiday],"leave":[$off]}"""
    }
    val weeks = (0L..5L).joinToString(",") { week -> (0L..6L).joinToString(",", "[", "]") { oneDay(monday.plusDays(week * 7 + it)) } }
    return """{"year":${month.year},"month":${month.monthValue},"weeks":[$weeks],"members":[],"holidayCountries":["GB","PT"]}"""
}

/** A till receipt, drawn. */
private val receipt by lazy {
    val bitmap = Bitmap.createBitmap(600, 760, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 40, 44); textSize = 34f }
    listOf("AVANTI WEST COAST", "", "Leeds to London", "Standard return", "", "Fare                       53.50", "VAT                         10.70", "TOTAL                    64.20", "", "Thank you").forEachIndexed { row, line ->
        canvas.drawText(line, 48f, 90f + row * 64, ink)
    }
    "data:image/png;base64," + Base64.encodeToString(ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), Base64.NO_WRAP)
}
