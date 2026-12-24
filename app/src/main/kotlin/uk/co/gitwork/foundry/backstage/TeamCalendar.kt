package uk.co.gitwork.foundry.backstage

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.BackstageAbsence
import uk.co.gitwork.foundry.core.model.BackstageApi
import uk.co.gitwork.foundry.core.model.BackstageDay
import uk.co.gitwork.foundry.core.model.BackstageHoliday
import uk.co.gitwork.foundry.core.model.CalendarConnections
import uk.co.gitwork.foundry.core.model.ClientTimeline
import uk.co.gitwork.foundry.core.model.TeamCalendarMonth
import uk.co.gitwork.foundry.core.model.TeamEvent
import uk.co.gitwork.foundry.session.AppModel
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** What shows on the team calendar, kept on this phone as the web keeps it in the browser. */
@Serializable
data class CalendarChoices(
    val hiddenCountries: Set<String> = emptySet(),
    val hiddenClients: Set<String> = emptySet(),
    /** Whose Google calendars are on. Null until they choose: their own, once it's connected. */
    val people: Set<String>? = null,
    val showsWork: Boolean = false,
    val justMe: Boolean = false,
)

/** Everything on one day. */
data class CalendarDay(
    val holidays: List<BackstageHoliday> = emptyList(),
    val leave: List<TeamCalendarMonth.Bar> = emptyList(),
    val absences: List<BackstageAbsence> = emptyList(),
    val events: List<TeamEvent> = emptyList(),
    val milestones: List<ClientTimeline.Milestone> = emptyList(),
    val work: List<ClientTimeline.Block> = emptyList(),
) {
    val isEmpty: Boolean get() = this == CalendarDay()
    /** Work that runs for weeks gets no dot: every day would have one. */
    val marks: List<CalendarMark> get() = listOfNotNull(
        CalendarMark.LEAVE.takeIf { leave.isNotEmpty() }, CalendarMark.OUT.takeIf { absences.isNotEmpty() }, CalendarMark.HOLIDAY.takeIf { holidays.isNotEmpty() },
        CalendarMark.EVENT.takeIf { events.isNotEmpty() }, CalendarMark.WORK.takeIf { milestones.isNotEmpty() },
    )
}

enum class CalendarMark { LEAVE, OUT, HOLIDAY, EVENT, WORK }

/** What one month holds, before anything is hidden. */
class CalendarMonth(
    val calendar: TeamCalendarMonth?, val absences: List<BackstageAbsence>, val events: List<TeamEvent>, val timeline: ClientTimeline?,
)

/** Each day of a month with something on it that this person wants to see. */
fun calendarDays(month: YearMonth, content: CalendarMonth, choices: CalendarChoices, me: String, myCountry: String): Map<LocalDate, CalendarDay> {
    val out = HashMap<LocalDate, CalendarDay>()
    fun on(day: LocalDate, change: CalendarDay.() -> CalendarDay) { out[day] = (out[day] ?: CalendarDay()).change() }
    val everyone = !choices.justMe
    content.calendar?.weeks.orEmpty().flatten().forEach { day ->
        on(day.date) {
            copy(
                leave = day.leave.filter { everyone || it.userId == me },
                holidays = day.holidays.filter { it.country !in choices.hiddenCountries && (everyone || it.country == myCountry) },
            )
        }
    }
    content.absences.filter { everyone || it.userId == me || (it.coverUserId == me && it.coverActive == true) }.forEach { absence ->
        BackstageDay.span(absence.start, absence.end).forEach { day -> on(day) { copy(absences = absences + absence) } }
    }
    content.events.filter { it.userId in choices.people.orEmpty() && (everyone || it.userId == me) }
        .sortedWith(compareBy({ !it.allDay }, { it.startsAt() ?: Instant.MIN }))
        .forEach { event -> event.days().forEach { day -> on(day) { copy(events = events + event) } } }
    if (choices.showsWork) content.timeline?.let { timeline ->
        timeline.milestones.filter { it.clientId !in choices.hiddenClients }.forEach { on(it.date) { copy(milestones = milestones + it) } }
        // Only this month of it: a plan can run for a year.
        timeline.blocks.filter { it.clientId !in choices.hiddenClients }.forEach { block ->
            BackstageDay.span(maxOf(block.startDate, month.atDay(1)), minOf(block.endDate, month.atEndOfMonth())).forEach { day -> on(day) { copy(work = work + block) } }
        }
    }
    return out.filterValues { !it.isEmpty }
}

/**
 * The team calendar: approved leave, who's marked out, public holidays, chosen people's Google
 * calendars and, for an Admin, clients' dated work. A month is read when it's first looked at, and
 * again when something on it changes.
 */
class TeamCalendarModel(private val app: AppModel, val backstage: BackstageModel) : ViewModel() {
    private val api = app.api
    private val key = stringPreferencesKey("backstage.calendar.${backstage.userId}")
    var choices by mutableStateOf(CalendarChoices())
        private set
    var connections by mutableStateOf<List<CalendarConnections.Member>>(emptyList())
        private set
    /** Choices and connections are in, so a month reads once and not three times. */
    var isReady by mutableStateOf(false)
        private set

    private val absences = mutableStateMapOf<YearMonth, List<BackstageAbsence>>()
    private val events = mutableStateMapOf<YearMonth, List<TeamEvent>>()
    private val timelines = mutableStateMapOf<YearMonth, ClientTimeline>()
    /** What the last read of a month couldn't get, in words. */
    val problems = mutableStateMapOf<YearMonth, String>()

    suspend fun open() {
        if (isReady) return
        app.prefs.get(key)?.let { saved -> runCatching { FoundryJson.decodeFromString<CalendarChoices>(saved) }.getOrNull()?.let { choices = it } }
        try {
            val found = api.send(BackstageApi.calendarConnections())
            connections = found.members
            val connected = found.members.map { it.id }.toSet()
            // Someone chosen before may since have disconnected theirs.
            choices = choices.copy(people = choices.people?.intersect(connected) ?: if (found.selfConnected) setOf(backstage.userId) else null)
        } catch (_: ApiError) { } // Without one the calendar is simply without meetings.
        isReady = true
    }

    fun choose(change: CalendarChoices.() -> CalendarChoices) {
        choices = choices.change()
        viewModelScope.launch { app.prefs.set(key, FoundryJson.encodeToString(choices)) }
    }

    suspend fun load(month: YearMonth) {
        val missing = mutableListOf<Pair<String, ApiError>>()
        val whose = choices.people.orEmpty()
        coroutineScope {
            fun read(part: String, work: suspend () -> Unit) = launch { try { work() } catch (failure: ApiError) { missing += part to failure } }
            read("leave and holidays") { backstage.loadMonth(month) }
            read("who\u2019s marked out") { absences[month] = api.send(BackstageApi.absences(month.year, month.monthValue)) }
            if (whose.isEmpty()) events.remove(month) else read("meetings") { events[month] = api.send(BackstageApi.teamEvents(month.year, month.monthValue, whose)).events }
            if (choices.showsWork && backstage.isAdmin) read("client work") { timelines[month] = api.send(BackstageApi.clientTimeline(month.year, month.monthValue)) }
        }
        if (missing.isEmpty()) problems.remove(month) else problems[month] = "Missing ${missing.map { it.first }.sentence()}. ${missing.first().second.message}"
    }

    fun hasLoaded(month: YearMonth) = month in backstage.months
    fun days(month: YearMonth): Map<LocalDate, CalendarDay> = calendarDays(
        month, CalendarMonth(backstage.months[month], absences[month].orEmpty(), events[month].orEmpty(), timelines[month]),
        choices, backstage.userId, backstage.me?.countryCode ?: "GB",
    )

    val countries: List<String> get() = backstage.months.values.flatMap { it.holidayCountries ?: it.weeks.flatten().flatMap { day -> day.holidays }.map { holiday -> holiday.country } }.distinct().sorted()
    /** Clients with work on what's been read, by id. */
    val clients: List<Pair<String, String>> get() =
        timelines.values.flatMap { line -> line.blocks.map { it.clientId to it.clientName } + line.milestones.map { it.clientId to it.clientName } }.distinctBy { it.first }.sortedBy { it.second }
}
