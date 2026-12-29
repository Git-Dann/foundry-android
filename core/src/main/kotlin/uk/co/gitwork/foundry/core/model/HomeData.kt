package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.NullsLeftOut
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import java.time.Instant
import java.time.ZoneOffset

// The data behind Home's blocks. Each block reads the route its web card reads, so the figures
// match HQ (`components/dashboard/hq-today-band.tsx`). Only the fields Home shows are decoded: the
// full task lives with the Work tab.

/** A client task as Home shows it: the thing, its client and its state. */
@Serializable
data class HomeTask(
    val id: String,
    val title: String,
    /** BACKLOG, TODO, DOING, IN_REVIEW or DONE (UI_DONE reads as IN_REVIEW on the server). */
    val status: String,
    val dueDate: Timestamp? = null,
    val client: ClientRef,
    val priority: String? = null,
) {
    @Serializable data class ClientRef(val id: String, val name: String, val slug: String)

    val isDone: Boolean get() = status == "DONE"

    /** Due before today (the server's day is the UTC date of [dueDate]). */
    fun isOverdue(now: Instant = Instant.now()): Boolean =
        dueDate != null && !isDone && dueDate.utcDay() < now.utcDay()

    val statusLabel: String get() = when (status) {
        "BACKLOG" -> "Backlog"
        "TODO" -> "To do"
        "DOING" -> "In progress"
        "IN_REVIEW", "UI_DONE" -> "In review"
        "DONE" -> "Done"
        else -> inWords(status)
    }

    /** The task on the web, for "Open on the web". */
    val webPath: String get() = "/app/portal/${client.slug}/tasks?task=$id"

    private fun Instant.utcDay() = atOffset(ZoneOffset.UTC).toLocalDate()
}

/** The server's `FULL_TIME` as "Full time". */
internal fun inWords(value: String): String = value.replace('_', ' ').lowercase().replaceFirstChar(Char::uppercase)

/** `GET /api/tasks/attention?mine=1`: the Desk's overdue and in-progress work. */
@Serializable
data class TaskAttention(
    val overdue: List<HomeTask>,
    val overdueCount: Int,
    val doing: List<HomeTask>,
    val dueSoonCount: Int,
    val doingCount: Int,
)

/** `GET /api/tasks/standup`: the person's own day (the developer's "My day"). */
@OptIn(ExperimentalSerializationApi::class)
@KeepGeneratedSerializer
@Serializable(with = MyDayReader::class)
data class MyDay(
    val update: Update,
    val isMonday: Boolean = false,
    /** "This week", from the tasks due in it: a starting point the person edits. */
    val suggestedWeekPlan: String? = null,
    val doing: List<HomeTask> = emptyList(),
    val done: List<HomeTask> = emptyList(),
    val upcoming: List<HomeTask> = emptyList(),
    /** Planned, unassigned work on the person's clients: what to pick up before starting new work. */
    val fromPlanTotal: Int = 0,
    /**
     * What the update will carry. The lists above leave subtasks out and the post doesn't, so the
     * preview reads this. Null from an older server.
     */
    val posting: Posting? = null,
) {
    @Serializable
    data class Posting(val doing: List<HomeTask> = emptyList(), val done: List<HomeTask> = emptyList())

    @Serializable
    data class Update(
        val amPushedAt: Timestamp? = null,
        val pmPushedAt: Timestamp? = null,
        val weekPlan: String? = null,
        val note: String? = null,
    ) {
        fun sentAt(phase: StandupPhase): Instant? = if (phase == StandupPhase.MORNING) amPushedAt else pmPushedAt
    }

    /** One heading of the update and the tasks under it. */
    data class Group(val title: String, val tasks: List<HomeTask>)

    /**
     * What the update will say, grouped as the server posts it (web `lib/standup-preview.ts`): the
     * morning is in progress then in review; the evening leads with what was done today.
     */
    fun groups(phase: StandupPhase): List<Group> {
        val doing = posting?.doing ?: doing
        val done = posting?.done ?: done
        val (review, active) = doing.partition { it.status == "IN_REVIEW" || it.status == "UI_DONE" }
        val all = when (phase) {
            StandupPhase.MORNING -> listOf(Group("In progress", active), Group("In review", review))
            StandupPhase.EVENING -> listOf(Group("Done today", done), Group("In review", review), Group("Still in progress", active))
        }
        return all.filter { it.tasks.isNotEmpty() }
    }

    /** The clients the update mentions, by name. */
    fun clients(phase: StandupPhase): List<HomeTask.ClientRef> =
        groups(phase).flatMap { it.tasks }.map { it.client }.distinctBy { it.id }.sortedWith(compareBy(TextRules.byName) { it.name })

    /**
     * Whether there's anything to send once the clients switched off are [left] out. Every client left
     * out is never sent: Foundry reads "no clients" as all of them, and would post to each one.
     */
    fun canSend(phase: StandupPhase, left: Set<String>, weekPlan: String?): Boolean {
        val clients = clients(phase)
        return if (clients.isEmpty()) !weekPlan.isNullOrBlank() else clients.any { it.id !in left }
    }
}

@OptIn(ExperimentalSerializationApi::class)
internal object MyDayReader : NullsLeftOut<MyDay>(MyDay.generatedSerializer())

enum class StandupPhase(val key: String, val title: String) { MORNING("AM", "Morning"), EVENING("PM", "Evening") }

/** What sending an update came to: how many client channels it reached, and any that refused it. */
@Serializable
data class StandupResult(
    val amPushedAt: Timestamp? = null,
    val pmPushedAt: Timestamp? = null,
    val weekPlan: String? = null,
    val note: String? = null,
    val posted: Int? = null,
    val slackFailures: List<String>? = null,
) {
    val update: MyDay.Update get() = MyDay.Update(amPushedAt, pmPushedAt, weekPlan, note)

    /** Said plainly, as the web does: posting nowhere is not "sent". */
    val summary: String get() {
        val posted = posted ?: 0
        return when {
            !slackFailures.isNullOrEmpty() ->
                "Posted to $posted. Couldn\u2019t post to ${slackFailures.joinToString("; ")}. Check Foundry is in that channel."
            posted == 0 -> "Saved. There was nothing to post to a client channel."
            else -> "Posted to $posted ${if (posted == 1) "channel" else "channels"}."
        }
    }

    val isClean: Boolean get() = (posted ?: 0) > 0 && slackFailures.isNullOrEmpty()
}

/** `GET /api/tasks/rollup`: today's standups across the team. */
@Serializable
data class StandupRoster(val allPushed: Boolean, val devs: List<Person>) {
    @Serializable
    data class Person(
        val user: User,
        val amPushedAt: Timestamp? = null,
        val pmPushedAt: Timestamp? = null,
        val doingCount: Int,
        val doneCount: Int,
    ) {
        @Serializable data class User(val id: String, val name: String, val avatarUrl: String? = null)
    }

    val morningCount: Int get() = devs.count { it.amPushedAt != null }
    val eveningCount: Int get() = devs.count { it.pmPushedAt != null }
}

/** `GET /api/pulse/stats`: the workspace's scans at a glance. */
@Serializable
data class PulseStats(
    val totalScans: Int,
    val completedScans: Int,
    val avgHealthScore: Double? = null,
    val awaitingFollowUp: Int,
    val totalCriticalGaps: Int,
    val healthTiers: Tiers,
) {
    @Serializable
    data class Tiers(val green: Int, val amber: Int, val red: Int) {
        val total: Int get() = green + amber + red
    }
}

/** A leave request waiting on an approver (`GET /api/backstage/leave?scope=team&status=PENDING`). */
@Serializable
data class LeaveRequest(
    val id: String,
    val user: Person,
    /** ANNUAL, SICK, UNPAID or OTHER. */
    val type: String,
    val startDate: Timestamp,
    val endDate: Timestamp,
    val workingDays: Double,
    val reason: String? = null,
    val status: String,
) {
    @Serializable data class Person(val id: String, val name: String, val avatarUrl: String? = null)

    val typeLabel: String get() = when (type) {
        "ANNUAL" -> "Annual leave"
        "SICK" -> "Sick leave"
        "UNPAID" -> "Unpaid leave"
        else -> "Leave"
    }
}

/** An expense claim waiting for review (`GET /api/backstage/expenses?scope=team&status=SUBMITTED`). */
@Serializable
data class ExpenseClaim(
    val id: String,
    val user: LeaveRequest.Person,
    val amount: Double,
    val currency: String,
    /** TRAVEL, EQUIPMENT, SOFTWARE, MEALS, ACCOMMODATION or OTHER. */
    val category: String,
    val vendor: String? = null,
    val occurredOn: Timestamp,
    val notes: String? = null,
    val hasReceipt: Boolean,
    val status: String,
) {
    /** What it was for: the vendor, else the category. */
    val title: String get() = vendor?.takeIf { it.isNotBlank() } ?: inWords(category)
}

object HomeApi {
    /** The caller's own overdue and in-progress tasks. */
    fun myTaskAttention(): Endpoint<TaskAttention> = get("api/tasks/attention", "mine" to "1")
    fun myDay(): Endpoint<MyDay> = get("api/tasks/standup")

    /** Posts the update to the clients' Slack channels. No clients means every one it mentions. */
    fun sendStandup(phase: StandupPhase, note: String?, weekPlan: String?, clientIds: List<String>?): Endpoint<StandupResult> =
        send(HttpMethod.POST, "api/tasks/standup", StandupBody(phase.key, weekPlan, note, clientIds))

    /** Takes today's update back out of Slack. */
    fun retractStandup(phase: StandupPhase): Endpoint<StandupResult> =
        request(HttpMethod.DELETE, "api/tasks/standup", "phase" to phase.key)

    fun standupRoster(): Endpoint<StandupRoster> = get("api/tasks/rollup")
    fun pulseStats(): Endpoint<PulseStats> = get("api/pulse/stats")
    fun leaveToApprove(): Endpoint<List<LeaveRequest>> = get("api/backstage/leave", "scope" to "team", "status" to "PENDING")
    fun expensesToReview(): Endpoint<List<ExpenseClaim>> = get("api/backstage/expenses", "scope" to "team", "status" to "SUBMITTED")

    /** Ticks a client task off (`PATCH /api/tasks/{id}`), or puts it back. */
    fun setTaskStatus(id: String, status: String): Endpoint<Empty> = send(HttpMethod.PATCH, "api/tasks/$id", mapOf("status" to status))

    fun decideLeave(id: String, approve: Boolean, note: String? = null): Endpoint<Empty> =
        send(HttpMethod.POST, "api/backstage/leave/$id/${if (approve) "approve" else "reject"}", DecisionBody(note = note))

    fun reviewExpense(id: String, approve: Boolean, note: String? = null): Endpoint<Empty> =
        send(HttpMethod.POST, "api/backstage/expenses/$id/review", DecisionBody(if (approve) "APPROVED" else "REJECTED", note))

    @Serializable
    private data class StandupBody(val phase: String, val weekPlan: String?, val note: String?, val clientIds: List<String>?)

    @Serializable
    private data class DecisionBody(val status: String? = null, val note: String?)
}
