package uk.co.gitwork.foundry.home

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.ExpenseClaim
import uk.co.gitwork.foundry.core.model.HomeApi
import uk.co.gitwork.foundry.core.model.HomeBlock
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

    private fun shows(block: HomeBlock) = block in blocks
    val showsLeave: Boolean get() = shows(HomeBlock.TEAM_LEAVE) || (shows(HomeBlock.TODAY) && app.can("backstage.approve"))
    val showsExpenses: Boolean get() = shows(HomeBlock.EXPENSES) || (shows(HomeBlock.TODAY) && app.can("backstage.expenses"))

    fun reload() { viewModelScope.launch { refresh() } }

    suspend fun refresh() = coroutineScope {
        val today = shows(HomeBlock.TODAY)
        if (today || shows(HomeBlock.NEEDS_YOU)) read(NeedsYouApi.inbox(), needsYouState)
        if (today || shows(HomeBlock.DESK)) read(HomeApi.myTaskAttention(), attentionState) { ticked.clear() }
        if (shows(HomeBlock.MY_DAY)) read(HomeApi.myDay(), myDayState)
        if (shows(HomeBlock.STANDUPS)) read(HomeApi.standupRoster(), rosterState)
        if (shows(HomeBlock.PULSE)) read(HomeApi.pulseStats(), pulseState)
        if (showsLeave) read(HomeApi.leaveToApprove(), leaveState)
        if (showsExpenses) read(HomeApi.expensesToReview(), expensesState)
    }

    /** Opens on what this phone last saw. A read that fails keeps it; only an empty block shows the error. */
    private fun <T> CoroutineScope.read(endpoint: Endpoint<T>, into: MutableState<Loadable<T>>, then: () -> Unit = {}) = launch {
        if (into.value.valueOrNull == null) into.value = api.cached(endpoint)?.let { Loadable.Ready(it) } ?: Loadable.Loading
        try {
            into.value = Loadable.Ready(api.send(endpoint))
            then()
        } catch (failure: ApiError) {
            if (into.value.valueOrNull == null) into.value = Loadable.Failed(failure)
        }
    }

    // Needs you

    fun run(action: NeedsYouAction, item: NeedsYouItem, update: NeedsYouUpdate? = null) {
        val endpoint = NeedsYouApi.run(action, update) ?: return
        change(needsYouState, endpoint) { inbox -> inbox.copy(items = inbox.items.filter { it.id != item.id }) }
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
        viewModelScope.launch {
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
        viewModelScope.launch {
            try {
                api.send(endpoint)
            } catch (failure: ApiError) {
                state.value = Loadable.Ready(before)
                error = failure
            }
        }
    }
}
