package uk.co.gitwork.foundry.agenda

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.DayPicker
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Your own calendar as Google Calendar's schedule shows it: the days that have something, two weeks at a time. */
@Composable
fun AgendaScreen() {
    val model = sessionModel { AgendaModel(it.api) }
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val now by rememberNow()
    var picking by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<AgendaEvent?>(null) }

    LifecycleResumeEffect(model) {
        val reading = scope.launch { model.refresh() }
        onPauseOrDispose { reading.cancel() }
    }
    var stuck by remember { mutableStateOf(false) }
    DetailPage(
        "Calendar", navigator::back, subtitle = Dates.month(model.start),
        actions = {
            if (model.start != LocalDate.now()) IconButton({ scope.launch { model.show(LocalDate.now()) } }) { Icon(Icons.Rounded.Today, "Go to today") }
            IconButton({ picking = true }) { Icon(Icons.Rounded.CalendarMonth, "Go to a date") }
        },
    ) { padding ->
        LoadableContent(model.state, { scope.launch { model.refresh() } }, Modifier.padding(padding)) { agenda ->
            val days = model.days
            when {
                !agenda.connected -> EmptyState("Calendar isn\u2019t connected", agenda.reason ?: "Connect Google in Foundry on the web.", Modifier.padding(padding), Icons.Rounded.Event)
                else -> Refreshable({ model.refresh() }) {
                    if (days.isEmpty() && !model.hasMore) return@Refreshable EmptyState("Nothing on", "There\u2019s nothing in your calendar for the next eight weeks.", Modifier.padding(padding), Icons.Rounded.Event)
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                        items(days, key = { it.first.toString() }) { (day, events) ->
                            Row(Modifier.padding(bottom = 16.dp).animateItem()) {
                                DayMark(day)
                                Column(Modifier.weight(1f)) {
                                    events.forEachIndexed { index, event -> AgendaRow(event, now, RowPosition(index, events.size)) { opened = event } }
                                }
                            }
                        }
                        if (model.hasMore) item("more") {
                            // Keyed by what's there, so the next lot is asked for once these are in.
                            LaunchedEffect(agenda, stuck) { if (!stuck) stuck = model.loadMore() != null }
                            if (stuck) TextButton({ stuck = false }, Modifier.fillMaxWidth().padding(16.dp)) { Text("Couldn\u2019t load more. Try again") }
                            else Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { LoadingIndicator() }
                        }
                    }
                }
            }
        }
    }
    if (picking) DayPicker(model.start, onDismiss = { picking = false }) { picking = false; scope.launch { model.show(it) } }
    opened?.let { AgendaEventSheet(it) { opened = null } }
}

/** The day in the margin beside its events, today's on a filled disc. */
@Composable
private fun DayMark(day: LocalDate) {
    val isToday = day == LocalDate.now()
    val colours = MaterialTheme.colorScheme
    Column(
        Modifier.padding(start = PageMargin, top = 4.dp).widthIn(min = 40.dp).clearAndSetSemantics { heading(); contentDescription = Dates.full(day) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.UK), style = MaterialTheme.typography.labelMedium, color = if (isToday) colours.primary else colours.onSurfaceVariant)
        Box(
            Modifier.defaultMinSize(40.dp, 40.dp).then(if (isToday) Modifier.background(colours.primary, CircleShape) else Modifier).padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) { Text("${day.dayOfMonth}", style = MaterialTheme.typography.titleLarge, color = if (isToday) colours.onPrimary else colours.onSurface) }
    }
}
