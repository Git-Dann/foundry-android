@file:OptIn(ExperimentalSerializationApi::class)

package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.SkippingListSerializer
import uk.co.gitwork.foundry.core.api.TimestampSerializer
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.upload
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.floor

// Backstage: leave, expenses and who's off (web `src/app/api/backstage`, shapes in
// `src/types/backstage.ts`, which says it is the contract for the web and the apps alike).

/**
 * A calendar day, not an instant. On the wire it's UTC midnight ("2026-12-24T00:00:00.000Z") or a
 * bare day ("2026-12-24"); only the date part is read, so a day never slips to the one before for
 * someone west of Greenwich. Sent as a bare day.
 */
typealias Day = @Serializable(with = DaySerializer::class) LocalDate

object DaySerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("FoundryDay", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())

    /** A day that can't be read is a long time ago, so one bad row never fails the list. */
    override fun deserialize(decoder: Decoder): LocalDate = BackstageDay.date(decoder.decodeString()) ?: BackstageDay.UNREADABLE
}

// Leave

/** Named as the server names them. */
@Serializable
enum class LeaveType(val label: String) {
    ANNUAL("Annual leave"),
    SICK("Sick"),
    UNPAID("Unpaid leave"),
    OTHER("Leave");

    /**
     * New requests count towards the allowance for annual leave only, as the server defaults
     * (`src/lib/leave-allowance.ts`); the person can change it either way.
     */
    val countsByDefault: Boolean get() = this == ANNUAL
}

@Serializable
enum class LeaveStatus { PENDING, APPROVED, REJECTED, CANCELLED }

@Serializable
data class BackstagePerson(val id: String, val name: String, val avatarUrl: String? = null)

/** A person named on a decision: who approved or reviewed it. */
@Serializable
data class BackstageDecider(val id: String, val name: String)

@Serializable
data class BackstageLeave(
    val id: String,
    val user: BackstagePerson,
    val type: LeaveType,
    val startDate: Day,
    val endDate: Day,
    val halfDayStart: Boolean,
    val halfDayEnd: Boolean,
    val countsToAllowance: Boolean,
    /** Weekends and the person's bank holidays left out; a half day is 0.5. */
    val workingDays: Double,
    val reason: String? = null,
    val status: LeaveStatus,
    val approvedBy: BackstageDecider? = null,
    val approvedAt: Day? = null,
    val rejectionNote: String? = null,
    val createdAt: String,
)

/** A new request. */
@Serializable
data class LeaveDraft(
    val type: LeaveType,
    val startDate: Day,
    val endDate: Day,
    val halfDayStart: Boolean,
    val halfDayEnd: Boolean,
    val reason: String?,
    val countsToAllowance: Boolean,
    /** Someone else's leave, filed for them by an approver; null for the person's own. */
    val userId: String? = null,
)

/**
 * A change to a request: `PATCH /api/backstage/leave/[id]` (`leaveRequestUpdateSchema`). Only
 * what changed goes up. The person may change their own request while it's PENDING; once it has
 * been decided only an approver may, and their own only as an Admin (`updateLeaveRequest`).
 */
@Serializable
data class LeavePatch(
    val type: LeaveType? = null,
    val startDate: Day? = null,
    val endDate: Day? = null,
    val halfDayStart: Boolean? = null,
    val halfDayEnd: Boolean? = null,
    /** Empty clears the note. */
    val reason: String? = null,
    val countsToAllowance: Boolean? = null,
) {
    val isEmpty: Boolean get() = this == LeavePatch()

    companion object {
        /**
         * What differs between the request as it was and as it is now. The dates and both half days
         * are one span: if any of them changed all four go up, so the server never pairs a new date
         * with a half day kept from the old one.
         */
        fun between(original: LeaveDraft, draft: LeaveDraft): LeavePatch {
            val moved = draft.startDate != original.startDate || draft.endDate != original.endDate ||
                draft.halfDayStart != original.halfDayStart || draft.halfDayEnd != original.halfDayEnd
            return LeavePatch(
                type = draft.type.takeIf { it != original.type },
                startDate = draft.startDate.takeIf { moved },
                endDate = draft.endDate.takeIf { moved },
                halfDayStart = draft.halfDayStart.takeIf { moved },
                halfDayEnd = draft.halfDayEnd.takeIf { moved },
                reason = if (draft.reason != original.reason) draft.reason.orEmpty() else null,
                countsToAllowance = draft.countsToAllowance.takeIf { it != original.countsToAllowance },
            )
        }
    }
}

/** The person's holiday year: `GET /api/backstage/allowance`. */
@Serializable
data class LeaveAllowance(
    val year: Int,
    val periodStart: Day,
    val periodEnd: Day,
    val fromStartDate: Boolean,
    /** True when they have no figure of their own and get the business's default. */
    val isDefaultAllowance: Boolean? = null,
    val allocated: Double,
    /** Approved leave this holiday year, in working days. */
    val used: Double,
    /** Waiting for a decision. Not taken off [remaining], so a refusal frees nothing up. */
    val pending: Double,
    val remaining: Double,
)

// Expenses

@Serializable
enum class ExpenseCategory(val label: String) {
    TRAVEL("Travel"),
    EQUIPMENT("Equipment"),
    SOFTWARE("Software"),
    MEALS("Meals"),
    ACCOMMODATION("Accommodation"),
    OTHER("Other"),
}

/** REIMBURSED is paid back. */
@Serializable
enum class ExpenseStatus { SUBMITTED, APPROVED, REJECTED, REIMBURSED }

@Serializable
data class BackstageExpense(
    val id: String,
    val user: BackstagePerson,
    val amount: Double,
    val currency: String,
    val category: ExpenseCategory,
    val vendor: String? = null,
    val occurredOn: Day,
    val notes: String? = null,
    val hasReceipt: Boolean,
    /** Reviewed: only a small copy of the receipt is kept. */
    val receiptResolved: Boolean? = null,
    val status: ExpenseStatus,
    val reviewedBy: BackstageDecider? = null,
    val reviewedAt: Day? = null,
    val reviewNote: String? = null,
    val createdAt: String,
) {
    /** The receipt image, behind the person's token (`GET …/receipt`). */
    val receiptPath: String get() = "/api/backstage/expenses/${pathSegment(id)}/receipt"
}

@Serializable
data class ExpenseDraft(
    val amount: Double,
    val currency: String,
    val category: ExpenseCategory,
    val vendor: String?,
    val occurredOn: Day,
    val notes: String?,
    /** Someone else's expense, filed for them by a reviewer; null for the person's own. */
    val userId: String? = null,
)

/**
 * A change to an expense: `PATCH /api/backstage/expenses/[id]` (`expenseUpdateSchema`). Only
 * what changed goes up, and only while it's SUBMITTED (`updateExpense`). The receipt is
 * replaced separately, through [BackstageApi.uploadReceipt].
 */
@Serializable
data class ExpensePatch(
    val amount: Double? = null,
    val currency: String? = null,
    val category: ExpenseCategory? = null,
    /** Empty clears it. */
    val vendor: String? = null,
    val occurredOn: Day? = null,
    /** Empty clears them. */
    val notes: String? = null,
) {
    val isEmpty: Boolean get() = this == ExpensePatch()

    companion object {
        fun between(original: ExpenseDraft, draft: ExpenseDraft) = ExpensePatch(
            amount = draft.amount.takeIf { it != original.amount },
            currency = draft.currency.takeIf { it != original.currency },
            category = draft.category.takeIf { it != original.category },
            vendor = if (draft.vendor != original.vendor) draft.vendor.orEmpty() else null,
            occurredOn = draft.occurredOn.takeIf { it != original.occurredOn },
            notes = if (draft.notes != original.notes) draft.notes.orEmpty() else null,
        )
    }
}

// Who's off

@Serializable
data class BackstageMember(
    val id: String,
    val name: String,
    val avatarUrl: String? = null,
    /** ISO-3166 alpha-2: whose bank holidays this person gets. */
    val countryCode: String,
    val role: String? = null,
) {
    /** A client's login, not one of the team (`isExternalRole`). */
    val isExternal: Boolean get() = role == "GUEST"
}

@Serializable
data class BackstageHoliday(
    val date: Day,
    val name: String,
    /** public · bank · religious · observance · school. Only public and bank holidays are days off. */
    val type: String,
    val country: String,
) {
    val isDayOff: Boolean get() = type == "public" || type == "bank"
}

/**
 * The team calendar for a month: `GET /api/backstage/calendar?year&month`, six weeks of days
 * from the Monday on or before the 1st, with approved leave and holidays on each.
 */
@Serializable
data class TeamCalendarMonth(
    val year: Int,
    val month: Int,
    val weeks: List<List<CalendarDay>>,
    /** People with leave this month, with their pictures. */
    val members: List<BackstageMember>,
    /** Countries whose holidays are on it ("GB", "PK"). */
    val holidayCountries: List<String>? = null,
) {
    @Serializable
    data class CalendarDay(val date: Day, val holidays: List<BackstageHoliday>, val leave: List<Bar>)

    @Serializable
    data class Bar(
        val leaveRequestId: String,
        val userId: String,
        val userName: String,
        /** The person's own type for them and approvers; OTHER for everyone else. */
        val type: LeaveType,
        val halfDayStart: Boolean,
        val halfDayEnd: Boolean,
        /** Only half of this particular day. */
        val isHalfDayHere: Boolean? = null,
    )
}

/**
 * Someone marked out: ill, away, at an appointment or working from home. Not leave: it isn't
 * approved and never touches the allowance.
 */
@Serializable
data class BackstageAbsence(
    val id: String,
    val userId: String,
    val userName: String,
    val userAvatarUrl: String? = null,
    /** The first day. */
    val date: Day,
    /** The last day, inclusive; null for one day. */
    val endDate: Day? = null,
    /** A plain text column on the server; read it through [what]. */
    val kind: String,
    val note: String? = null,
    val createdByName: String? = null,
    val slackChannelName: String? = null,
    val slackPosted: Boolean? = null,
    val coverUserId: String? = null,
    val coverUserName: String? = null,
    val coverClientName: String? = null,
    val coverActive: Boolean? = null,
) {
    @Serializable
    enum class Kind(val label: String) {
        AWAY("Away"),
        // Foundry's own word is "Ill", which a sans serif draws as three near-identical strokes.
        ILL("Off sick"),
        WFH("Working from home"),
        APPOINTMENT("Appointment"),
    }

    /** A kind the app doesn't know reads as Away. */
    val what: Kind get() = Kind.entries.firstOrNull { it.name == kind } ?: Kind.AWAY
    val label: String get() = what.label
    val start: LocalDate get() = date
    val end: LocalDate get() = endDate?.takeIf { it != BackstageDay.UNREADABLE } ?: start

    /** "Ana is covering Halden", while the cover is running. */
    val cover: String?
        get() {
            if (coverActive != true || coverUserName == null) return null
            return if (coverClientName != null) "$coverUserName is covering $coverClientName" else "$coverUserName is covering"
        }
}

/**
 * Marking someone out: `POST /api/backstage/absences` (`absenceInputSchema`). Anyone may mark
 * themselves; someone else, or any cover, takes an approver (`markAbsence`).
 */
@Serializable
data class AbsenceDraft(
    val userId: String,
    val kind: BackstageAbsence.Kind,
    val note: String? = null,
    val date: Day,
    /** The last day; null for one day. */
    val endDate: Day? = null,
    val channelId: String? = null,
    val channelName: String? = null,
    /** A cover needs both: who, and the one client they pick up. */
    val coverUserId: String? = null,
    val coverClientId: String? = null,
)

/** A client someone has open tasks on, so a cover can pick it up. */
@Serializable
data class CoverableClient(
    val clientId: String,
    val clientName: String,
    val taskCount: Int,
    /** Already on this client: covering it would list them there twice. */
    val assignedUserIds: List<String>,
)

/** A Slack channel an absence can be announced in. Admins only, on the server. */
@Serializable
data class BackstageChannel(val id: String, val name: String, val isPrivate: Boolean)

@Serializable
data class BackstageChannels(val channels: List<BackstageChannel>)

// Coming up

/** What to plan around in the next few weeks: `GET /api/backstage/alerts`. */
@Serializable
data class StaffingAlerts(
    val windowDays: Int,
    /** An alert of a kind this version doesn't know is left out, not a failure of the whole list. */
    @Serializable(with = StaffingAlertListSerializer::class)
    val alerts: List<StaffingAlert>,
)

@Serializable
@JsonClassDiscriminator("kind")
sealed interface StaffingAlert {
    val id: String

    @Serializable
    data class Person(val id: String, val name: String)

    @Serializable
    @SerialName("leave")
    data class Leave(val user: Person, val type: LeaveType, val startDate: Day, val endDate: Day) : StaffingAlert {
        override val id: String get() = "leave-${user.id}-$startDate-$endDate"
    }

    @Serializable
    @SerialName("holiday")
    data class Holiday(val name: String, val country: String, val date: Day, val affectedMembers: List<Person>) : StaffingAlert {
        override val id: String get() = "holiday-$country-$date-$name"
    }

    /** Two or more people off on the same working day. */
    @Serializable
    @SerialName("conflict")
    data class Clash(val date: Day, val users: List<Person>) : StaffingAlert {
        override val id: String get() = "clash-$date"
    }
}

internal object StaffingAlertListSerializer : SkippingListSerializer<StaffingAlert>(StaffingAlert.serializer())

// What else is on the calendar

/** Who has a Google calendar the team calendar can show: `GET …/calendar/connections`. */
@Serializable
data class CalendarConnections(val selfConnected: Boolean, val members: List<Member>) {
    @Serializable
    data class Member(val id: String, val name: String, val isSelf: Boolean)
}

/** Something in a teammate's Google calendar. A colleague's private event arrives as "Busy". */
@Serializable
data class TeamEvent(
    val id: String,
    val userId: String,
    val userName: String,
    val summary: String,
    /** A time, or a bare day for an all-day event. Read it through [startsAt]. */
    val start: String,
    val end: String,
    val allDay: Boolean,
    val meetLink: String? = null,
    val outOfOffice: Boolean,
) {
    /** An all-day event starts at midnight where the phone is. */
    fun startsAt(zone: ZoneId = ZoneId.systemDefault()): Instant? = moment(start, zone)
    fun endsAt(zone: ZoneId = ZoneId.systemDefault()): Instant? = moment(end, zone)

    /**
     * The days it touches here. Google's all-day end is the day after the last, and an event that
     * ends at midnight isn't on the next day.
     */
    fun days(zone: ZoneId = ZoneId.systemDefault()): List<LocalDate> {
        val from = startsAt(zone) ?: return emptyList()
        val until = maxOf(from, endsAt(zone) ?: from)
        val first = from.atZone(zone).toLocalDate()
        val last = if (until > from) until.minusSeconds(1).atZone(zone).toLocalDate() else first
        return BackstageDay.span(first, last, limit = 90)
    }

    private fun moment(text: String, zone: ZoneId): Instant? =
        if (allDay) BackstageDay.date(text)?.atStartOfDay(zone)?.toInstant() else TimestampSerializer.parse(text)
}

@Serializable
data class TeamEvents(val events: List<TeamEvent>)

/** Dated work and milestones from every client's plan, for Admins: `GET …/calendar/timeline`. */
@Serializable
data class ClientTimeline(val blocks: List<Block>, val milestones: List<Milestone>) {
    @Serializable
    data class Block(
        val id: String,
        val clientId: String,
        val clientName: String,
        val name: String,
        val startDate: Day,
        val endDate: Day,
        /** 0 to 100, from its tasks. */
        val progress: Double,
    ) {
        /** Whether it runs on this day. */
        fun covers(day: LocalDate): Boolean = day in startDate..endDate
    }

    @Serializable
    data class Milestone(val id: String, val clientId: String, val clientName: String, val name: String, val date: Day)
}

// Days

/** What Backstage works out about calendar days. */
object BackstageDay {
    /** What a day the server sent and the app couldn't read becomes. */
    val UNREADABLE: LocalDate = LocalDate.of(1, 1, 1)

    /** "2026-12-24" or "2026-12-24T00:00:00.000Z" → 24 December, wherever the phone is. */
    fun date(text: String): LocalDate? = runCatching { LocalDate.parse(text.take(10)) }.getOrNull()

    /** Every day from one to the other, both included. */
    fun span(start: LocalDate, end: LocalDate, limit: Int = 400): List<LocalDate> =
        generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.take(limit).toList()

    fun isWeekend(date: LocalDate): Boolean = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY

    /**
     * The server's `computeWorkingDays` (src/server/backstage.ts): weekdays that aren't a day off,
     * less half a day for each half-day end that falls on one; a single day with either half-day
     * flag is half a day.
     */
    fun workingDays(start: LocalDate, end: LocalDate, halfDayStart: Boolean, halfDayEnd: Boolean, daysOff: Set<LocalDate>): Double {
        val working = span(start, end, limit = 800).map { !isWeekend(it) && it !in daysOff }
        var count = working.count { it }.toDouble()
        if (count <= 0) return 0.0
        if (working.size == 1) return if (halfDayStart || halfDayEnd) count - 0.5 else count
        if (halfDayStart && working.first()) count -= 0.5
        if (halfDayEnd && working.last()) count -= 0.5
        return count.coerceAtLeast(0.0)
    }

    /** The next day that isn't a weekend or a day off, after [date]. */
    fun nextWorkingDay(date: LocalDate, daysOff: Set<LocalDate>): LocalDate {
        val ahead = (1L..30L).map { date.plusDays(it) }
        return ahead.firstOrNull { !isWeekend(it) && it !in daysOff } ?: ahead.last()
    }
}

/** A number of days as people say it: "3", "2½", "0.5" never. */
val Double.daysText: String
    get() {
        if (this < 0) return "\u2212" + (-this).daysText
        val whole = floor(this)
        val half = this - whole >= 0.5
        if (whole == 0.0 && half) return "½"
        return if (half) "${whole.toInt()}½" else "${whole.toInt()}"
    }

// Endpoints

object BackstageApi {
    /** [scope] is me, or team for an approver (`backstage.approve`); team is refused to anyone else. */
    fun leaveRequests(scope: String = "me", status: LeaveStatus? = null, limit: Int = 100): Endpoint<List<BackstageLeave>> =
        get("api/backstage/leave", "scope" to scope, "limit" to "$limit", "status" to status?.name)

    /** One request: the person's own, or anyone's for an approver. */
    fun leaveRequest(id: String): Endpoint<BackstageLeave> = get("api/backstage/leave/${pathSegment(id)}")

    fun requestLeave(draft: LeaveDraft): Endpoint<BackstageLeave> = send(HttpMethod.POST, "api/backstage/leave", draft)

    /** Changes a request; answers the request as it now stands, its working days counted again. */
    fun editLeave(id: String, patch: LeavePatch): Endpoint<BackstageLeave> =
        send(HttpMethod.PATCH, "api/backstage/leave/${pathSegment(id)}", patch)

    /** Cancels a pending or approved request (the server sets it CANCELLED). */
    fun cancelLeave(id: String): Endpoint<BackstageLeave> = request(HttpMethod.DELETE, "api/backstage/leave/${pathSegment(id)}")

    fun approveLeave(id: String, note: String? = null): Endpoint<BackstageLeave> =
        send(HttpMethod.POST, "api/backstage/leave/${pathSegment(id)}/approve", DecisionBody(note))

    fun rejectLeave(id: String, note: String? = null): Endpoint<BackstageLeave> =
        send(HttpMethod.POST, "api/backstage/leave/${pathSegment(id)}/reject", DecisionBody(note))

    /** The person's own, or somebody else's for an approver or HR. */
    fun leaveAllowance(userId: String? = null): Endpoint<LeaveAllowance> = get("api/backstage/allowance", "userId" to userId)

    /**
     * Whole days a holiday year, 0 to 366; null puts them back on the business's default. The server
     * tells "no figure" (null) from "nothing sent", so the null has to be written.
     */
    fun setLeaveAllowance(userId: String, days: Int?): Endpoint<LeaveAllowance> =
        send(HttpMethod.PATCH, "api/backstage/members/${pathSegment(userId)}/allowance", buildJsonObject { put("annualLeaveDays", days) })

    /** Whether someone may approve leave. Admins only. The team list doesn't say who already can. */
    fun setLeaveApprover(userId: String, canApprove: Boolean): Endpoint<Empty> =
        send(HttpMethod.PATCH, "api/backstage/members/${pathSegment(userId)}/permission", mapOf("canApprove" to canApprove))

    /** Needs `backstage.expenses` (or Super Admin). `all` is everyone's, for whoever reviews them. */
    fun expenses(scope: String = "me", status: ExpenseStatus? = null, limit: Int = 50): Endpoint<List<BackstageExpense>> =
        get("api/backstage/expenses", "scope" to scope, "limit" to "$limit", "status" to status?.name)

    fun addExpense(draft: ExpenseDraft): Endpoint<BackstageExpense> = send(HttpMethod.POST, "api/backstage/expenses", draft)

    /** Changes an expense while it's still SUBMITTED. */
    fun editExpense(id: String, patch: ExpensePatch): Endpoint<BackstageExpense> =
        send(HttpMethod.PATCH, "api/backstage/expenses/${pathSegment(id)}", patch)

    /** Only while it's still SUBMITTED. */
    fun deleteExpense(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/backstage/expenses/${pathSegment(id)}")

    /**
     * A JPEG receipt, as the `file` part the route reads (2 MB at most). Replaces any receipt
     * already there, while the expense is still SUBMITTED.
     */
    fun uploadReceipt(expenseId: String, jpeg: ByteArray): Endpoint<BackstageExpense> =
        upload(HttpMethod.POST, "api/backstage/expenses/${pathSegment(expenseId)}/receipt", jpeg, "file", "receipt.jpg", "image/jpeg")

    /** APPROVED, REJECTED or REIMBURSED; not for the person's own expense. */
    fun reviewExpense(id: String, status: ExpenseStatus, note: String? = null): Endpoint<BackstageExpense> =
        send(HttpMethod.POST, "api/backstage/expenses/${pathSegment(id)}/review", ReviewBody(status, note))

    fun team(): Endpoint<List<BackstageMember>> = get("api/backstage/team")

    /** [month] is 1 to 12. */
    fun teamCalendar(year: Int, month: Int): Endpoint<TeamCalendarMonth> =
        get("api/backstage/calendar", "year" to "$year", "month" to "$month")

    fun todayAbsences(): Endpoint<List<BackstageAbsence>> = get("api/backstage/absences")

    /** Everyone's over a month's six weeks, as the calendar shows them. */
    fun absences(year: Int, month: Int): Endpoint<List<BackstageAbsence>> =
        get("api/backstage/absences", "year" to "$year", "month" to "$month")

    /** Marking the same first day again replaces it. */
    fun markAbsence(draft: AbsenceDraft): Endpoint<BackstageAbsence> = send(HttpMethod.POST, "api/backstage/absences", draft)

    /** Takes the cover back off the tasks and the client, keeping the absence. Approvers only. */
    fun endCover(absenceId: String): Endpoint<BackstageAbsence> =
        request(HttpMethod.POST, "api/backstage/absences/${pathSegment(absenceId)}/end-cover")

    /** Clears an absence, ending any cover with it. Your own; anyone else's, or one with a cover, takes an approver. */
    fun removeAbsence(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/backstage/absences/${pathSegment(id)}")

    fun coverableClients(userId: String): Endpoint<List<CoverableClient>> = get("api/backstage/absences/coverable", "userId" to userId)

    /** Admins only; refused when Slack isn't connected. */
    fun slackChannels(): Endpoint<BackstageChannels> = get("api/integrations/slack/channels")

    /** The next [days] days, 1 to 90. */
    fun staffingAlerts(days: Int = 30): Endpoint<StaffingAlerts> = get("api/backstage/alerts", "window" to "$days")

    fun calendarConnections(): Endpoint<CalendarConnections> = get("api/backstage/calendar/connections")

    fun teamEvents(year: Int, month: Int, userIds: Collection<String>): Endpoint<TeamEvents> =
        get("api/backstage/calendar/team-events", "year" to "$year", "month" to "$month", "userIds" to userIds.sorted().joinToString(","))

    /** Admins only. */
    fun clientTimeline(year: Int, month: Int): Endpoint<ClientTimeline> =
        get("api/backstage/calendar/timeline", "year" to "$year", "month" to "$month")

    @Serializable private data class DecisionBody(val note: String?)
    @Serializable private data class ReviewBody(val status: ExpenseStatus, val note: String?)
}

/** An id as one step of a path: a slash in it can't lead to another route. */
private fun pathSegment(id: String): String = id.toByteArray().joinToString("") { byte ->
    val char = byte.toInt().toChar()
    if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "!$&'()*+,-.:=@_~") "$char" else "%%%02X".format(byte)
}
