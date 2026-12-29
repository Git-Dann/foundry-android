package uk.co.gitwork.foundry.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.components.FilledButton
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.model.Agenda
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.mywork.CalendarDay
import uk.co.gitwork.foundry.mywork.MyWorkApi
import uk.co.gitwork.foundry.mywork.MyWorkItem
import uk.co.gitwork.foundry.mywork.MyWorkPlace
import uk.co.gitwork.foundry.mywork.MyWorkRow
import uk.co.gitwork.foundry.mywork.MyWorkRules
import uk.co.gitwork.foundry.shell.AppRequest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class TodayReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget get() = TodayWidget()
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        Widgets.refresh(context)
    }
}

/** What's left of the day. The to-dos are the person's own: drawn here, on their phone, and nowhere else. */
internal data class Today(val meetings: List<AgendaEvent>, val toDos: List<MyWorkItem>, val isCalendarConnected: Boolean = true) {
    val isEmpty: Boolean get() = meetings.isEmpty() && toDos.isEmpty()

    companion object {
        fun of(agenda: Agenda?, items: List<MyWorkItem>, now: Instant = Instant.now(), day: LocalDate = LocalDate.now()) = Today(
            meetings = agenda?.events.orEmpty().filter { it.isOn(day) && !it.isOver(now) && !it.allDay }.sortedBy { it.start }.take(3),
            toDos = MyWorkRules.rows(MyWorkPlace.Today, items, emptyList(), day.toString()).let { it.open + it.done }.filterIsInstance<MyWorkRow.Item>().map { it.item },
            isCalendarConnected = agenda?.connected != false,
        )
    }
}

class TodayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(180.dp, 150.dp), DpSize(220.dp, 180.dp), DpSize(300.dp, 200.dp)))
    override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(DpSize(300.dp, 200.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val api = context.foundry.api
        suspend fun read() = Widgets.read(context, WidgetKind.TODAY) {
            when (val mine = Widgets.kept(context, MyWorkApi.snapshot())) {
                is WidgetState.Ready -> WidgetState.Ready(Today.of(api.cached(todaysMeetings()), mine.value.items), mine.readAt)
                is WidgetState.Failed -> mine
                else -> WidgetState.Loading
            }
        }
        val first = read()
        provideContent { GlanceTheme { TodayContent(kept(first, ::read), Widgets.steps.collectAsState().value) } }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) =
        provideContent { GlanceTheme { TodayContent(WidgetState.Ready(Invented.today(), Instant.now())) } }
}

@Composable
internal fun TodayContent(state: WidgetState<Today>, steps: Map<String, WidgetStep> = emptyMap()) {
    val context = LocalContext.current
    WidgetFrame("Today", AppRequest.myWork(context), state, R.drawable.glyph_add, "New to-do", actionStartActivity(AppRequest.newToDo(context))) { today, readAt ->
        if (today.isEmpty) Note(if (today.isCalendarConnected) "Nothing left today" else "No to-dos today. Your calendar isn\u2019t connected.", icon = R.drawable.glyph_check_circle)
        else LazyColumn {
            items(today.meetings, { it.id.hashCode().toLong() }) { MeetingRow(it) }
            items(today.toDos, { it.id.hashCode().toLong() }) { ToDoRow(it, steps[it.id]) }
            item { AsOf(readAt) }
        }
    }
}

@Composable
private fun MeetingRow(event: AgendaEvent) {
    val context = LocalContext.current
    val now = Instant.now()
    // Join is offered from ten minutes before, as Calendar does.
    val link = event.meetLink?.takeIf { it.startsWith("https://") && Duration.between(now, event.start) <= Duration.ofMinutes(10) }
    Card(actionStartActivity(AppRequest.calendar(context))) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight()) {
                Title(event.title, lines = 1)
                Supporting(if (event.isNow(now)) "Now, until ${Dates.time(event.end)}" else "${Dates.time(event.start)} to ${Dates.time(event.end)}")
            }
            if (link != null) {
                Spacer(GlanceModifier.width(12.dp))
                FilledButton("Join", actionStartActivity(Intent(Intent.ACTION_VIEW, link.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)))
            }
        }
    }
}

@Composable
private fun ToDoRow(item: MyWorkItem, step: WidgetStep?) {
    val isDone = (step as? WidgetStep.Working)?.done ?: item.isDone
    val colours = GlanceTheme.colors
    Card(actionStartActivity(AppRequest.myWork(LocalContext.current))) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CheckBox(
                isDone, actionRunCallback<ToDoTicked>(actionParametersOf(pressed to item.id)), GlanceModifier.defaultWeight(), item.title,
                TextStyle(if (isDone) colours.onSurfaceVariant else colours.onSurface, 14.sp, textDecoration = if (isDone) TextDecoration.LineThrough else null), maxLines = 2,
            )
            item.dueTime?.takeIf { !isDone }?.let { Supporting(CalendarDay.timeLabel(it, Dates.is24Hour), GlanceModifier.padding(start = 8.dp)) }
        }
        if (step is WidgetStep.Failed) Supporting(step.why, colour = colours.error, lines = 2)
    }
}
