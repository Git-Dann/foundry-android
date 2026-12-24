package uk.co.gitwork.foundry.dispatch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.DispatchBrief
import uk.co.gitwork.foundry.core.model.DispatchTone
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader

/** What an empty chat opens on. The server works it out with no AI call, so opening costs nothing. */
@Composable
internal fun Brief(chat: DispatchChat) {
    val brief = chat.brief
    Column(Modifier.fillMaxWidth()) {
        // The week's one line is often a suggestion's reason too. Said once is enough.
        Greeting(
            when {
                brief == null -> "Ask about the work, the people and the plans."
                brief.needsYou.isEmpty() && brief.nothingMine != null -> brief.nothingMine
                brief.suggestions.any { it.reason == brief.week } -> null
                else -> brief.week
            },
        )
        if (brief != null) {
            if (brief.stats.isNotEmpty()) Figures(brief.stats, chat::ask)
            if (brief.needsYou.isNotEmpty()) NeedsYou(brief.needsYou, chat.clientSlug)
            if (brief.suggestions.isNotEmpty()) Suggestions(brief.suggestions, chat)
        } else chat.briefFailure?.let { failure ->
            val scope = rememberCoroutineScope()
            Column(Modifier.padding(horizontal = PageMargin)) {
                Text(failure, Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton({ scope.launch { chat.loadBrief() } }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Try again") }
            }
        }
    }
}

/** The numbers, each a question you can ask by tapping it. */
@Composable
private fun Figures(stats: List<DispatchBrief.Stat>, ask: (String) -> Unit) = LazyRow(
    contentPadding = PaddingValues(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    items(stats, key = { it.key }) { stat ->
        Surface(onClick = { ask(stat.prompt) }, shape = MaterialTheme.shapes.large, color = FoundryTheme.card) {
            Column(Modifier.widthIn(min = 108.dp).padding(16.dp)) {
                Text(stat.value, style = FoundryTheme.figure, color = stat.tone.colour, maxLines = 1)
                Text(stat.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun NeedsYou(rows: List<DispatchBrief.NeedsYouRow>, clientSlug: String) {
    val navigator = LocalNavigator.current
    SectionHeader("Needs you", Modifier.padding(top = 8.dp))
    rows.forEachIndexed { index, row ->
        GroupRow(
            position = RowPosition(index, rows.size),
            supporting = { Text(row.reason, color = if (row.tone == DispatchTone.NEUTRAL) Color.Unspecified else row.tone.colour) },
            onClick = { navigator.open(TaskRoute(row.id, row.clientSlug ?: clientSlug, row.title)) },
        ) { Text(row.title) }
    }
}

/** Things worth asking now, and why: words on the page, not boxes. */
@Composable
private fun Suggestions(suggestions: List<DispatchBrief.Suggestion>, chat: DispatchChat) =
    Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin - 8.dp, vertical = 12.dp)) {
        suggestions.forEach { suggestion ->
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    // Some need finishing first: those go in the box rather than off to Dispatch.
                    .clickable(role = Role.Button) { if (suggestion.needsInput == true) chat.write(suggestion.prompt) else chat.ask(suggestion.prompt) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(suggestion.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(suggestion.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

internal val DispatchTone.colour: Color
    @Composable get() = when (this) {
        DispatchTone.DANGER -> FoundryTheme.severity.danger
        DispatchTone.WARNING -> FoundryTheme.severity.warning
        DispatchTone.BRAND -> MaterialTheme.colorScheme.primary
        DispatchTone.NEUTRAL -> MaterialTheme.colorScheme.onSurface
    }
