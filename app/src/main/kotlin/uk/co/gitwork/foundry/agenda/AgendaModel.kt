package uk.co.gitwork.foundry.agenda

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.Agenda
import uk.co.gitwork.foundry.core.model.AgendaApi
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.ui.Loadable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Your own Google Calendar from a chosen day: two weeks, and two more each time you reach the end. */
class AgendaModel(private val api: ApiClient) : ViewModel() {
    var state by mutableStateOf<Loadable<Agenda>>(Loadable.Loading)
        private set
    /** Why the last read failed, while an older one is still showing. */
    var failure by mutableStateOf<ApiError?>(null)
        private set
    /** When the phone's own copy was read, when that's what it opened on. */
    var keptAt: Instant? = null
        private set
    var start by mutableStateOf(LocalDate.now())
        private set
    /** How many days it holds. */
    private var span by mutableLongStateOf(STEP)
    val hasMore: Boolean get() = span < MOST

    /** The days that have something, all-day events first. */
    val days: List<Pair<LocalDate, List<AgendaEvent>>> get() {
        val events = state.valueOrNull?.events.orEmpty()
        return (0L until span).mapNotNull { offset ->
            val day = start.plusDays(offset)
            events.filter { it.isOn(day) }.sortedWith(compareBy({ !it.allDay }, { it.start })).takeIf { it.isNotEmpty() }?.let { day to it }
        }
    }

    /** What's left of today, soonest first: what Home shows. */
    fun upNext(now: Instant): List<AgendaEvent> =
        state.valueOrNull?.events.orEmpty().filter { it.isOn(now.atZone(ZoneId.systemDefault()).toLocalDate()) && !it.isOver(now) }.sortedBy { it.start }

    suspend fun show(from: LocalDate) {
        if (from != start) { start = from; span = STEP; state = Loadable.Loading }
        refresh()
    }

    /** The next two weeks, under these. */
    suspend fun loadMore(): ApiError? {
        if (!hasMore) return null
        span += STEP
        return refresh().also { if (it != null) span -= STEP }
    }

    suspend fun refresh(): ApiError? {
        val asked = start
        val days = span
        val request = request(asked, days)
        if (state.valueOrNull == null) state = kept(asked)?.let { Loadable.Ready(it) } ?: Loadable.Loading
        val answer = try { Loadable.Ready(api.send(request)) } catch (error: ApiError) { Loadable.Failed(error) }
        if (asked == start) failure = (answer as? Loadable.Failed)?.error
        // A slower answer for a day they've since moved on from is dropped, and a failure keeps what's there.
        if (asked == start && days == span && (answer is Loadable.Ready || state.valueOrNull == null)) state = answer
        return (answer as? Loadable.Failed)?.error
    }

    private fun request(from: LocalDate, days: Long): Endpoint<Agenda> {
        val zone = ZoneId.systemDefault()
        return AgendaApi.events(from.atStartOfDay(zone).toInstant(), from.plusDays(days).atStartOfDay(zone).toInstant())
    }

    /** The newest copy that covers a day. Each is two weeks, so a new day opens on yesterday's until Foundry answers. */
    private suspend fun kept(day: LocalDate): Agenda? = (0 until STEP).firstNotNullOfOrNull { ago ->
        val earlier = request(day.minusDays(ago), STEP)
        api.cached(earlier)?.also { keptAt = api.cachedAt(earlier) }
    }

    private companion object {
        const val STEP = 14L
        /** What Foundry reads in one go is 62 days. */
        const val MOST = 56L
    }
}
