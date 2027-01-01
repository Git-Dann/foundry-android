package uk.co.gitwork.foundry.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.agenda.isJoinable
import uk.co.gitwork.foundry.agenda.openOutside
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.core.model.ExpenseClaim
import uk.co.gitwork.foundry.core.model.HomeTask
import uk.co.gitwork.foundry.core.model.LeaveRequest
import uk.co.gitwork.foundry.core.model.MyDay
import uk.co.gitwork.foundry.core.model.NeedsYouGroup
import uk.co.gitwork.foundry.core.model.PulseStats
import uk.co.gitwork.foundry.core.model.StandupRoster
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.NeedsYouAboutRoute
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.wiki.Share
import uk.co.gitwork.foundry.wiki.Shares
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// Home is what to do next, not how many of everything there are. Each part is a card to act on where
// it stands; a part with nothing to say isn't there.

/** A part of Home: its title, with a way into the whole of it, as Google Home and Play head theirs. */
@Composable
fun HomePart(title: String, modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().padding(top = 24.dp)) {
        Row(
            (if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = "Show all", onClick = onOpen))
                .fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = PageMargin + 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLargeEmphasized)
            if (onOpen != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }

/** The surface of every card on Home. */
@Composable
fun HomeCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null, colour: Color = FoundryTheme.card, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.extraLarge
    val press = if (onClick == null) Modifier else Modifier.combinedClickable(onLongClickLabel = "More actions".takeIf { onLongClick != null }, onLongClick = onLongClick, onClick = onClick)
    Card(modifier, shape, CardDefaults.cardColors(colour, MaterialTheme.colorScheme.onSurface)) {
        Column(Modifier.fillMaxSize().clip(shape).then(press).padding(16.dp), Arrangement.spacedBy(12.dp), content = content)
    }
}

/** Cards side by side, all as tall as the tallest, with the next one showing at the edge. One on its own takes the full width. */
@Composable
fun <T> HomeShelf(items: List<T>, itemKey: (T) -> Any, share: Float = 0.84f, card: @Composable (T, Modifier) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val room = maxWidth - PageMargin * 2
    val width = if (items.size == 1) minOf(room, 560.dp) else minOf(room * share, 400.dp * (share / 0.84f))
    Row(
        Modifier.horizontalScroll(rememberScrollState()).height(IntrinsicSize.Max).padding(horizontal = PageMargin),
        Arrangement.spacedBy(8.dp),
    ) { items.forEach { item -> key(itemKey(item)) { card(item, Modifier.width(width).fillMaxHeight()) } } }
}

// Today

/** What's on or next, with Join when it's time, over the day drawn as a line; and your own update, when it's one you send. */
@Composable
fun TodayCard(
    timed: List<AgendaEvent>, next: AgendaEvent?, later: Pair<LocalDate, AgendaEvent>?, unavailable: String?, reading: Boolean, update: MyDay.Update?, now: Instant,
    onCalendar: () -> Unit, onEvent: (AgendaEvent) -> Unit, onStandup: () -> Unit, modifier: Modifier = Modifier,
) = HomeCard(modifier.fillMaxWidth()) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val context = LocalContext.current
    if (reading) Waiting("Checking your calendar\u2026")
    else if (unavailable != null) Text(unavailable, color = quiet)
    else if (next != null) Row(Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Show the details") { onEvent(next) }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        val joinable = next.isJoinable(now)
        Column(Modifier.weight(1f)) {
            Text(next.whenItIs(now), color = if (joinable) MaterialTheme.colorScheme.primary else quiet, style = MaterialTheme.typography.titleSmall)
            Text(next.title, style = MaterialTheme.typography.headlineSmallEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val detail = listOfNotNull(next.place ?: "Video call".takeIf { next.joinUrl != null }, "${next.attendees + 1} people".takeIf { next.attendees > 0 })
            if (detail.isNotEmpty()) Text(detail.joinToString(" \u00B7 "), color = quiet, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        next.joinUrl?.takeIf { joinable }?.let { url ->
            Button({ openOutside(context, url) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                Icon(Icons.Rounded.Videocam, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text("Join")
            }
        }
    } else Column {
        Text("Nothing else today", style = MaterialTheme.typography.headlineSmallEmphasized)
        later?.let { (day, event) ->
            Text("${Dates.day(day)}: ${event.title}${if (event.allDay) "" else " at ${Dates.time(event.start)}"}", color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    if (timed.isNotEmpty()) DayLine(timed, now, Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Open your calendar", onClick = onCalendar))
    if (update != null) {
        val evening = now.atZone(ZoneId.systemDefault()).hour >= 13
        val part = if (evening) "evening" else "morning"
        if ((if (evening) update.pmPushedAt else update.amPushedAt) == null) FilledTonalButton(onStandup, Modifier.fillMaxWidth()) { Text("Send your $part update") }
        else Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(onClickLabel = "See your update", onClick = onStandup), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), tint = FoundryTheme.severity.success)
            Text("Your $part update is sent", color = quiet, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

internal fun AgendaEvent.whenItIs(now: Instant): String {
    if (isNow(now)) return "Now, until ${Dates.time(end)}"
    val minutes = (Duration.between(now, start).seconds + 59) / 60
    return if (minutes <= 60) "In $minutes ${if (minutes == 1L) "minute" else "minutes"}" else "Next, at ${Dates.time(start)}"
}

/** Side by side when they overlap: each goes in the first row that's free. */
internal fun lanes(events: List<AgendaEvent>): List<Int> {
    val ends = mutableListOf<Instant>()
    return events.map { event ->
        val free = ends.indexOfFirst { it <= event.start }
        if (free >= 0) free.also { ends[it] = event.end } else { ends += event.end; ends.lastIndex }
    }
}

/** The working day as a line: each event where it falls, what's gone faded, and now marked in red as Calendar marks it. */
@Composable
private fun DayLine(events: List<AgendaEvent>, now: Instant, modifier: Modifier) {
    val zone = ZoneId.systemDefault()
    val midnight = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
    val from = maxOf(midnight, minOf(events.minOf { it.start }, midnight.plus(8, ChronoUnit.HOURS)))
    val to = minOf(midnight.plus(24, ChronoUnit.HOURS), maxOf(events.maxOf { it.end }, midnight.plus(18, ChronoUnit.HOURS)))
    val rows = remember(events) { lanes(events) }
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val line = MaterialTheme.colorScheme.outlineVariant
    val bar = MaterialTheme.colorScheme.primary
    val red = MaterialTheme.colorScheme.error
    val card = FoundryTheme.card
    val described = "Your day: ${events.joinToString { "${it.title} at ${Dates.time(it.start)}" }}"
    val text = measurer.measure("00", label).size
    val lane = 18.dp
    Canvas(modifier.fillMaxWidth().padding(vertical = 4.dp).semantics { contentDescription = described }.height(lane * (rows.max() + 1) + with(androidx.compose.ui.platform.LocalDensity.current) { text.height.toDp() } + 8.dp)) {
        fun x(at: Instant) = size.width * (Duration.between(from, at).seconds.toFloat() / Duration.between(from, to).seconds).coerceIn(0f, 1f)
        val floor = lane.toPx() * (rows.max() + 1)
        var hour = from.atZone(zone).truncatedTo(ChronoUnit.HOURS).let { if (it.toInstant() < from) it.plusHours(1) else it }
        while (hour.toInstant() < to) {
            val at = x(hour.toInstant())
            drawLine(line, Offset(at, 0f), Offset(at, floor))
            val words = measurer.measure("%02d".format(hour.hour), label)
            if (at + words.size.width <= size.width) drawText(words, topLeft = Offset(at, floor + 6.dp.toPx()))
            hour = hour.plusHours(2)
        }
        events.zip(rows).forEach { (event, row) ->
            val start = x(event.start)
            val width = maxOf(x(event.end) - start, 6.dp.toPx())
            drawRoundRect(bar.copy(alpha = if (event.isOver(now)) 0.3f else 1f), Offset(start, row * lane.toPx() + 2.dp.toPx()), Size(width, lane.toPx() - 4.dp.toPx()), CornerRadius(5.dp.toPx()))
        }
        if (now > from && now < to) {
            val at = x(now)
            drawLine(card, Offset(at, 0f), Offset(at, floor), 5.dp.toPx())
            drawLine(red, Offset(at, 0f), Offset(at, floor), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(red, 4.dp.toPx(), Offset(at, 0f))
        }
    }
}

// Needs you

/** A client that needs you: what for, most pressing first, and the thing to do about it. */
@Composable
fun NeedsYouCard(group: NeedsYouGroup, model: HomeModel, modifier: Modifier, onOpen: () -> Unit) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val item = group.first
    val client = model.client(group.clientName)
    val name = group.clientName ?: item.sourceName
    val logo = app.api.absoluteUrl(client?.logoUrl)
    var menu by remember { mutableStateOf(false) }
    @Composable fun card() = HomeCard(
        modifier, onOpen, { menu = true },
        if (group.clientName == null) FoundryTheme.card else MaterialTheme.colorScheme.secondaryContainer,
    ) {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (group.clientName != null) ClientMark(name, logo, client?.brandColour, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                item.since?.let { Text(Dates.ago(it), color = quiet, style = MaterialTheme.typography.bodySmall) }
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "More for ${item.title}") }
                NeedsYouMenu(item, model, menu) { menu = false }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
            listOf(item.detail, item.why).firstOrNull { it.isNotEmpty() }?.let { Text(it, color = quiet, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val action = item.primaryAction?.takeIf { it.runsInOneTap && !it.isDismissal }
            Button({ if (action != null) model.run(action, item) else onOpen() }) { Text(action?.title ?: item.action) }
            if (group.items.size > 1) OutlinedButton({ navigator.open(NeedsYouAboutRoute(group.key, name)) }) { Text("${group.items.size - 1} more") }
        }
    }
    if (group.clientName == null) card() else ClientTheme(name, logo, client?.brandColour) { card() }
}

// Tasks

/** One of your tasks: whose it is, what it is, when it's wanted, and a circle to tick. */
@Composable
fun TaskCard(task: HomeTask, model: HomeModel, modifier: Modifier) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
    val done = model.isTicked(task)
    val client = model.client(task.client.name)
    var menu by remember { mutableStateOf(false) }
    HomeCard(modifier, { navigator.open(TaskRoute(task.id, task.client.slug, task.title)) }, { menu = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ClientMark(task.client.name, app.api.absoluteUrl(client?.logoUrl), client?.brandColour, size = 32.dp)
            Spacer(Modifier.weight(1f))
            IconButton({
                haptics.performHapticFeedback(if (done) HapticFeedbackType.ToggleOff else HapticFeedbackType.Confirm)
                model.toggle(task)
            }) {
                Icon(
                    if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (done) "Mark ${task.title} as not done" else "Mark ${task.title} as done",
                    tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TaskMenu(task, model, menu) { menu = false }
        }
        Text(
            task.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
            textDecoration = if (done) TextDecoration.LineThrough else null,
        )
        Text(
            task.due(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (task.isOverdue() && !done) FoundryTheme.severity.danger else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun HomeTask.due(today: LocalDate = LocalDate.now()): String {
    val day = dueDate?.localDay() ?: return client.name
    return when (val days = ChronoUnit.DAYS.between(today, day)) {
        in Long.MIN_VALUE..-2 -> "${-days} days overdue"
        -1L -> "Due yesterday"
        0L -> "Due today"
        1L -> "Due tomorrow"
        else -> "Due ${Dates.short(day, today)}"
    }
}

// Approvals

/** Leave or money someone is waiting to hear about, answered where it stands. */
sealed interface Ask {
    data class Leave(val request: LeaveRequest) : Ask
    data class Expense(val claim: ExpenseClaim) : Ask

    val key: String get() = when (this) { is Leave -> "leave:${request.id}"; is Expense -> "expense:${claim.id}" }
    val person: LeaveRequest.Person get() = when (this) { is Leave -> request.user; is Expense -> claim.user }
}

@Composable
fun AskCard(ask: Ask, model: HomeModel, modifier: Modifier, onOpen: () -> Unit) {
    val app = LocalApp.current
    val first = ask.person.name.substringBefore(' ')
    var declining by remember { mutableStateOf(false) }
    fun answer(yes: Boolean) = when (ask) { is Ask.Leave -> model.decide(ask.request, yes); is Ask.Expense -> model.review(ask.claim, yes) }
    HomeCard(modifier, onOpen) {
        Row(Modifier.weight(1f), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Avatar(ask.person.name, app.api.absoluteUrl(ask.person.avatarUrl), size = 48.dp)
            Column {
                Text(
                    when (ask) { is Ask.Leave -> "$first would like ${ask.request.length} off"; is Ask.Expense -> "$first is owed ${money(ask.claim.amount, ask.claim.currency)}" },
                    style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when (ask) { is Ask.Leave -> "${ask.request.typeLabel} \u00B7 ${Dates.range(ask.request.startDate.localDay(), ask.request.endDate.localDay())}"; is Ask.Expense -> ask.claim.title },
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ declining = true }, Modifier.weight(1f)) { Text("Decline", maxLines = 1) }
            Button({ answer(true) }, Modifier.weight(1f)) { Text("Approve", maxLines = 1) }
        }
    }
    if (declining) ConfirmDialog(if (ask is Ask.Leave) "Decline $first\u2019s leave?" else "Decline $first\u2019s expense?", confirm = "Decline", onDismiss = { declining = false }) {
        declining = false
        answer(false)
    }
}

// Team

/** The day's update, by face: who it's waiting for first, then who's sent it. */
@Composable
fun TeamCard(roster: StandupRoster, modifier: Modifier, now: LocalTime = LocalTime.now(), onOpen: () -> Unit) {
    val app = LocalApp.current
    val evening = now.hour >= 13
    val part = if (evening) "evening" else "morning"
    fun sent(person: StandupRoster.Person) = (if (evening) person.pmPushedAt else person.amPushedAt) != null
    val people = roster.devs.sortedBy { sent(it) }
    val count = roster.devs.count(::sent)
    val shape = MaterialTheme.shapes.extraLarge
    Card(onOpen, modifier.fillMaxWidth(), shape = shape, colors = CardDefaults.cardColors(FoundryTheme.card, MaterialTheme.colorScheme.onSurface)) {
        Text(
            when (count) { roster.devs.size -> "Everyone\u2019s $part update is in"; 0 -> "No $part updates yet"; else -> "$count of ${roster.devs.size} $part updates are in" },
            Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp), style = MaterialTheme.typography.titleMediumEmphasized,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            people.forEach { person ->
                val has = sent(person)
                Column(
                    Modifier.widthIn(min = 56.dp).semantics(mergeDescendants = true) { contentDescription = if (has) "sent" else "not sent yet" },
                    Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
                ) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        Avatar(person.user.name, app.api.absoluteUrl(person.user.avatarUrl), Modifier.alpha(if (has) 1f else 0.4f), 52.dp)
                        if (has) Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), tint = FoundryTheme.severity.success)
                    }
                    Text(
                        person.user.name.substringBefore(' '), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        color = if (has) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// How things stand

/** How ready the scanned projects are: said in words, then drawn as one bar. */
@Composable
fun PulseCard(stats: PulseStats, modifier: Modifier, onOpen: () -> Unit) = HomeCard(modifier.fillMaxWidth(), onOpen) {
    val tiers = stats.healthTiers
    Text(
        when (tiers.red) { 0 -> "No project is at risk"; 1 -> "1 project isn\u2019t ready to launch"; else -> "${tiers.red} projects aren\u2019t ready to launch" },
        style = MaterialTheme.typography.titleMediumEmphasized,
    )
    val colours = FoundryTheme.severity
    Shares(listOf(Share("ready", tiers.green, colours.success), Share("nearly", tiers.amber, colours.warning), Share("not ready", tiers.red, colours.danger)))
}
