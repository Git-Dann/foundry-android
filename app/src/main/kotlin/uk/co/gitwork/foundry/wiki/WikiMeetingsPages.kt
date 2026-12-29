package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.core.text.Markdown
import uk.co.gitwork.foundry.core.text.preview
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.inlineMarkdown

/** The meetings someone chose to share with the client, newest first. */
@Composable
fun MeetingsPage(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    val meetings = wiki.meetings.meetings
    DetailPage("Meetings", navigator::back, floatingActionButton = { if (model.rights.manages) AddButton("Share meetings", Icons.Rounded.Share) { choosing = true } }) { padding ->
        WikiList(
            padding, { model.load() }, model.rights.manages,
            empty = if (meetings.isEmpty()) "No shared meetings" to if (model.isClient) "Meetings the team shares with you appear here." else "Meetings shared with the client appear here." else null,
        ) {
            meetings.groupBy { it.startedAt?.let { at -> monthName(YearMonth.from(localDate(at)).toString()) } ?: "Undated" }.forEach { (month, held) ->
                header(month)
                items(held, { it.id }) { meeting ->
                    MeetingCard(meeting, Modifier.animateItem().padding(bottom = 8.dp).acrossPage()) { navigator.open(WikiPageRoute(model.slug, WikiSectionId.MEETINGS, meeting.id)) }
                }
            }
        }
    }
    if (choosing) MeetingChooser(model) { choosing = false }
}

/** The day it was, as Google Calendar's schedule puts it, then what it was about and what came of it. */
@Composable
private fun MeetingCard(meeting: ClientWiki.Meeting, modifier: Modifier, onClick: () -> Unit) = WikiCard(modifier, onClick) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val summary = Markdown.preview(meeting.summary.orEmpty())
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        meeting.startedAt?.let { DayMark(localDate(it)) }
        Column(Modifier.weight(1f)) {
            Text(meeting.title, style = MaterialTheme.typography.titleMedium)
            meeting.startedAt?.let { Text(Dates.time(it), color = quiet, style = MaterialTheme.typography.bodyMedium) }
            if (summary.isNotEmpty()) Text(summary, Modifier.padding(top = 8.dp), quiet, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val decisions = meeting.decisions.orEmpty().size
            val open = meeting.actions.orEmpty().count { it.done != true }
            val made = listOfNotNull(
                if (decisions == 0) null else if (decisions == 1) "1 decision" else "$decisions decisions",
                if (open == 0) null else if (open == 1) "1 open action" else "$open open actions",
            )
            if (made.isNotEmpty()) Text(made.joinToString(" \u00B7 "), Modifier.padding(top = 8.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** "SAT" over "19". */
@Composable
internal fun DayMark(date: LocalDate) = Column(Modifier.widthIn(min = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(date.format(DateTimeFormatter.ofPattern("EEE", Locale.UK)), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
    Text("${date.dayOfMonth}", style = MaterialTheme.typography.headlineSmallEmphasized)
}

/** Which meetings the client can read: one switch each, saved as it's flipped. */
@Composable
private fun MeetingChooser(model: WikiModel, onDismiss: () -> Unit) = FoundrySheet(onDismiss, "Share meetings") {
    LaunchedEffect(model) { model.loadMeetingChoices() }
    when (val choices = model.meetingChoices) {
        Loadable.Loading -> GroupNote("Reading the meetings\u2026")
        is Loadable.Failed -> GroupNote("Couldn\u2019t load meetings. ${choices.error.message}")
        is Loadable.Ready -> {
            val meetings = choices.value.meetings
            if (meetings.isEmpty()) GroupRow("No meetings with notes", supporting = "Calls appear here once their notes are in Foundry.")
            meetings.forEachIndexed { index, meeting ->
                SwitchRow(meeting.title, meeting.shared, RowPosition(index, meetings.size), meeting.startedAt?.let(::day)) { shared -> model.now { share(meeting.id, shared) } }
            }
            if (meetings.isNotEmpty()) GroupNote("${model.name} can read the summary, decisions and actions of a shared meeting, never its transcript.")
        }
    }
}

@Composable
fun MeetingPage(model: WikiModel, meeting: ClientWiki.Meeting) {
    DetailPage(meeting.title, LocalNavigator.current::back, subtitle = meeting.startedAt?.let { "${Dates.full(localDate(it))}, ${Dates.time(it)}" }) { padding ->
        WikiList(padding, { model.load() }) {
            if (!meeting.summary.isNullOrBlank()) item("summary") { TextCard { MarkdownText(meeting.summary.orEmpty()) } }
            val decisions = meeting.decisions.orEmpty()
            if (decisions.isNotEmpty()) header("Decisions")
            group(decisions) { decision, position -> GroupRow(position = position) { Text(inlineMarkdown(decision)) } }
            val actions = meeting.actions.orEmpty()
            if (actions.isNotEmpty()) header("Actions")
            group(actions, { it.id }) { action, position ->
                val done = action.done == true
                GroupRow(
                    action.title, Modifier.semantics { stateDescription = if (done) "Done" else "Not done" }, position, titleLines = 6,
                    supporting = action.owner?.ifBlank { null },
                    leading = {
                        Icon(
                            if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
        }
    }
}
