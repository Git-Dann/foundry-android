package uk.co.gitwork.foundry.wiki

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.text.Dates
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
            empty = if (meetings.isEmpty()) "No shared meetings" to "Meetings shared with the client appear here." else null,
        ) {
            group(meetings, { it.id }) { meeting, position ->
                val open = meeting.actions.orEmpty().count { it.done != true }
                GroupRow(
                    meeting.title, Modifier.animateItem(), position,
                    supporting = listOfNotNull(
                        meeting.startedAt?.let { Dates.weekdayDay(localDate(it)) },
                        if (open == 0) null else if (open == 1) "1 open action" else "$open open actions",
                    ).joinToString(" \u00B7 "),
                ) { navigator.open(WikiPageRoute(model.slug, WikiSectionId.MEETINGS, meeting.id)) }
            }
        }
    }
    if (choosing) MeetingChooser(model) { choosing = false }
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
