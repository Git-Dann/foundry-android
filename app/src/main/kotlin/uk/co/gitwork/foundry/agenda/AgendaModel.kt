package uk.co.gitwork.foundry.agenda

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.Agenda
import uk.co.gitwork.foundry.core.model.AgendaApi
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.ui.Loadable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Your own Google Calendar, two weeks at a time from a chosen day. */
class AgendaModel(private val api: ApiClient) : ViewModel() {
    var state by mutableStateOf<Loadable<Agenda>>(Loadable.Loading)
        private set
    /** Why the last read failed, while an older one is still showing. */
    var failure by mutableStateOf<ApiError?>(null)
        private set
    var start by mutableStateOf(LocalDate.now())
        private set

    /** The days that have something, all-day events first. */
    val days: List<Pair<LocalDate, List<AgendaEvent>>> get() {
        val events = state.valueOrNull?.events.orEmpty()
        return (0L until DAYS).mapNotNull { offset ->
            val day = start.plusDays(offset)
            events.filter { it.isOn(day) }.sortedWith(compareBy({ !it.allDay }, { it.start })).takeIf { it.isNotEmpty() }?.let { day to it }
        }
    }

    /** What's left of today, soonest first: what Home shows. */
    fun upNext(now: Instant): List<AgendaEvent> =
        state.valueOrNull?.events.orEmpty().filter { it.isOn(now.atZone(ZoneId.systemDefault()).toLocalDate()) && !it.isOver(now) }.sortedBy { it.start }

    suspend fun show(from: LocalDate) {
        if (from != start) { start = from; state = Loadable.Loading }
        refresh()
    }

    suspend fun refresh() {
        val asked = start
        val zone = ZoneId.systemDefault()
        val request = AgendaApi.events(asked.atStartOfDay(zone).toInstant(), asked.plusDays(DAYS).atStartOfDay(zone).toInstant())
        if (state.valueOrNull == null) state = api.cached(request)?.let { Loadable.Ready(it) } ?: Loadable.Loading
        val answer = try { Loadable.Ready(api.send(request)) } catch (error: ApiError) { Loadable.Failed(error) }
        if (asked == start) failure = (answer as? Loadable.Failed)?.error
        // A slower answer for a day they've since moved on from is dropped, and a failure keeps what's there.
        if (asked == start && (answer is Loadable.Ready || state.valueOrNull == null)) state = answer
    }

    companion object { const val DAYS = 14L }
}
