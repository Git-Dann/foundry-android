package uk.co.gitwork.foundry.clients

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.DeliveryTimeline
import uk.co.gitwork.foundry.core.model.StaffDirectory
import uk.co.gitwork.foundry.core.model.StaffDirectoryApi
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.PersonRoute
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader

/**
 * A team member's card, as Contacts opens one: their photo and name, how to reach them, then what
 * they do on this client and what they're on now. [takeOff] is null when the person looking can't.
 */
@Composable
internal fun TeamMemberSheet(
    member: TeamMember, client: ClientSummary, timeline: DeliveryTimeline?, takeOff: (suspend (TeamMember) -> String?)?, onDismiss: () -> Unit,
) = FoundrySheet(onDismiss) { close ->
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirming by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    // Their email and their own page come from Staff, for those who can open it.
    var record by remember { mutableStateOf<StaffDirectory.Person?>(null) }
    if (app.isInternal && app.sees("codeclear")) LaunchedEffect(member.id) {
        fun find(staff: StaffDirectory?) = staff?.people?.firstOrNull { if (member.developerId != null) it.recordId == member.developerId else it.name.equals(member.name, ignoreCase = true) }
        record = find(app.api.cached(StaffDirectoryApi.staff()))
        if (record == null) try { record = find(app.api.send(StaffDirectoryApi.staff())) } catch (_: ApiError) { }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(member.name, app.api.absoluteUrl(member.avatar), size = 120.dp)
        Text(member.name, Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
        (member.role ?: record?.jobTitle)?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        val email = record?.email
        val page = record?.recordId
        if (email != null || page != null) Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
            if (email != null) FilledTonalButton({ context.contact("mailto:$email") }) { Text("Email") }
            if (page != null) FilledTonalButton({ close(); navigator.open(PersonRoute(page)) }) { Text("Profile") }
        }
        if (member.offBench) Text(
            "Off bench: works with us off billing, so isn\u2019t counted on the team.", Modifier.padding(top = 16.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
    }

    val facts = listOfNotNull(
        member.project?.let { "Project" to it },
        member.since?.localDay()?.let { "Started" to "${Dates.short(it)}, ${tenure(it)}" },
        member.allocation?.takeIf { it > 0 }?.let { "Time" to if (it >= 100) "Full time" else "$it% of the week" },
        member.ends?.localDay()?.let { "Ends" to Dates.short(it) },
        member.stack.takeIf { it.isNotEmpty() }?.let { "Works in" to it.joinToString(", ") },
        member.notes?.let { "Note" to it },
    )
    if (facts.isNotEmpty()) SectionHeader("On ${client.name}")
    facts.forEachIndexed { index, (label, value) -> GroupRow(value, position = RowPosition(index, facts.size), overline = label, titleLines = Int.MAX_VALUE) }

    val now = timeline?.state?.inProgress.orEmpty().filter { member.isNamed(it.people) }
    if (now.isNotEmpty()) SectionHeader("Working on")
    now.forEachIndexed { index, task -> GroupRow(task.title, position = RowPosition(index, now.size), supporting = task.group) }

    val recent = timeline?.recent.orEmpty().filter { member.isNamed(it.people) }.take(5)
    if (recent.isNotEmpty()) SectionHeader("Recently")
    recent.forEachIndexed { index, item -> GroupRow(item.title, position = RowPosition(index, recent.size), supporting = line(item.kindLabel, Dates.ago(item.at))) }

    if (takeOff != null && member.developerId != null) {
        TextButton({ confirming = true }, Modifier.padding(start = 4.dp, top = 16.dp), enabled = !working) {
            Text("Take off ${client.name}", color = MaterialTheme.colorScheme.error)
        }
        if (confirming) ConfirmDialog("Take ${member.firstName} off ${client.name}?", "From today. Their time on it stays in their history.", confirm = "Take off", onDismiss = { confirming = false }) {
            confirming = false
            working = true
            scope.launch { failure = takeOff(member); working = false; if (failure == null) close() }
        }
    }
    failure?.let { MessageDialog("Couldn\u2019t take them off", it) { failure = null } }
}
