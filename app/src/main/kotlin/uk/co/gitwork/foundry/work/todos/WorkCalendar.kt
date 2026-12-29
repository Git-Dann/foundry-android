package uk.co.gitwork.foundry.work.todos

import java.time.temporal.ChronoUnit
import java.time.YearMonth
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.mywork.CalendarDay
import uk.co.gitwork.foundry.mywork.MyWorkRow
import uk.co.gitwork.foundry.mywork.MyWorkRules
import uk.co.gitwork.foundry.mywork.MyWorkState
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.RowPosition
import java.time.DayOfWeek
import java.time.format.TextStyle as DayName
import java.util.Locale

/** A month with a dot under every day that has something, and the chosen day's rows with it. */
@Composable
fun WorkCalendar(state: MyWorkState, day: String, onDay: (String) -> Unit, bottom: Dp, row: @Composable (MyWorkRow, RowPosition, Modifier) -> Unit) {
    var month by rememberSaveable { mutableStateOf(day.take(7) + "-01") }
    val weeks = remember(month) { sixWeeks(month) }
    val rows = MyWorkRules.calendarRows(state.items, state.tasks, weeks.first().first(), weeks.last().last())
    val busy = rows.filter { it !is MyWorkRow.Item || !it.item.isDone }.mapNotNull { it.day }.toSet()
    val dayRows = rows.filter { it.day == day }
    val pager = rememberPagerState(pageOf(month)) { MONTHS }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.settledPage) { month = monthAt(pager.settledPage) }
    // A day chosen from another month, or Today.
    LaunchedEffect(month) { if (pageOf(month) != pager.settledPage) pager.animateScrollToPage(pageOf(month)) }

    fun LazyListScope.chosenDay() {
        header(CalendarDay.parse(day)?.let(Dates::full).orEmpty(), key = "header:day")
        if (dayRows.isEmpty()) item(key = "nothing") { GroupNote("Nothing on this day") }
        group(dayRows, key = { it.id }) { item, position -> row(item, position, Modifier.animateItem()) }
    }
    val grid = @Composable { MonthGrid(month, pager, day, busy, { scope.launch { pager.animateScrollToPage(pager.currentPage + it.toInt()) } }, onToday = { CalendarDay.today().let { month = it.take(7) + "-01"; onDay(it) } }, onDay = {
        onDay(it)
        month = it.take(7) + "-01"
    }) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = bottom)) { grid() }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = bottom)) { chosenDay() }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
                item(key = "month") { grid() }
                chosenDay()
            }
        }
    }
}

// Fifty years either way.
private const val MONTHS = 1200
private fun monthAt(page: Int): String = YearMonth.now().plusMonths((page - MONTHS / 2).toLong()).atDay(1).toString()
private fun sixWeeks(month: String): List<List<String>> {
    val first = CalendarDay.parse(CalendarDay.monthGrid(month).first().first()) ?: return emptyList()
    return List(6) { week -> List(7) { first.plusDays((week * 7 + it).toLong()).toString() } }
}
private fun pageOf(month: String): Int = MONTHS / 2 + ChronoUnit.MONTHS.between(YearMonth.now(), YearMonth.parse(month.take(7))).toInt()

/** Google's date picker can't mark the busy days, so this is a month grid in its measurements. */
@Composable
private fun MonthGrid(month: String, pager: PagerState, day: String, busy: Set<String>, onTurn: (Long) -> Unit, onToday: () -> Unit, onDay: (String) -> Unit) {
    val first = CalendarDay.parse(month) ?: return
    val today = CalendarDay.today()
    Column(Modifier.padding(horizontal = PageMargin)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(Dates.month(first), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMediumEmphasized)
            if (!today.startsWith(month.take(7))) TextButton(onToday) { Text("Today") }
            IconButton({ onTurn(-1) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month") }
            IconButton({ onTurn(1) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month") }
        }
        // The numbers belong to a picture of a month: past this size they'd run into each other.
        val density = LocalDensity.current
        val text = MaterialTheme.typography.bodyLarge.capped(density.fontScale)
        Row(Modifier.fillMaxWidth()) {
            DayOfWeek.entries.forEach { weekday ->
                Text(
                    weekday.getDisplayName(DayName.NARROW, Locale.UK), Modifier.weight(1f).clearAndSetSemantics {}, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium.capped(density.fontScale), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Always six weeks, so the list under it stays put as you swipe.
        HorizontalPager(pager, Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, beyondViewportPageCount = 1) { page ->
            val shown = monthAt(page)
            Column {
                sixWeeks(shown).forEach { week ->
                    Row(Modifier.fillMaxWidth()) {
                        week.forEach { date ->
                            DayCell(date, text, isIn = date.startsWith(shown.take(7)), isToday = date == today, isChosen = date == day, isBusy = date in busy, Modifier.weight(1f)) { onDay(date) }
                        }
                    }
                }
            }
        }
    }
}

private fun TextStyle.capped(scale: Float): TextStyle = if (scale <= 1.3f) this else copy(fontSize = fontSize * (1.3f / scale), lineHeight = lineHeight * (1.3f / scale))

@Composable
private fun DayCell(date: String, text: TextStyle, isIn: Boolean, isToday: Boolean, isChosen: Boolean, isBusy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val parsed = CalendarDay.parse(date) ?: return
    val ink = when {
        isChosen -> colours.onPrimary
        isToday -> colours.primary
        isIn -> colours.onSurface
        else -> colours.onSurfaceVariant.copy(alpha = 0.6f)
    }
    Box(
        modifier.height(48.dp).selectable(isChosen, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = Dates.full(parsed) + if (isBusy) ", has something on" else "" },
        Alignment.Center,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(if (isChosen) colours.primary else Color.Transparent)
                .then(if (isToday && !isChosen) Modifier.border(1.dp, colours.primary, CircleShape) else Modifier),
            Alignment.Center,
        ) {
            Text("${parsed.dayOfMonth}", Modifier.clearAndSetSemantics {}, color = ink, style = text)
            if (isBusy) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(4.dp).background(ink, CircleShape))
        }
    }
}
