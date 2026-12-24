package uk.co.gitwork.foundry.agenda

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.delay
import uk.co.gitwork.foundry.core.model.AgendaEvent
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SheetButtons
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** The time now, moving on each minute, so Join appears when a call is about to start. */
@Composable
fun rememberNow(): State<Instant> = produceState(Instant.now()) {
    while (true) { delay(60_000 - System.currentTimeMillis() % 60_000); value = Instant.now() }
}

/** From ten minutes before it starts until it ends. */
fun AgendaEvent.isJoinable(now: Instant): Boolean = !allDay && now >= start - Duration.ofMinutes(10) && now < end

/** When it is, what it is and where. A call that's on, or about to be, has Join on the row. */
@Composable
fun AgendaRow(event: AgendaEvent, now: Instant, position: RowPosition, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val context = LocalContext.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val url = event.joinUrl?.takeIf { event.isJoinable(now) }
    GroupRow(
        modifier, position,
        supporting = event.detail(now)?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        overline = { Text(if (event.allDay) "All day" else "${Dates.time(event.start)} \u2013 ${Dates.time(event.end)}") },
        trailing = url?.let { { Button({ openOutside(context, it) }) { Text("Join") } } },
        onClick = onOpen,
    ) { Text(event.title, color = if (event.isOver(now)) quiet else LocalContentColor.current, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

private fun AgendaEvent.detail(now: Instant): String? = listOfNotNull(
    "Now".takeIf { isNow(now) },
    place ?: "Video call".takeIf { joinUrl != null },
    "${attendees + 1} people".takeIf { attendees > 0 },
).joinToString(" \u00B7 ").ifEmpty { null }

/** One event in full, with its call, its place on the map and the way to it in Google Calendar. */
@Composable
fun AgendaEventSheet(event: AgendaEvent, onDismiss: () -> Unit) = FoundrySheet(onDismiss, event.title) {
    val context = LocalContext.current
    Text(event.whenItIs(), Modifier.padding(horizontal = PageMargin + 8.dp).padding(bottom = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    class Fact(val text: String, val icon: @Composable () -> Unit, val open: (() -> Unit)?)
    val facts = listOfNotNull(
        event.place?.let { place -> Fact(place, { Icon(Icons.Rounded.LocationOn, null) }) { openOutside(context, "geo:0,0?q=" + android.net.Uri.encode(place)) } },
        event.attendees.takeIf { it > 0 }?.let { Fact("You and $it ${if (it == 1) "other" else "others"}", { Icon(Icons.Rounded.Group, null) }, null) },
        event.htmlLink?.takeIf { it.startsWith("https://") }?.let { Fact("Open in Google Calendar", { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }) { openOutside(context, it) } },
    )
    facts.forEachIndexed { index, fact -> GroupRow(fact.text, position = RowPosition(index, facts.size), leading = fact.icon, onClick = fact.open) }
    event.joinUrl?.let { SheetButtons("Join call", { openOutside(context, it) }) }
}

private fun AgendaEvent.whenItIs(): String {
    val zone = ZoneId.systemDefault()
    val first = start.atZone(zone).toLocalDate()
    if (!allDay) return "${Dates.full(first)}\n${Dates.time(start)} to ${Dates.time(end)}"
    val last = end.atZone(zone).toLocalDate().minusDays(1)
    return if (last <= first) Dates.full(first) else "${Dates.full(first)} to ${Dates.full(last)}"
}

/** In the app that owns it: Meet, Maps, Calendar, or the browser when there isn't one. */
fun openOutside(context: Context, address: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
    } catch (_: ActivityNotFoundException) { }
}
