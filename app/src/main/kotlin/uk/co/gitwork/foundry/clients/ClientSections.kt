package uk.co.gitwork.foundry.clients

import android.content.ActivityNotFoundException
import android.widget.Toast
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.time.LocalDate
import uk.co.gitwork.foundry.core.model.ClientDetail
import uk.co.gitwork.foundry.core.model.ClientFact
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.DeliveryTimeline
import uk.co.gitwork.foundry.core.model.Project
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.AppModel
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.isLargeText

/** What the rows on the page can do. */
internal class SectionActions(
    val person: (TeamMember) -> Unit,
    val addDeveloper: () -> Unit,
    val project: (Project) -> Unit,
    val task: (DeliveryTimeline.OpenTask) -> Unit,
    val follow: (href: String, title: String) -> Unit,
    val allFacts: () -> Unit,
    val wrong: (ClientFact) -> Unit,
    val copy: (String) -> Unit,
    val web: (String) -> Unit,
    val contact: (String) -> Unit,
)

private const val FACTS_SHOWN = 4

/** Everything under the client's name, in the order it matters. A part with nothing in it isn't there. */
internal fun LazyListScope.clientSections(
    model: ClientModel, client: ClientSummary, app: AppModel, canManage: Boolean, canPlace: Boolean, actions: SectionActions,
) {
    val state = model.timeline?.state
    val team = model.team
    val photos = photos(model, client)

    val figures = client.figures(app.showMoney)
    val release = state?.nextRelease?.takeIf { it.total > 0 }
    if (figures.isNotEmpty() || release != null) item("glance") { Glance(release, figures) }

    val waiting = state?.waitingOnClient.orEmpty().take(3)
    if (waiting.isNotEmpty()) {
        header("Waiting on ${client.name}", "waiting")
        group(waiting, { "waiting:${it.id}" }) { item, position ->
            val href = item.href
            GroupRow(
                item.title, position = position, supporting = line(item.need.replaceFirstChar(Char::uppercase), item.since?.let(Dates::ago)),
                onClick = href?.let { { actions.follow(it, item.title) } },
            )
        }
    }

    val working = state?.inProgress.orEmpty().take(5)
    if (working.isNotEmpty()) {
        header("In progress", "working")
        group(working, { "task:${it.id}" }) { task, position ->
            GroupRow(
                task.title, position = position, supporting = line(task.group, task.people.joinToString(" and ")).ifEmpty { null },
                leading = if (task.people.isEmpty()) null else { { Faces(task.people, photos) } },
                trailing = task.dueDate?.let(::day)?.let { { Text(Dates.short(it)) } },
            ) { actions.task(task) }
        }
    }

    val projects = model.projects?.projects.orEmpty()
    if (projects.isNotEmpty()) {
        header("Projects", "projects")
        group(projects, { "project:${it.id}" }) { project, position ->
            ProjectRow(project, app.showMoney, position, if (canManage) { { actions.project(project) } } else null)
        }
    }

    val canAdd = canPlace && model.detail != null
    if (team.isNotEmpty() || canAdd) {
        header("Team", "people", action = if (canAdd) "Add" else null, onAction = actions.addDeveloper)
        if (team.isEmpty()) item("team") { GroupRow("Nobody is on this client yet") } else item("team") { Team(team, actions.person) }
    }

    model.facts?.let { facts ->
        val current = facts.current
        if (current.isEmpty()) return@let
        header("Facts and decisions", "facts", action = if (current.size > FACTS_SHOWN) "See all" else null, onAction = actions.allFacts)
        group(current.take(FACTS_SHOWN), { "fact:${it.id}" }) { fact, position -> FactRow(fact, position, actions.copy, actions.wrong) }
        if (facts.pricedHidden > 0) item("priced") {
            GroupNote(if (facts.pricedHidden == 1) "One with a price isn\u2019t shown to you." else "${facts.pricedHidden} with prices aren\u2019t shown to you.")
        }
    }

    val recent = model.timeline?.recent.orEmpty().take(6)
    if (recent.isNotEmpty()) {
        header("Recently", "recent")
        group(recent, { "recent:${it.id}" }) { item, position ->
            val href = item.href
            GroupRow(
                item.title, position = position, supporting = line(item.kindLabel, item.people.joinToString(" and "), Dates.ago(item.at)),
                leading = { if (item.people.isEmpty()) KindDisc(item.kind) else Faces(item.people, photos) },
                onClick = href?.let { { actions.follow(it, item.title) } },
            )
        }
    }

    model.detail?.client?.let { details(it, actions) }
    client.updatedAt?.let { item("updated") { GroupNote("Updated ${Dates.ago(it).replaceFirstChar(Char::lowercase)}", Modifier.padding(top = 8.dp)) } }
}

/** How the work stands: the next release, and the figures that are set. */
@Composable
private fun Glance(release: DeliveryTimeline.NextRelease?, figures: List<Figure>) {
    Surface(Modifier.padding(horizontal = PageMargin).padding(top = 16.dp).fillMaxWidth(), MaterialTheme.shapes.extraLarge, FoundryTheme.card) {
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(20.dp)) {
            if (release != null) Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Release ${release.label}", style = MaterialTheme.typography.titleMediumEmphasized)
                        val ends = release.endDate?.let { "Due ${Dates.short(it.serverDay())}" }
                        Text(line("${release.done} of ${release.total} done", ends), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${release.done * 100 / release.total}%", style = FoundryTheme.figure, color = MaterialTheme.colorScheme.primary)
                }
                LinearWavyProgressIndicator({ release.done.toFloat() / release.total }, Modifier.fillMaxWidth().clearAndSetSemantics {})
            }
            if (figures.isNotEmpty()) Figures(figures)
        }
    }
}

/** How far along it is, as a ring; one that hasn't started shows an empty ring. */
@Composable
private fun ProjectRow(project: Project, showMoney: Boolean, position: RowPosition, onClick: (() -> Unit)?) {
    val progress = project.progress
    val share = progress.share?.coerceIn(0.0, 1.0)?.toFloat()
    GroupRow(
        position = position,
        onClick = onClick,
        leading = {
            Box(Modifier.size(48.dp).clearAndSetSemantics {}, Alignment.Center) {
                CircularProgressIndicator({ share ?: 0f }, Modifier.size(48.dp))
                if (share != null) Text("${(share * 100).toInt()}", style = MaterialTheme.typography.labelLarge.copy(fontSize = fixed(14)), color = MaterialTheme.colorScheme.onSurface)
            }
        },
        supporting = {
            Column {
                Text(line(
                    project.statusLabel, if (progress.tasks > 0) "${progress.done} of ${progress.tasks} tasks" else null,
                    project.endDate?.let { "ends ${Dates.short(it.serverDay())}" },
                ))
                val verdict = project.money?.verdict?.takeIf { showMoney }
                if (verdict != null) Text(verdict.text, color = when (verdict.tone) {
                    "danger" -> FoundryTheme.severity.danger
                    "warning" -> FoundryTheme.severity.warning
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                })
            }
        },
    ) { Text(project.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

/** Text that's part of a drawing keeps its size whatever the reader's. */
@Composable
private fun fixed(size: Int) = with(LocalDensity.current) { size.dp.toSp() }

/** The people on it, by their photos, never dimmed: "Off bench" is said in words. A tap opens their card. */
@Composable
private fun Team(team: List<TeamMember>, onPerson: (TeamMember) -> Unit) {
    val app = LocalApp.current
    val width = if (isLargeText) 144.dp else 104.dp
    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin - 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(team, key = { it.id }) { member ->
            Column(
                Modifier.clip(MaterialTheme.shapes.large).clickable(onClickLabel = "Open their card") { onPerson(member) }.width(width).padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Avatar(member.name, app.api.absoluteUrl(member.avatar), size = 88.dp)
                Text(member.name, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val under = if (member.offBench) "Off bench" else member.role
                if (under != null) Text(under, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A fact as it was said. A tap offers to copy it or mark it wrong. */
@Composable
internal fun FactRow(fact: ClientFact, position: RowPosition, onCopy: (String) -> Unit, onWrong: (ClientFact) -> Unit, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        GroupRow(
            fact.text, position = position, titleLines = Int.MAX_VALUE,
            supporting = line(if (fact.isDecision) "Decision" else "Fact", fact.sourceTitle, Dates.short(fact.sourceDate.localDay())),
        ) { menu = true }
        ActionMenu(menu, { menu = false }, listOf(
            MenuAction("Copy") { onCopy(fact.text) },
            MenuAction("Mark as wrong", destructive = true) { onWrong(fact) },
        ))
    }
}

/** How to reach them, as Contacts lays someone out, then the rest of what's kept about the client. */
private fun LazyListScope.details(record: ClientDetail.Record, actions: SectionActions) {
    val email = record.primaryContactEmail?.takeIf { it.isNotBlank() }
    val phone = record.primaryContactPhone?.takeIf { it.isNotBlank() }
    val contact = record.primaryContactName?.takeIf { it.isNotBlank() } ?: email ?: phone
    if (contact != null) {
        header("Main contact", "reach")
        item("contact") {
            var menu by remember { mutableStateOf(false) }
            Box {
                GroupRow(
                    contact, supporting = email.takeIf { it != contact },
                    leading = { Avatar(contact, null, size = 48.dp) },
                    trailing = if (email == null && phone == null) null else {
                        {
                            Row {
                                if (phone != null) IconButton({ actions.contact("tel:" + phone.filter { it.isDigit() || it == '+' }) }) { Icon(Icons.Rounded.Call, "Call $contact") }
                                if (email != null) IconButton({ actions.contact("mailto:$email") }) { Icon(Icons.Rounded.Mail, "Email $contact") }
                            }
                        }
                    },
                ) { menu = true }
                ActionMenu(menu, { menu = false }, listOfNotNull(
                    MenuAction("Copy name") { actions.copy(contact) },
                    email?.let { MenuAction("Copy email") { actions.copy(it) } },
                    phone?.let { MenuAction("Copy phone number") { actions.copy(it) } },
                ))
            }
        }
    }

    class Field(val label: String, val value: String, val link: String? = null)
    val fields = listOfNotNull(
        record.website?.takeIf { it.isNotBlank() }?.let { Field("Website", it.removePrefix("https://").trimEnd('/'), if ("://" in it) it else "https://$it") },
        listOf(record.city, record.country).filter { !it.isNullOrBlank() }.joinToString(", ").takeIf { it.isNotEmpty() }?.let { Field("Location", it) },
        record.googleDriveFolderUrl?.let { Field("Google Drive", "Client folder", it) },
        record.slackInternalChannelName?.let { Field("Slack", "#$it") },
    )
    if (fields.isEmpty()) return
    header("Details", "details")
    group(fields, { "field:${it.label}" }) { field, position ->
        GroupRow(field.value, position = position, overline = field.label, titleLines = 1, onLongClick = { actions.copy(field.value) }, onLongClickLabel = "Copy") {
            if (field.link != null) actions.web(field.link) else actions.copy(field.value)
        }
    }
}

/** Opens the phone or the mail app, or says there isn't one. */
internal fun Context.contact(link: String) {
    val action = if (link.startsWith("tel:")) Intent.ACTION_DIAL else Intent.ACTION_SENDTO
    try { startActivity(Intent(action, link.toUri())) } catch (_: ActivityNotFoundException) { Toast.makeText(this, "No app here can open this", Toast.LENGTH_SHORT).show() }
}

/** The people on something, by face. */
@Composable
internal fun Faces(names: List<String>, photos: Map<String, String>) {
    val app = LocalApp.current
    fun url(name: String) = app.api.absoluteUrl(photos[name.lowercase()] ?: photos[name.substringBefore(' ').lowercase()])
    if (names.size == 1) return Avatar(names[0], url(names[0]), size = 40.dp)
    // Two fit where one would, so the words beside them still line up down the list.
    Box(Modifier.size(40.dp)) {
        Avatar(names[0], url(names[0]), size = 26.dp)
        Avatar(names[1], url(names[1]), Modifier.align(Alignment.BottomEnd).border(2.dp, FoundryTheme.card, CircleShape).padding(2.dp), size = 26.dp)
    }
}

/** Everyone's photo by full name and by first name, for rows that name people as text. */
private fun photos(model: ClientModel, client: ClientSummary): Map<String, String> = buildMap {
    fun add(name: String, photo: String?) {
        if (photo.isNullOrEmpty()) return
        putIfAbsent(name.lowercase(), photo)
        putIfAbsent(name.substringBefore(' ').lowercase(), photo)
    }
    model.detail?.placements.orEmpty().forEach { add(it.candidateName, it.candidateAvatarUrl) }
    client.people.orEmpty().forEach { add(it.name, it.avatarUrl) }
}

/** What kind of thing it was, where nobody in particular did it. */
@Composable
private fun KindDisc(kind: String) {
    val bad = kind == "incident" || kind == "blocked"
    val scheme = MaterialTheme.colorScheme
    Surface(Modifier.size(40.dp), CircleShape, if (bad) scheme.errorContainer else scheme.secondaryContainer) {
        Box(contentAlignment = Alignment.Center) { Icon(kindIcon(kind), null, tint = if (bad) scheme.onErrorContainer else scheme.onSecondaryContainer) }
    }
}

private fun kindIcon(kind: String): ImageVector = when (kind) {
    "done" -> Icons.Rounded.Check
    "started" -> Icons.Rounded.PlayArrow
    "shipped" -> Icons.Rounded.RocketLaunch
    "request" -> Icons.Rounded.Inbox
    "meeting" -> Icons.Rounded.Groups
    "incident" -> Icons.Rounded.WarningAmber
    "document" -> Icons.AutoMirrored.Rounded.Article
    "blocked" -> Icons.Rounded.Block
    else -> Icons.Rounded.Update
}

private fun day(text: String): LocalDate? = runCatching { LocalDate.parse(text.take(10)) }.getOrNull()
