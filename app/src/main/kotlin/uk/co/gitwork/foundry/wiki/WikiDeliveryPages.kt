package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import java.time.Instant

/** The route's item for the tasks that are in no phase. */
private const val NO_PHASE = "unassigned"

/** How the project is going, all from the plan the wiki already carries. */
@Composable
fun DeliveryPage(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    val summary = wiki.deliverySummary()
    val phases = wiki.timeline.blocks
    val loose = wiki.timeline.unassigned
    fun open(phase: String) = navigator.open(WikiPageRoute(model.slug, WikiSectionId.DELIVERY, phase))
    DetailPage("Delivery", navigator::back) { padding ->
        WikiList(
            padding, { model.load() },
            // "No plan yet", never "0% complete": they're different facts.
            empty = if (summary.noTimeline) "No delivery plan yet" to "Once the phases are set up, progress shows here." else null,
        ) {
            item("hero") {
                TextCard(Modifier.semantics(mergeDescendants = true) {}) {
                    Text(summary.percent?.let { "$it%" } ?: "\u2013", style = FoundryTheme.figure)
                    if (summary.percent != null) LinearWavyProgressIndicator(
                        { summary.percent!! / 100f }, Modifier.fillMaxWidth().padding(vertical = 12.dp).clearAndSetSemantics {},
                    )
                    Text("${summary.done} of ${summary.total} done")
                    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                    Text("${summary.phasesComplete} of ${phases.size} ${if (phases.size == 1) "phase" else "phases"} complete", color = quiet)
                }
            }
            header("Now")
            item("flight") { GroupRow("In flight", position = RowPosition(0, 3), trailing = { RowValue("${summary.phasesInFlight}") }) }
            item("ahead") { GroupRow("Not started", position = RowPosition(1, 3), trailing = { RowValue("${summary.phasesNotStarted}") }) }
            item("waiting") {
                val count = summary.waitingOnClient
                GroupRow(
                    "Waiting on ${wiki.clientName}", position = RowPosition(2, 3),
                    trailing = { RowValue("$count", color = if (count > 0) FoundryTheme.severity.warning else MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = if (count > 0) ({ navigator.open(WikiPageRoute(model.slug, WikiSectionId.INTAKE)) }) else null,
                )
            }
            header("By phase")
            val rows = phases.size + if (loose.isEmpty()) 0 else 1
            group(phases, { it.id }) { phase, position -> PhaseRow(phase, RowPosition(position.index, rows)) { open(phase.id) } }
            if (loose.isNotEmpty()) item(NO_PHASE) {
                GroupRow("Not in a phase", position = RowPosition(rows - 1, rows), trailing = { RowValue("${loose.count { it.done == true }}/${loose.size}") }) { open(NO_PHASE) }
            }
            val milestones = wiki.timeline.milestones.sortedBy { it.date }
            if (milestones.isNotEmpty()) header("Milestones")
            group(milestones, { "milestone:${it.id}" }) { milestone, position -> MilestoneRow(milestone, milestone.id == summary.nextMilestone?.id, position) }
            if (summary.milestonesHit > 0) item("hit") {
                GroupNote(if (summary.milestonesHit == 1) "1 milestone already reached." else "${summary.milestonesHit} milestones already reached.")
            }
        }
    }
}

/** A phase nobody has broken into tasks says so: an empty bar would read as "not started". */
@Composable
private fun PhaseRow(phase: ClientWiki.Phase, position: RowPosition, onClick: () -> Unit) {
    val percent = phase.percent
    GroupRow(
        position = position,
        supporting = {
            if (percent == null) Text("Not planned yet")
            else LinearProgressIndicator(
                { percent / 100f }, Modifier.fillMaxWidth().padding(top = 8.dp).clearAndSetSemantics {},
                color = if (percent == 100) FoundryTheme.severity.success else MaterialTheme.colorScheme.primary,
            )
        },
        trailing = if (phase.total > 0) { { RowValue("${phase.done}/${phase.total}") } } else null,
        onClick = if (phase.tasks.isNullOrEmpty()) null else onClick,
    ) { Text(phase.name) }
}

@Composable
private fun MilestoneRow(milestone: ClientWiki.Milestone, isNext: Boolean, position: RowPosition) {
    val reached = milestone.date < Instant.now()
    val away = away(milestone.date)
    GroupRow(
        milestone.name, Modifier.semantics { if (reached) stateDescription = "Reached" }, position,
        supporting = if (isNext) "Next, $away" else away.replaceFirstChar(Char::uppercase),
        leading = {
            val (icon, colour) = when {
                reached -> Icons.Rounded.CheckCircle to FoundryTheme.severity.success
                isNext -> Icons.Rounded.Flag to MaterialTheme.colorScheme.primary
                else -> Icons.Rounded.RadioButtonUnchecked to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Icon(icon, null, tint = colour)
        },
        trailing = { RowValue(utcDay(milestone.date)) },
    )
}

/** A phase's tasks: what's left, then what's done. */
@Composable
fun PhasePage(model: WikiModel, wiki: ClientWiki, id: String) {
    val phase = wiki.timeline.blocks.firstOrNull { it.id == id }
    val tasks = if (id == NO_PHASE) wiki.timeline.unassigned else phase?.tasks ?: return GonePage("Phase")
    val (done, left) = tasks.partition { it.done == true }
    DetailPage(phase?.name ?: "Not in a phase", LocalNavigator.current::back) { padding ->
        WikiList(padding, { model.load() }) {
            if (left.isNotEmpty()) header("To do")
            group(left) { task, position -> GroupRow(task.title, position = position, titleLines = 4, supporting = if (task.startedAt != null) "In progress" else null) }
            if (done.isNotEmpty()) header("Done")
            group(done) { task, position -> GroupRow(task.title, position = position, titleLines = 4, supporting = task.completedAt?.let { "Done ${day(it)}" }) }
        }
    }
}

// The team

@Composable
fun TeamPage(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    DetailPage("Team", navigator::back) { padding ->
        val nobody = wiki.team.isEmpty() && wiki.productTeam.isEmpty()
        WikiList(padding, { model.load() }, empty = if (nobody) "No one yet" to "People placed on the client in Staff appear here." else null) {
            for ((title, people) in listOf("Product team" to wiki.productTeam, "Developers" to wiki.team)) {
                if (people.isEmpty()) continue
                header(title)
                group(people, { "$title:${it.id}" }) { person, position ->
                    GroupRow(
                        person.name, position = position, supporting = (person.profile?.role ?: person.bio)?.ifBlank { null },
                        leading = { TeamPhoto(person) },
                    ) { navigator.open(WikiPageRoute(model.slug, WikiSectionId.TEAM, person.id)) }
                }
            }
        }
    }
}

/** Someone on the client, as far as their public profile says. */
@Composable
fun PersonPage(model: WikiModel, person: ClientWiki.TeamMember) {
    val profile = person.profile
    val tagline = profile?.tagline?.ifBlank { null } ?: person.bio?.ifBlank { null }
    DetailPage("Team", LocalNavigator.current::back) { padding ->
        WikiList(padding, { model.load() }) {
            item("person") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = PageMargin + 4.dp, vertical = 16.dp).semantics(mergeDescendants = true) {},
                    Arrangement.spacedBy(20.dp), Alignment.CenterVertically,
                ) {
                    TeamPhoto(person, 96.dp)
                    Column {
                        Text(person.name, style = MaterialTheme.typography.headlineSmallEmphasized)
                        if (!profile?.role.isNullOrBlank()) Text(profile.role.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (!profile?.location.isNullOrBlank()) item("place") { GroupRow(profile.location.orEmpty(), overline = "Location") }
            if (tagline != null) { header("In a line"); item("tagline") { TextCard { Text(tagline) } } }
            if (!profile?.about.isNullOrBlank()) { header("About"); item("about") { TextCard { MarkdownText(profile.about.orEmpty()) } } }
        }
    }
}

@Composable
private fun TeamPhoto(person: ClientWiki.TeamMember, size: Dp = 40.dp) =
    Avatar(person.name, LocalApp.current.api.absoluteUrl(person.avatarUrl), size = size)
