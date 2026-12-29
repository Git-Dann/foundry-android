package uk.co.gitwork.foundry.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.HomeBrief
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.PageMargin
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The top of Home: the day, what matters now in a sentence, and how old the page is. When something
 * couldn't be read it says so and offers to try again, rather than showing old figures as new.
 */
@Composable
internal fun HomeOpening(model: HomeModel, meetings: List<HomeBrief.Meeting>, now: Instant, onRetry: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).padding(horizontal = PageMargin + 4.dp).padding(top = 8.dp, bottom = 16.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Text(
            Dates.full(now.atZone(ZoneId.systemDefault()).toLocalDate()), Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMediumEmphasized,
        )
        model.brief(now, meetings)?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        if (model.failing.isEmpty()) Text(updated(model.updatedAt, now), color = quiet, style = MaterialTheme.typography.bodySmall)
        else Row(verticalAlignment = Alignment.CenterVertically) {
            Text(trouble(model.failing, model::readAt, now), Modifier.weight(1f), color = FoundryTheme.severity.warning, style = MaterialTheme.typography.bodySmall)
            TextButton(onRetry, enabled = !model.isRefreshing) { Text("Try again") }
        }
    }
}

/** The time it was read, once that's more than a moment ago. */
internal fun updated(at: Instant?, now: Instant): String = when {
    at == null -> "Updating\u2026"
    Duration.between(at, now).seconds < 90 -> "Updated just now"
    else -> "Updated ${said(at, now)}"
}

internal fun trouble(failing: List<HomeSource>, readAt: (HomeSource) -> Instant?, now: Instant): String {
    val names = if (failing.size > 2) "${failing.size} sections" else failing.joinToString(" and ") { it.title }
    val oldest = failing.mapNotNull(readAt).minOrNull() ?: return "Couldn\u2019t read $names"
    return "Couldn\u2019t refresh $names. From ${said(oldest, now)}"
}

private fun said(at: Instant, now: Instant): String {
    val day: (Instant) -> LocalDate = { it.atZone(ZoneId.systemDefault()).toLocalDate() }
    return if (day(at) == day(now)) Dates.time(at) else Dates.dayAndTime(at, now)
}
