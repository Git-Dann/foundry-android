package uk.co.gitwork.foundry.backstage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.SportsScore
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.agenda.openOutside
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.LeaveType
import uk.co.gitwork.foundry.core.model.TeamCalendarMonth
import uk.co.gitwork.foundry.core.model.TeamEvent
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val MIDDLE = 600

/** A month, and under it what's on the chosen day, as Google Calendar's month sits over its schedule. */
@Composable
fun TeamCalendarScreen() {
    val model = sessionModel { BackstageModel(it) }
    val team = sessionModel { TeamCalendarModel(it, model) }
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    val start = remember { YearMonth.now() }
    val pager = rememberPagerState(MIDDLE) { MIDDLE * 2 }
    fun monthAt(page: Int) = start.plusMonths((page - MIDDLE).toLong())
    val month = monthAt(pager.settledPage)
    var chosen by rememberSaveable { mutableStateOf(today) }
    var choosing by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<BackstageSheet?>(null) }

    fun go(day: LocalDate) {
        chosen = day
        scope.launch { pager.animateScrollToPage(MIDDLE + ChronoUnit.MONTHS.between(start, YearMonth.from(day)).toInt()) }
    }
    LaunchedEffect(Unit) {
        if (model.team.isEmpty()) model.reload()
        team.open()
    }
    LaunchedEffect(month, team.isReady, team.choices.people, team.choices.showsWork, model.calendarVersion) { if (team.isReady) team.load(month) }
    // The list under the month is always about a day in it.
    LaunchedEffect(month) { if (YearMonth.from(chosen) != month) chosen = if (YearMonth.from(today) == month) today else month.atDay(1) }

    ErrorSnackbar(model.error) { model.error = null }
    DetailPage("Team calendar", navigator::back, actions = {
        if (chosen != today) IconButton({ go(today) }) { Icon(Icons.Rounded.Today, "Go to today") }
        IconButton({ choosing = true }) { Icon(Icons.Rounded.Tune, "What shows") }
    }) { padding ->
        Refreshable({ team.load(month) }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                item("scope") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = 12.dp)) {
                        listOf("Everyone" to false, "Just you" to true).forEachIndexed { index, (label, justMe) ->
                            SegmentedButton(team.choices.justMe == justMe, { team.choose { copy(justMe = justMe) } }, SegmentedButtonDefaults.itemShape(index, 2)) { Text(label) }
                        }
                    }
                }
                item("month") {
                    Card(Modifier.padding(horizontal = PageMargin).fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = FoundryTheme.card)) {
                        Column(Modifier.widthIn(max = 560.dp).align(Alignment.CenterHorizontally).padding(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(Dates.month(monthAt(pager.currentPage).atDay(1)), Modifier.weight(1f).padding(start = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMediumEmphasized)
                                IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month") }
                                IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month") }
                            }
                            HorizontalPager(pager, verticalAlignment = Alignment.Top) { page ->
                                val shown = monthAt(page)
                                MonthGrid(shown, team.days(shown), chosen, today) { chosen = it }
                            }
                        }
                    }
                }
                team.problems[month]?.let { problem -> item("problem") { GroupRow("Some of this didn\u2019t load", Modifier.padding(top = 8.dp), supporting = "$problem Tap to try again.", titleLines = 4) { scope.launch { team.load(month) } } } }
                header(Dates.full(chosen), key = "day")
                day(team, month, chosen, { sheet = it }, { link -> openOutside(context, link) }) { id ->
                    scope.launch { try { sheet = BackstageSheet.Leave(model.find(id).id) } catch (failure: ApiError) { model.error = failure } }
                }
            }
        }
    }
    if (choosing) ShowsSheet(team) { choosing = false }
    BackstageSheets(sheet, model) { sheet = it }
}

/** Google's date picker can't mark its days, so this draws the same grid with a dot for each kind of thing. */
@Composable
private fun MonthGrid(month: YearMonth, days: Map<LocalDate, CalendarDay>, chosen: LocalDate, today: LocalDate, onChoose: (LocalDate) -> Unit) {
    val first = month.atDay(1)
    val monday = first.minusDays((first.dayOfWeek.value - 1).toLong())
    Column {
        Row(Modifier.clearAndSetSemantics {}) {
            DayOfWeek.entries.forEach {
                Text(it.getDisplayName(TextStyle.NARROW, Locale.UK), Modifier.weight(1f).padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
            }
        }
        // Always six weeks, so the page doesn't jump as you swipe.
        repeat(6) { week ->
            Row {
                repeat(7) { column ->
                    val day = monday.plusDays((week * 7 + column).toLong())
                    if (YearMonth.from(day) != month) Box(Modifier.weight(1f).heightIn(min = 52.dp))
                    else DayCell(day, days[day]?.marks.orEmpty(), day == chosen, day == today, Modifier.weight(1f)) { onChoose(day) }
                }
            }
        }
    }
}

@Composable
private fun DayCell(day: LocalDate, marks: List<CalendarMark>, isChosen: Boolean, isToday: Boolean, modifier: Modifier, onChoose: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val words = listOfNotNull(Dates.full(day), "today".takeIf { isToday }, marks.joinToString(", ") { it.words }.ifEmpty { null }).joinToString(", ")
    Column(
        modifier.heightIn(min = 52.dp).clip(MaterialTheme.shapes.medium).selectable(isChosen, role = Role.Button, onClick = onChoose)
            .clearAndSetSemantics { contentDescription = words; selected = isChosen },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (isChosen) colours.primary else Color.Transparent), Alignment.Center) {
            Text("${day.dayOfMonth}", style = if (isToday) MaterialTheme.typography.bodyMediumEmphasized else MaterialTheme.typography.bodyMedium, color = if (isChosen) colours.onPrimary else if (isToday) colours.primary else colours.onSurface)
        }
        Row(Modifier.height(12.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
            marks.take(4).forEach { Box(Modifier.size(6.dp).background(it.colour, CircleShape)) }
        }
    }
}

private class DayThing(val key: String, val mark: CalendarMark, val icon: ImageVector, val title: String, val detail: String, val opensCall: Boolean = false, val onClick: (() -> Unit)? = null)

private fun LazyListScope.day(team: TeamCalendarModel, month: YearMonth, chosen: LocalDate, open: (BackstageSheet) -> Unit, join: (String) -> Unit, openLeave: (String) -> Unit) {
    val model = team.backstage
    val day = team.days(month)[chosen]
    if (day == null) {
        item("nothing") {
            if (team.hasLoaded(month) || month in team.problems) GroupRow(if (team.hasLoaded(month)) "Nothing on this day" else "This month didn\u2019t load")
            else Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { LoadingIndicator() }
        }
        return
    }
    fun name(id: String, name: String) = if (id == model.userId) "You" else name
    val things = buildList {
        day.holidays.forEach { add(DayThing("holiday:${it.country}:${it.name}", CalendarMark.HOLIDAY, Icons.Rounded.Flag, it.name, countryName(it.country) + if (it.isDayOff) "" else ", not a day off")) }
        day.leave.forEach { bar ->
            // The server keeps the details from everyone but the person and approvers, so for others there's nothing to open.
            val opens = bar.userId == model.userId || model.canApproveLeave
            add(DayThing("leave:${bar.leaveRequestId}", CalendarMark.LEAVE, Icons.Rounded.BeachAccess, name(bar.userId, bar.userName), bar.detail(model.userId), onClick = if (opens) ({ openLeave(bar.leaveRequestId) }) else null))
        }
        day.absences.forEach { absence ->
            add(DayThing("absence:${absence.id}", CalendarMark.OUT, Icons.Rounded.PersonOff, name(absence.userId, absence.userName), listOfNotNull(absence.label, absence.cover).joinToString(" \u00B7 ")) {
                model.know(absence)
                open(BackstageSheet.Absence(absence.id))
            })
        }
        day.events.forEach { event ->
            add(DayThing(
                "event:${event.userId}:${event.id}", if (event.outOfOffice) CalendarMark.OUT else CalendarMark.EVENT, if (event.outOfOffice) Icons.Rounded.Bedtime else Icons.Rounded.Event,
                event.summary, listOfNotNull(event.time, event.userName.takeIf { event.userId != model.userId }).joinToString(" \u00B7 "), event.meetLink != null, event.meetLink?.let { link -> { join(link) } },
            ))
        }
        day.milestones.forEach { add(DayThing("milestone:${it.id}", CalendarMark.WORK, Icons.Rounded.SportsScore, it.name, "${it.clientName} \u00B7 Milestone")) }
        day.work.forEach { add(DayThing("work:${it.id}", CalendarMark.WORK, Icons.Rounded.Construction, it.name, "${it.clientName} \u00B7 ${Math.round(it.progress)}% done")) }
    }
    group(things, { it.key }) { thing, position ->
        GroupRow(
            thing.title, Modifier.animateItem(), position, supporting = thing.detail, leading = { Icon(thing.icon, null, tint = thing.mark.colour) },
            trailing = if (thing.opensCall) { { Icon(Icons.Rounded.Videocam, "Join the call") } } else null, onClick = thing.onClick,
        )
    }
}

private fun TeamCalendarMonth.Bar.detail(me: String): String =
    (if (type == LeaveType.OTHER && userId != me) "Off" else type.label) + if (isHalfDayHere == true) ", half day" else ""

private val TeamEvent.time: String get() {
    val from = startsAt().takeIf { !allDay } ?: return "All day"
    val until = endsAt()?.takeIf { it > from } ?: return Dates.time(from)
    return "${Dates.time(from)} \u2013 ${Dates.time(until)}"
}

private val CalendarMark.colour: Color @Composable get() = when (this) {
    CalendarMark.LEAVE -> FoundryTheme.severity.success
    CalendarMark.OUT -> FoundryTheme.severity.warning
    CalendarMark.HOLIDAY -> MaterialTheme.colorScheme.outline
    CalendarMark.EVENT -> MaterialTheme.colorScheme.primary
    CalendarMark.WORK -> MaterialTheme.colorScheme.tertiary
}
private val CalendarMark.words: String get() = when (this) {
    CalendarMark.LEAVE -> "leave"
    CalendarMark.OUT -> "someone out"
    CalendarMark.HOLIDAY -> "public holiday"
    CalendarMark.EVENT -> "meetings"
    CalendarMark.WORK -> "client milestone"
}

/** Whose holidays, meetings and client work are on the calendar. */
@Composable
private fun ShowsSheet(team: TeamCalendarModel, onDismiss: () -> Unit) = FoundrySheet(onDismiss, "What shows") {
    val choices = team.choices
    fun Set<String>.with(id: String, on: Boolean) = if (on) this + id else this - id
    val countries = team.countries
    if (countries.isNotEmpty()) SectionHeader("Public holidays")
    countries.forEachIndexed { index, country ->
        SwitchRow(countryName(country), country !in choices.hiddenCountries, RowPosition(index, countries.size)) { on -> team.choose { copy(hiddenCountries = hiddenCountries.with(country, !on)) } }
    }
    if (team.connections.isNotEmpty()) SectionHeader("Meetings")
    team.connections.forEachIndexed { index, person ->
        SwitchRow(if (person.isSelf) "Yours" else person.name, person.id in choices.people.orEmpty(), RowPosition(index, team.connections.size)) { on -> team.choose { copy(people = people.orEmpty().with(person.id, on)) } }
    }
    if (team.backstage.isAdmin) {
        SectionHeader("Client work")
        val clients = if (choices.showsWork) team.clients else emptyList()
        SwitchRow("Milestones and dated work", choices.showsWork, RowPosition(0, clients.size + 1)) { on -> team.choose { copy(showsWork = on) } }
        clients.forEachIndexed { index, (id, name) ->
            SwitchRow(name, id !in choices.hiddenClients, RowPosition(index + 1, clients.size + 1)) { on -> team.choose { copy(hiddenClients = hiddenClients.with(id, !on)) } }
        }
    }
}
