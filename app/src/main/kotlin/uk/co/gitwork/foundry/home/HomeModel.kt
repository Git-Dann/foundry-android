package uk.co.gitwork.foundry.home

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.ExpenseClaim
import uk.co.gitwork.foundry.core.model.HomeApi
import uk.co.gitwork.foundry.core.model.HomeBlock
import uk.co.gitwork.foundry.core.model.HomeBrief
import uk.co.gitwork.foundry.core.model.HomeTask
import uk.co.gitwork.foundry.core.model.LeaveRequest
import uk.co.gitwork.foundry.core.model.MyDay
import uk.co.gitwork.foundry.core.model.NeedsYou
import uk.co.gitwork.foundry.core.model.NeedsYouAction
import uk.co.gitwork.foundry.core.model.NeedsYouApi
import uk.co.gitwork.foundry.core.model.NeedsYouHold
import uk.co.gitwork.foundry.core.model.NeedsYouItem
import uk.co.gitwork.foundry.core.model.NeedsYouUpdate
import uk.co.gitwork.foundry.core.model.PulseStats
import uk.co.gitwork.foundry.core.model.StandupPhase
import uk.co.gitwork.foundry.core.model.StandupResult
import uk.co.gitwork.foundry.core.model.StandupRoster
import uk.co.gitwork.foundry.core.model.TaskAttention
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.ui.Loadable

/** Where Home's figures come from, as its notice names them. */
enum class HomeSource(val title: String) {
    NEEDS_YOU("Needs you"), TASKS("Desk"), MY_DAY("My day"), CALENDAR("Calendar"), STANDUPS("Stand-ups"), PULSE("Pulse"), LEAVE("Leave"), EXPENSES("Expenses")
}

/**
 * What Home shows and does. Every block reads the route its card reads on the web, so the figures
 * agree, and each loads on its own: a slow or refused one never holds up the page. Changes show at
 * once and go back, with the reason, if Foundry says no.
 */
class HomeModel(private val app: AppModel) : ViewModel() {
    private val api = app.api

    /** In the order the person, or their role, arranged them on the web. */
    val blocks: List<HomeBlock> get() = HomeBlock.parse(app.me?.home?.blocks.orEmpty()).filter { !it.isHidden }

    private val needsYouState = mutableStateOf<Loadable<NeedsYou>>(Loadable.Loading)
    private val attentionState = mutableStateOf<Loadable<TaskAttention>>(Loadable.Loading)
    private val myDayState = mutableStateOf<Loadable<MyDay>>(Loadable.Loading)
    private val rosterState = mutableStateOf<Loadable<StandupRoster>>(Loadable.Loading)
    private val pulseState = mutableStateOf<Loadable<PulseStats>>(Loadable.Loading)
    private val leaveState = mutableStateOf<Loadable<List<LeaveRequest>>>(Loadable.Loading)
    private val expensesState = mutableStateOf<Loadable<List<ExpenseClaim>>>(Loadable.Loading)
    val needsYou by needsYouState
    val attention by attentionState
    val myDay by myDayState
    val roster by rosterState
    val pulse by pulseState
    val leave by leaveState
    val expenses by expensesState

    /** Tasks ticked off since the last read, with the status to put back if they're unticked. */
    private val ticked = mutableStateMapOf<String, String>()
    var error by mutableStateOf<ApiError?>(null)

    /**
     * When each source was last read from Foundry. One opened from the phone's own copy carries the
     * copy's date, so old figures are never passed off as new ones.
     */
    private val readAt = mutableStateMapOf<HomeSource, Instant>()
    /** The sources whose last read failed. */
    private val failures = mutableStateMapOf<HomeSource, ApiError>()
    private var hasLoaded by mutableStateOf(false)
    private var turn = 0

    /**
     * Changes the person has made. A read that was already on its way when they made one is dropped,
     * or it would put back what they just cleared.
     */
    private var changes = 0
    /** Those still on their way to Foundry. */
    private var sending = 0
    private var missedRead = false

    var isRefreshing by mutableStateOf(false)
        private set
    val failing: List<HomeSource> get() = HomeSource.entries.filter { it in failures }

    /** The oldest figure on the page, or the oldest of those that couldn't be read again: what "Updated" means. */
    val updatedAt: Instant? get() = (failing.ifEmpty { HomeSource.entries }).mapNotNull { readAt[it] }.minOrNull()

    fun readAt(source: HomeSource): Instant? = readAt[source]

    /** Home's opening line. */
    fun brief(now: Instant, meetings: List<HomeBrief.Meeting>): String? {
        val needs = needsYou.valueOrNull.takeIf { isCurrent(HomeSource.NEEDS_YOU, now) }
        return HomeBrief.text(
            now, needs, attention.valueOrNull.takeIf { isCurrent(HomeSource.TASKS, now) }, meetings,
            isComplete = hasLoaded && failures.isEmpty() && needs?.failed?.isEmpty() == true,
        )
    }

    /**
     * Read recently, with nothing wrong since. The opening line states only what is: "the API is down"
     * from this morning's copy isn't news, and may no longer be true.
     */
    private fun isCurrent(source: HomeSource, now: Instant) =
        source !in failures && readAt[source]?.let { Duration.between(it, now) < Duration.ofMinutes(15) } == true

    private fun shows(block: HomeBlock) = block in blocks
    val showsLeave: Boolean get() = shows(HomeBlock.TEAM_LEAVE) || (shows(HomeBlock.TODAY) && app.can("backstage.approve"))
    val showsExpenses: Boolean get() = shows(HomeBlock.EXPENSES) || (shows(HomeBlock.TODAY) && app.can("backstage.expenses"))

    fun reload() { viewModelScope.launch { refresh() } }

    /** [calendar] is read alongside the rest: it belongs to the calendar's own page. */
    suspend fun refresh(calendar: (suspend () -> ApiError?)? = null) {
        val turn = ++turn
        isRefreshing = true
        try {
            coroutineScope {
                if (calendar != null) launch { landed(HomeSource.CALENDAR, calendar()) }
                readAll(turn)
            }
            if (turn == this.turn) hasLoaded = true
        } finally {
            if (turn == this.turn) isRefreshing = false
        }
    }

    private fun landed(source: HomeSource, failure: ApiError?) {
        if (failure == null) { failures.remove(source); readAt[source] = Instant.now() } else failures[source] = failure
    }

    private fun CoroutineScope.readAll(turn: Int) {
        val today = shows(HomeBlock.TODAY)
        if (today || shows(HomeBlock.NEEDS_YOU)) read(HomeSource.NEEDS_YOU, turn, NeedsYouApi.inbox(), needsYouState)
        if (today || shows(HomeBlock.DESK)) read(HomeSource.TASKS, turn, HomeApi.myTaskAttention(), attentionState) { ticked.clear() }
        if (shows(HomeBlock.MY_DAY)) read(HomeSource.MY_DAY, turn, HomeApi.myDay(), myDayState)
        if (shows(HomeBlock.STANDUPS)) read(HomeSource.STANDUPS, turn, HomeApi.standupRoster(), rosterState)
        if (shows(HomeBlock.PULSE)) read(HomeSource.PULSE, turn, HomeApi.pulseStats(), pulseState)
        if (showsLeave) read(HomeSource.LEAVE, turn, HomeApi.leaveToApprove(), leaveState)
        if (showsExpenses) read(HomeSource.EXPENSES, turn, HomeApi.expensesToReview(), expensesState)
    }

    /** Opens on what this phone last saw. A read that fails keeps it, and is named at the top of Home. */
    private fun <T> CoroutineScope.read(source: HomeSource, turn: Int, endpoint: Endpoint<T>, into: MutableState<Loadable<T>>, then: () -> Unit = {}) = launch {
        if (into.value.valueOrNull == null) {
            val kept = api.cached(endpoint)
            into.value = kept?.let { Loadable.Ready(it) } ?: Loadable.Loading
            if (kept != null) api.cachedAt(endpoint)?.let { readAt[source] = it }
        }
        try {
            var before = changes
            var fresh = api.send(endpoint)
            // Something changed while that was on its way: ask again now, or once the change is in.
            while (turn == this@HomeModel.turn && (sending > 0 || before != changes)) {
                if (sending > 0) { missedRead = true; return@launch }
                before = changes
                fresh = api.send(endpoint)
            }
            if (turn != this@HomeModel.turn) return@launch
            into.value = Loadable.Ready(fresh)
            landed(source, null)
            then()
        } catch (failure: ApiError) {
            if (turn != this@HomeModel.turn) return@launch
            landed(source, failure)
            if (into.value.valueOrNull == null) into.value = Loadable.Failed(failure)
        }
    }

    // Needs you

    fun run(action: NeedsYouAction, item: NeedsYouItem) {
        val endpoint = NeedsYouApi.run(action, null) ?: return
        change(needsYouState, endpoint) { it.without(item) }
    }

    private fun NeedsYou.without(item: NeedsYouItem) = copy(items = items.filter { it.id != item.id })

    /**
     * Posts what someone wrote about an incident. The item goes only once Foundry has it, and why it
     * couldn't is handed back, to show beside the words that weren't sent. If they've closed the sheet
     * by then, Home says so instead.
     */
    suspend fun post(action: NeedsYouAction, item: NeedsYouItem, update: NeedsYouUpdate): ApiError? {
        val endpoint = NeedsYouApi.run(action, update) ?: return null
        val asking = currentCoroutineContext().job
        val answer = CompletableDeferred<ApiError?>()
        changing {
            val failure = try { api.send(endpoint); null } catch (failure: ApiError) { failure }
            if (failure == null) needsYouState.value.valueOrNull?.let { needsYouState.value = Loadable.Ready(it.without(item)) }
            if (asking.isActive) answer.complete(failure) else error = failure
        }
        return answer.await()
    }

    fun hold(item: NeedsYouItem, hold: NeedsYouHold) = change(needsYouState, NeedsYouApi.hold(hold, item)) { inbox ->
        val held = when (hold) {
            is NeedsYouHold.Snooze -> NeedsYouItem.Hold(NeedsYouItem.Hold.State.SNOOZED, hold.until)
            NeedsYouHold.Dismiss -> NeedsYouItem.Hold(NeedsYouItem.Hold.State.DISMISSED)
            NeedsYouHold.Clear -> null
        }
        inbox.copy(items = inbox.items.map { if (it.id == item.id) it.copy(hold = held) else it })
    }

    // Tasks

    fun isTicked(task: HomeTask) = task.id in ticked

    /** It stays in place, crossed through, until the next read. A second tap puts it back where it was. */
    fun toggle(task: HomeTask) {
        val previous = ticked[task.id]
        if (previous == null) ticked[task.id] = task.status else ticked.remove(task.id)
        changing {
            try {
                api.send(HomeApi.setTaskStatus(task.id, previous ?: "DONE"))
            } catch (failure: ApiError) {
                if (previous == null) ticked.remove(task.id) else ticked[task.id] = previous
                error = failure
            }
        }
    }

    // Stand-up

    suspend fun sendStandup(phase: StandupPhase, note: String?, weekPlan: String?, clientIds: List<String>?): StandupResult =
        api.send(HomeApi.sendStandup(phase, note, weekPlan, clientIds)).also(::apply)

    suspend fun retractStandup(phase: StandupPhase) = apply(api.send(HomeApi.retractStandup(phase)))

    private fun apply(result: StandupResult) {
        val day = myDay.valueOrNull ?: return
        myDayState.value = Loadable.Ready(day.copy(update = result.update))
    }

    // Leave and expenses

    fun decide(request: LeaveRequest, approve: Boolean) =
        change(leaveState, HomeApi.decideLeave(request.id, approve)) { list -> list.filter { it.id != request.id } }

    fun review(claim: ExpenseClaim, approve: Boolean) =
        change(expensesState, HomeApi.reviewExpense(claim.id, approve)) { list -> list.filter { it.id != claim.id } }

    private fun <T> change(state: MutableState<Loadable<T>>, endpoint: Endpoint<*>, apply: (T) -> T) {
        val before = state.value.valueOrNull ?: return
        state.value = Loadable.Ready(apply(before))
        changing {
            try {
                api.send(endpoint)
            } catch (failure: ApiError) {
                state.value = Loadable.Ready(before)
                error = failure
            }
        }
    }

    /** Runs a change the person made, then reads again if an answer was dropped to protect it. */
    private fun changing(work: suspend () -> Unit) {
        changes++
        sending++
        viewModelScope.launch {
            try { work() } finally { sending-- }
            if (missedRead && sending == 0) { missedRead = false; refresh() }
        }
    }
}
