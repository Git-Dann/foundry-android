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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.CardGrid
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header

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
                    val complete = "${summary.phasesComplete} of ${phases.size} ${if (phases.size == 1) "phase" else "phases"} complete"
                    val percent = summary.percent
                    if (percent != null) RingRow(percent / 100f, size = 96.dp) {
                        Text("${summary.done} of ${summary.total} done", style = MaterialTheme.typography.titleLargeEmphasized)
                        Text(complete, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        // An empty ring would read as nothing done, when nothing's been counted.
                        Text("Not broken into tasks yet", style = MaterialTheme.typography.titleLargeEmphasized)
                        Text(complete, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item("now") {
                val waiting = summary.waitingOnClient
                CardGrid(3, Modifier.padding(top = 8.dp)) { index, cell ->
                    when (index) {
                        0 -> FigureCard("${summary.phasesInFlight}", "In flight", cell)
                        1 -> FigureCard("${summary.phasesNotStarted}", "Not started", cell)
                        else -> FigureCard(
                            "$waiting", if (model.isClient) "Waiting on you" else "Waiting on ${wiki.clientName}", cell, if (waiting > 0) FoundryTheme.severity.warning else Color.Unspecified,
                            if (waiting > 0) ({ navigator.open(WikiPageRoute(model.slug, WikiSectionId.INTAKE)) }) else null,
                        )
                    }
                }
            }
            header("Phases")
            cards(phases, "phases") { phase, cell ->
                PhaseCard(phase.name, phase.done, phase.total, cell, if (phase.tasks.isNullOrEmpty()) null else ({ open(phase.id) }))
            }
            if (loose.isNotEmpty()) item(NO_PHASE) {
                PhaseCard("Not in a phase", loose.count { it.done == true }, loose.size, Modifier.padding(top = 8.dp).acrossPage()) { open(NO_PHASE) }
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

/** A phase nobody has broken into tasks says so: an empty ring would read as "not started". */
@Composable
private fun PhaseCard(name: String, done: Int, total: Int, modifier: Modifier, onClick: (() -> Unit)?) = WikiCard(modifier, onClick) {
    if (total > 0) Ring(done.toFloat() / total, Modifier.padding(bottom = 12.dp), colour = if (done == total) FoundryTheme.severity.success else MaterialTheme.colorScheme.primary)
    CardWords(name, if (total == 0) "Not planned yet" else "$done of $total done")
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
        WikiList(padding, { model.load() }, empty = if (nobody) "No one yet" to if (model.isClient) "The people working with you appear here." else "People placed on the client in Staff appear here." else null) {
            for ((title, people) in listOf("Product team" to wiki.productTeam, "Developers" to wiki.team)) {
                if (people.isEmpty()) continue
                header(title)
                cards(people, "people:$title") { person, cell ->
                    WikiCard(cell, { navigator.open(WikiPageRoute(model.slug, WikiSectionId.TEAM, person.id)) }) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            TeamPhoto(person, 88.dp)
                            Text(person.name, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                            val role = (person.profile?.role?.ifBlank { null } ?: person.bio)?.ifBlank { null }
                            if (role != null) Text(role, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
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
private fun TeamPhoto(person: ClientWiki.TeamMember, size: Dp) =
    Avatar(person.name, LocalApp.current.api.absoluteUrl(person.avatarUrl), size = size)
