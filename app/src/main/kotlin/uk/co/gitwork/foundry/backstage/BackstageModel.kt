package uk.co.gitwork.foundry.backstage

import uk.co.gitwork.foundry.ui.offersUndo
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.AbsenceDraft
import uk.co.gitwork.foundry.core.model.BackstageAbsence
import uk.co.gitwork.foundry.core.model.BackstageApi
import uk.co.gitwork.foundry.core.model.BackstageDay
import uk.co.gitwork.foundry.core.model.BackstageDecider
import uk.co.gitwork.foundry.core.model.BackstageExpense
import uk.co.gitwork.foundry.core.model.BackstageLeave
import uk.co.gitwork.foundry.core.model.BackstageMember
import uk.co.gitwork.foundry.core.model.BackstagePerson
import uk.co.gitwork.foundry.core.model.ExpenseDraft
import uk.co.gitwork.foundry.core.model.ExpensePatch
import uk.co.gitwork.foundry.core.model.ExpenseStatus
import uk.co.gitwork.foundry.core.model.LeaveAllowance
import uk.co.gitwork.foundry.core.model.LeaveDraft
import uk.co.gitwork.foundry.core.model.LeavePatch
import uk.co.gitwork.foundry.core.model.LeaveStatus
import uk.co.gitwork.foundry.core.model.LeaveType
import uk.co.gitwork.foundry.core.model.StaffingAlert
import uk.co.gitwork.foundry.core.model.TeamCalendarMonth
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.ui.Loadable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/**
 * Backstage for one person: their holiday and leave, their expenses, who's off and, for an approver,
 * what's waiting on them. Every request and expense is kept once, by its id, and each list is a
 * filter over them, so a change made anywhere shows everywhere. Each part loads on its own; one that
 * didn't is named ([missing]) rather than left looking empty.
 *
 * Who may do what follows the server's own checks (src/server/backstage.ts, absences.ts).
 */
class BackstageModel(private val app: AppModel) : ViewModel() {
    private val api = app.api
    val userId: String get() = app.me?.id ?: app.user?.id.orEmpty()

    /** Claiming expenses and reviewing everyone else's are one grant on the server. */
    val canClaimExpenses: Boolean get() = app.can("backstage.expenses")
    val canApproveLeave: Boolean get() = app.can("backstage.approve")
    /** May sign off their own leave, and say who else approves it. */
    val isAdmin: Boolean get() = app.me?.isAdmin == true
    /** Whoever approves leave, and HR. */
    val canManageAllowances: Boolean get() = canApproveLeave || app.can("hr.manage")

    private val leaveById = mutableStateMapOf<String, BackstageLeave>()
    private val expensesById = mutableStateMapOf<String, BackstageExpense>()
    private val absencesById = mutableStateMapOf<String, BackstageAbsence>()
    val balances = mutableStateMapOf<String, LeaveAllowance>()
    /** Months of the team calendar, for who's off, the days off and the calendar itself. */
    val months = mutableStateMapOf<YearMonth, TeamCalendarMonth>()

    /** Whether the page itself has loaded: it stands on the person's own leave. */
    var state by mutableStateOf<Loadable<Unit>>(Loadable.Loading)
        private set
    var team by mutableStateOf<List<BackstageMember>>(emptyList())
        private set
    var alerts by mutableStateOf<List<StaffingAlert>>(emptyList())
        private set
    var missing by mutableStateOf<List<String>>(emptyList())
        private set
    var missingReason by mutableStateOf<String?>(null)
        private set

    /** Bumped when something on the calendar changed here, so an open one reads again. */
    var calendarVersion by mutableIntStateOf(0)
        private set
    /** Bumped when a receipt is replaced, so a picture already shown loads again. */
    private val receiptVersions = mutableStateMapOf<String, Int>()
    fun receiptVersion(id: String): Int = receiptVersions[id] ?: 0
    /**
     * Counts every change made here to leave, expenses and absences. A list asked for before one doesn't have it,
     * so that answer is thrown away and the list read again.
     */
    private var changes = 0
    /** Decisions that can still be undone, which Foundry hasn't been told: a read now would put them back. */
    private var undecided = 0
    private fun isCurrent(asked: Int) = changes == asked && undecided == 0

    var error by mutableStateOf<ApiError?>(null)

    // The lists

    val today: LocalDate get() = LocalDate.now()
    val leave by derivedStateOf { leaveById.values.filter { it.user.id == userId }.sortedByDescending { it.startDate } }
    val teamLeave by derivedStateOf { leaveById.values.sortedByDescending { it.startDate } }
    val leaveToApprove by derivedStateOf { leaveById.values.filter(::canApprove).sortedBy { it.startDate } }
    /** Still ahead or under way: pending, approved and turned down. */
    val upcomingLeave by derivedStateOf { leave.filter { it.endDate >= today && it.status != LeaveStatus.CANCELLED }.sortedBy { it.startDate } }

    val allExpenses by derivedStateOf { expensesById.values.sortedByDescending { it.occurredOn } }
    val expenses by derivedStateOf { allExpenses.filter { it.user.id == userId } }
    val expensesToReview by derivedStateOf { allExpenses.filter { canReview(it) && it.status == ExpenseStatus.SUBMITTED } }
    /** Approved, and not paid back yet. */
    val expensesToPay by derivedStateOf { allExpenses.filter { canReview(it) && it.status == ExpenseStatus.APPROVED } }

    val absences by derivedStateOf { absencesById.values.filter { today in it.start..it.end }.sortedBy { it.userName } }
    val allowance: LeaveAllowance? get() = balances[userId]
    val me: BackstageMember? get() = team.firstOrNull { it.id == userId }

    fun leave(id: String): BackstageLeave? = leaveById[id]
    fun expense(id: String): BackstageExpense? = expensesById[id]
    fun absence(id: String): BackstageAbsence? = absencesById[id]
    fun person(id: String): BackstagePerson {
        val member = team.firstOrNull { it.id == id }
        return BackstagePerson(id, member?.name ?: if (id == userId) app.name else "Someone", member?.avatarUrl)
    }

    /** The last day "Who's off" looks at: the Sunday at the end of next week. */
    val windowEnd: LocalDate get() = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).plusWeeks(1)

    /** A stretch of approved leave someone else has in the window. */
    data class Away(val id: String, val person: BackstagePerson, val type: LeaveType, val first: LocalDate, val last: LocalDate, val isHalfDay: Boolean)

    val away by derivedStateOf {
        val pictures = months.values.flatMap { it.members }.associate { it.id to it.avatarUrl }
        months.values.flatMap { it.weeks.flatten() }.flatMap { day -> day.leave.map { it to day.date } }
            .filter { it.first.userId != userId }
            .groupBy { it.first.leaveRequestId }
            .map { (id, days) ->
                val bar = days.first().first
                Away(id, BackstagePerson(bar.userId, bar.userName, pictures[bar.userId]), bar.type, days.minOf { it.second }, days.maxOf { it.second }, bar.halfDayStart || bar.halfDayEnd)
            }
            .filter { it.last >= today && it.first <= windowEnd }
            .sortedWith(compareBy({ it.first }, { it.person.name }))
    }

    private val holidays by derivedStateOf {
        months.values.flatMap { it.weeks.flatten() }.flatMap { it.holidays }.filter { it.isDayOff }.groupBy({ it.country }, { it.date }).mapValues { it.value.toSet() }
    }

    /** Public and bank holidays where the person is. */
    fun daysOff(person: String): Set<LocalDate> = holidays[team.firstOrNull { it.id == person }?.countryCode ?: "GB"].orEmpty()

    fun workingDays(draft: LeaveDraft): Double =
        BackstageDay.workingDays(draft.startDate, draft.endDate, draft.halfDayStart, draft.halfDayEnd, daysOff(draft.userId ?: userId))

    // Reading

    fun reload() { viewModelScope.launch { refresh() } }

    /** Again if something changed on the way; what's on screen is right meanwhile, so it needn't go on for ever. */
    suspend fun refresh() { repeat(3) { if (read()) return } }

    /** Whether everything it read could be shown. */
    private suspend fun read(): Boolean {
        if (state !is Loadable.Ready) openOnCache()
        val asked = changes
        val problems = mutableListOf<Pair<String, ApiError>>()
        val mine = userId
        coroutineScope {
            fun <T> read(part: String, endpoint: Endpoint<T>, use: (T) -> Unit) = launch {
                try { use(api.send(endpoint)) } catch (failure: ApiError) { problems += part to failure }
            }
            /** A list that a change here may have overtaken. */
            fun <T> readList(part: String, endpoint: Endpoint<T>, use: (T) -> Unit) = read(part, endpoint) { if (isCurrent(asked)) use(it) }
            launch {
                try {
                    val list = api.send(BackstageApi.leaveRequests())
                    if (isCurrent(asked)) leaveById.take(list, { it.id }) { it.user.id == mine }
                    state = Loadable.Ready(Unit)
                } catch (failure: ApiError) {
                    if (state !is Loadable.Ready) state = Loadable.Failed(failure) else problems += "your leave" to failure
                }
            }
            read("the team", BackstageApi.team()) { list -> team = list.filter { !it.isExternal }.sortedBy { it.name } }
            readList("your allowance", BackstageApi.leaveAllowance()) { balances[mine] = it }
            readList("who\u2019s out today", BackstageApi.todayAbsences()) { list -> absencesById.take(list, { it.id }) { today in it.start..it.end } }
            if (canApproveLeave) readList("leave to approve", BackstageApi.leaveRequests("team", LeaveStatus.PENDING)) { list ->
                leaveById.take(list, { it.id }) { it.user.id != mine && it.status == LeaveStatus.PENDING }
            }
            if (canClaimExpenses) {
                readList("your expenses", BackstageApi.expenses(limit = 200)) { list -> expensesById.take(list, { it.id }) { it.user.id == mine } }
                readList("expenses to review", BackstageApi.expenses("all", ExpenseStatus.SUBMITTED, 200)) { list ->
                    expensesById.take(list, { it.id }) { it.user.id != mine && it.status == ExpenseStatus.SUBMITTED }
                }
                readList("expenses to pay back", BackstageApi.expenses("all", ExpenseStatus.APPROVED, 200)) { list ->
                    expensesById.take(list, { it.id }) { it.user.id != mine && it.status == ExpenseStatus.APPROVED }
                }
            }
            launch { loadWindow()?.let { problems += "the team calendar" to it } }
        }
        missing = problems.map { it.first }
        missingReason = problems.firstOrNull()?.second?.message
        return changes == asked || undecided > 0
    }

    /** One list, read again if something changed here on the way. */
    private suspend fun <T> latest(endpoint: Endpoint<T>, use: (T) -> Unit) {
        repeat(3) {
            val asked = changes
            val list = api.send(endpoint)
            if (isCurrent(asked)) return use(list)
        }
    }

    /** Last time's answers, so the page opens full and then refreshes. */
    private suspend fun openOnCache() {
        api.cached(BackstageApi.leaveRequests())?.let { list -> leaveById.take(list, { it.id }) { it.user.id == userId }; state = Loadable.Ready(Unit) }
        api.cached(BackstageApi.leaveAllowance())?.let { balances.putIfAbsent(userId, it) }
        if (canClaimExpenses) api.cached(BackstageApi.expenses(limit = 200))?.let { list -> expensesById.take(list, { it.id }) { it.user.id == userId } }
    }

    /** Everyone's leave, for an approver. */
    suspend fun loadTeamLeave() = latest(BackstageApi.leaveRequests("team", limit = 200)) { list ->
        // Pending ones and the person's own have reads of their own, which go further back.
        leaveById.take(list, { it.id }) { it.user.id != userId && it.status != LeaveStatus.PENDING }
    }

    suspend fun loadAllExpenses() = latest(BackstageApi.expenses("all", limit = 200)) { list ->
        expensesById.take(list, { it.id }) { it.user.id != userId && it.status != ExpenseStatus.SUBMITTED && it.status != ExpenseStatus.APPROVED }
    }

    suspend fun loadAlerts() { alerts = api.send(BackstageApi.staffingAlerts()).alerts }

    /** Everyone's allowance. Someone whose leave this person doesn't look after is refused, and simply isn't listed. */
    suspend fun loadBalances() {
        if (team.isEmpty()) team = api.send(BackstageApi.team()).filter { !it.isExternal }.sortedBy { it.name }
        var problem: ApiError? = null
        coroutineScope {
            team.map { member ->
                async {
                    try {
                        balances[member.id] = api.send(BackstageApi.leaveAllowance(member.id))
                    } catch (failure: ApiError) {
                        if (failure is ApiError.Forbidden) balances.remove(member.id) else problem = failure
                    }
                }
            }.awaitAll()
        }
        problem?.let { throw it }
    }

    suspend fun loadBalance(person: String) {
        if (person != userId && !canManageAllowances) return
        try { balances[person] = api.send(BackstageApi.leaveAllowance(person.takeIf { it != userId })) } catch (_: ApiError) { }
    }

    private suspend fun loadWindow(): ApiError? {
        var problem: ApiError? = null
        generateSequence(YearMonth.from(today)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(windowEnd) }.forEach { month ->
            try { loadMonth(month) } catch (failure: ApiError) { problem = failure }
        }
        return problem
    }

    suspend fun loadMonth(month: YearMonth) { months[month] = api.send(BackstageApi.teamCalendar(month.year, month.monthValue)) }

    /** The months a request runs through, so its working days leave out bank holidays in any of them. */
    suspend fun prepareDaysOff(start: LocalDate, end: LocalDate) {
        generateSequence(YearMonth.from(start)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(end) }.take(24).filter { it !in months }.toList()
            .forEach { month -> try { loadMonth(month) } catch (_: ApiError) { } }
    }

    /** A request on the team calendar, which only knows its id and dates. */
    suspend fun find(leaveId: String): BackstageLeave = leaveById[leaveId] ?: api.send(BackstageApi.leaveRequest(leaveId)).also { leaveById[it.id] = it }

    // Leave

    suspend fun request(draft: LeaveDraft): String? = attempt {
        val made = api.send(BackstageApi.requestLeave(draft))
        changes += 1
        leaveById[made.id] = made
        leaveChanged(made.user.id)
    }

    suspend fun edit(request: BackstageLeave, draft: LeaveDraft, patch: LeavePatch): String? {
        if (patch.isEmpty) return null
        val local = request.copy(
            type = draft.type, startDate = draft.startDate, endDate = draft.endDate, halfDayStart = draft.halfDayStart, halfDayEnd = draft.halfDayEnd,
            countsToAllowance = draft.countsToAllowance, workingDays = workingDays(draft), reason = draft.reason,
        )
        return change(leaveById, request.id, local, BackstageApi.editLeave(request.id, patch)) { leaveChanged(request.user.id) }
    }

    fun cancel(request: BackstageLeave) = now {
        change(leaveById, request.id, request.copy(status = LeaveStatus.CANCELLED), BackstageApi.cancelLeave(request.id)) { leaveChanged(request.user.id) }
    }

    fun approve(request: BackstageLeave) = now { decide(request, LeaveStatus.APPROVED, null, "Approved") }
    suspend fun decline(request: BackstageLeave, reason: String?): String? = decide(request, LeaveStatus.REJECTED, reason)

    private suspend fun decide(request: BackstageLeave, status: LeaveStatus, note: String?, said: String? = null): String? {
        val local = request.copy(status = status, approvedBy = BackstageDecider(userId, app.name), approvedAt = today, rejectionNote = note)
        val endpoint = if (status == LeaveStatus.APPROVED) BackstageApi.approveLeave(request.id, note) else BackstageApi.rejectLeave(request.id, note)
        return change(leaveById, request.id, local, endpoint, said) { leaveChanged(request.user.id) }
    }

    /** Leave moved: the figures and calendars built from it are read again, without holding up whoever changed it. */
    private fun leaveChanged(person: String) {
        calendarVersion += 1
        viewModelScope.launch { loadWindow() }
        if (person in balances || person == userId) viewModelScope.launch { loadBalance(person) }
    }

    /** Whole days a holiday year, or null for the business's default. */
    suspend fun setAllowance(person: String, days: Int?): String? = attempt { balances[person] = api.send(BackstageApi.setLeaveAllowance(person, days)) }
    suspend fun setApprover(person: String, canApprove: Boolean): String? = attempt { api.send(BackstageApi.setLeaveApprover(person, canApprove)) }

    // Marked out

    /** Returns what to say about a message that didn't post, though the person is marked off. */
    suspend fun mark(draft: AbsenceDraft): String? {
        val marked = api.send(BackstageApi.markAbsence(draft))
        changes += 1
        // Marking the same first day again replaces it.
        absencesById.values.filter { it.userId == marked.userId && it.date == marked.date }.forEach { absencesById.remove(it.id) }
        absencesById[marked.id] = marked
        calendarVersion += 1
        return if (draft.channelId != null && marked.slackPosted == false) "${marked.userName} is marked off, but the Slack message didn\u2019t post." else null
    }

    fun know(absence: BackstageAbsence) { absencesById[absence.id] = absence }

    fun endCover(absence: BackstageAbsence) = now {
        val local = absence.copy(coverUserId = null, coverUserName = null, coverClientName = null, coverActive = false)
        change(absencesById, absence.id, local, BackstageApi.endCover(absence.id)) { calendarVersion += 1 }
    }

    fun remove(absence: BackstageAbsence) = now { drop(absencesById, absence.id, BackstageApi.removeAbsence(absence.id)).also { calendarVersion += 1 } }

    suspend fun coverableClients(person: String) = api.send(BackstageApi.coverableClients(person))

    /** Only an Admin may list Slack's channels, and only once Slack is connected; for anyone else there's no choice to offer. */
    suspend fun channels() = if (!isAdmin) emptyList() else try { api.send(BackstageApi.slackChannels()).channels } catch (_: ApiError) { emptyList() }

    // Expenses

    /** The expense, and what went wrong with its receipt. One that failed leaves the expense in place, so nothing is claimed twice. */
    suspend fun add(draft: ExpenseDraft, receipt: ByteArray?): String? {
        val made = api.send(BackstageApi.addExpense(draft))
        changes += 1
        expensesById[made.id] = made
        val refused = receipt?.let { attach(it, made.id) } ?: return null
        return "The expense was added, but its receipt didn\u2019t upload. $refused Open the expense to add it again."
    }

    suspend fun edit(expense: BackstageExpense, draft: ExpenseDraft, patch: ExpensePatch): String? {
        if (patch.isEmpty) return null
        val local = expense.copy(
            amount = draft.amount, currency = draft.currency, category = draft.category, vendor = draft.vendor, occurredOn = draft.occurredOn, notes = draft.notes,
        )
        return change(expensesById, expense.id, local, BackstageApi.editExpense(expense.id, patch))
    }

    suspend fun attach(receipt: ByteArray, expenseId: String): String? = attempt {
        expensesById[expenseId] = api.send(BackstageApi.uploadReceipt(expenseId, receipt))
        changes += 1
        receiptVersions[expenseId] = receiptVersion(expenseId) + 1
    }

    fun delete(expense: BackstageExpense) = now { drop(expensesById, expense.id, BackstageApi.deleteExpense(expense.id)) }
    fun settle(expense: BackstageExpense, status: ExpenseStatus) = now { review(expense, status, null, if (status == ExpenseStatus.REIMBURSED) "Marked as paid" else "Approved") }
    suspend fun reject(expense: BackstageExpense, reason: String?): String? = review(expense, ExpenseStatus.REJECTED, reason)

    private suspend fun review(expense: BackstageExpense, status: ExpenseStatus, note: String?, said: String? = null): String? {
        val local = expense.copy(status = status, reviewedBy = BackstageDecider(userId, app.name), reviewedAt = today, reviewNote = note ?: expense.reviewNote)
        return change(expensesById, expense.id, local, BackstageApi.reviewExpense(expense.id, status, note), said)
    }

    // Who may do what

    /** An Admin may sign off their own leave (there may be nobody above them); any other approver can't. */
    fun canApprove(request: BackstageLeave) = canApproveLeave && request.status == LeaveStatus.PENDING && (request.user.id != userId || isAdmin)
    /** Nobody declines their own: they withdraw it. */
    fun canDecline(request: BackstageLeave) = canApproveLeave && request.status == LeaveStatus.PENDING && request.user.id != userId

    /** Their own while it waits. An approver may put anyone else's right at any time, and an Admin their own once it's decided. */
    fun canEdit(request: BackstageLeave): Boolean = when {
        request.status != LeaveStatus.PENDING && request.status != LeaveStatus.APPROVED -> false
        request.user.id != userId -> canApproveLeave
        else -> request.status == LeaveStatus.PENDING || (canApproveLeave && isAdmin)
    }

    /** Even once it's past: leave that wasn't taken in the end goes back into the allowance. */
    fun canCancel(request: BackstageLeave) =
        (request.user.id == userId || canApproveLeave) && (request.status == LeaveStatus.PENDING || request.status == LeaveStatus.APPROVED)

    /** Until it's been reviewed. Deleting is the same. */
    fun canEdit(expense: BackstageExpense) = expense.status == ExpenseStatus.SUBMITTED && (expense.user.id == userId || canClaimExpenses)
    /** Never your own. */
    fun canReview(expense: BackstageExpense) = canClaimExpenses && expense.user.id != userId
    fun canChangeAllowance(person: String) = canManageAllowances && (person != userId || isAdmin)
    /** Your own, unless someone is covering for you; otherwise an approver's to clear. */
    fun canRemove(absence: BackstageAbsence) = canApproveLeave || (absence.userId == userId && absence.coverActive != true)

    // Changes

    /**
     * Shows it at once, then keeps what the server made of it, or puts it back and says why. With [said]
     * it can be undone, and goes to Foundry only once it hasn't been.
     */
    private suspend fun <T> change(into: SnapshotStateMap<String, T>, id: String, local: T, endpoint: Endpoint<T>, said: String? = null, then: () -> Unit = {}): String? {
        val before = into[id]
        into[id] = local
        changes += 1
        undecided++
        val undone = try { said != null && app.snackbar.offersUndo(said) } finally { undecided-- }
        if (undone) {
            if (before == null) into.remove(id) else into[id] = before
            changes += 1
            return null
        }
        return try {
            into[id] = api.send(endpoint)
            changes += 1
            then()
            null
        } catch (failure: ApiError) {
            if (before == null) into.remove(id) else into[id] = before
            changes += 1
            failure.message
        }
    }

    private suspend fun <T> drop(from: SnapshotStateMap<String, T>, id: String, endpoint: Endpoint<*>): String? {
        val before = from.remove(id)
        changes += 1
        return try {
            api.send(endpoint)
            // A list read before it had gone may have put it back.
            from.remove(id)
            null
        } catch (failure: ApiError) {
            if (before != null) from[id] = before
            failure.message
        } finally { changes += 1 }
    }

    private suspend fun attempt(work: suspend () -> Unit): String? = try { work(); null } catch (failure: ApiError) { failure.message }

    /** A change made from a row or a closed sheet, where a refusal is said at the foot of the page. */
    private fun now(work: suspend () -> String?) { viewModelScope.launch { work()?.let { error = ApiError.Rejected(it) } } }
}

/** Takes in a fresh read: everything it holds, and nothing it should have held and didn't. */
internal fun <T> MutableMap<String, T>.take(list: List<T>, id: (T) -> String, covers: (T) -> Boolean) {
    val fresh = list.associateBy(id)
    entries.filter { covers(it.value) && it.key !in fresh }.map { it.key }.forEach(::remove)
    putAll(fresh)
}
