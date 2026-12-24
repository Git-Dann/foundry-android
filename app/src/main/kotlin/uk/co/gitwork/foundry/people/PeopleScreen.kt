package uk.co.gitwork.foundry.people

import android.content.ClipData
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.agenda.openOutside
import uk.co.gitwork.foundry.core.model.StaffDirectory
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.PersonRoute
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FilterField
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
private fun peopleModel(): PeopleModel {
    val model = sessionModel { PeopleModel(it.api) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(model) {
        val reading = scope.launch { model.refresh() }
        onPauseOrDispose { reading.cancel() }
    }
    return model
}

/** Everyone on the team, laid out as Google Contacts lays out a list. */
@Composable
fun PeopleScreen() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val model = peopleModel()
    var choosing by remember { mutableStateOf(false) }
    DetailPage(
        "People", navigator::back,
        actions = {
            Box {
                IconButton({ choosing = true }) { Icon(Icons.Rounded.FilterList, "Group by ${model.grouping.title.lowercase()}") }
                ChoiceMenu(choosing, { choosing = false }, model.grouping, PeopleGrouping.entries, { "By ${it.title.lowercase()}" }) { model.grouping = it }
            }
        },
    ) { padding ->
        LoadableContent(model.state, { scope.launch { model.refresh() } }, Modifier.padding(padding)) { directory ->
            val groups = remember(directory, model.grouping, model.search) { peopleGroups(directory.people, model.grouping, model.search) }
            Refreshable({ model.refresh() }) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                    item("search") { FilterField(model.search, { model.search = it }, "Name, role or client") }
                    if (groups.isEmpty()) item("none") { EmptyState("Nobody found", "No one matches \u201C${model.search}\u201D.", Modifier.fillParentMaxHeight(0.6f)) }
                    groups.forEach { (title, people) ->
                        header(title)
                        group(people, { "$title:${it.key}" }) { person, position -> PersonRow(person, position, Modifier.animateItem()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonRow(person: StaffDirectory.Person, position: RowPosition, modifier: Modifier) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    val email = person.email
    Box(modifier) {
        GroupRow(
            person.name, position = position, supporting = person.jobTitle?.takeIf { it.isNotBlank() },
            leading = { Avatar(person.name, app.api.absoluteUrl(person.avatarUrl)) },
            onLongClick = if (email == null) null else { { menu = true } }, onLongClickLabel = "More actions",
        ) { navigator.open(PersonRoute(person.pageId)) }
        if (email != null) ActionMenu(menu, { menu = false }, listOf(
            MenuAction("Email", Icons.Rounded.Mail) { openOutside(context, "mailto:$email") },
            MenuAction("Copy email", Icons.Rounded.ContentCopy) { scope.launch { clipboard.setClipEntry(ClipData.newPlainText("Email", email).toClipEntry()) } },
        ))
    }
}

/** Someone's card: their face, how to reach them and what they work on. */
@Composable
fun PersonScreen(id: String) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = peopleModel()
    // Their clients' logos come from the client list.
    LaunchedEffect(Unit) { if (app.clientBook.clients == null) app.clientBook.refresh() }
    DetailPage("", navigator::back) { padding ->
        LoadableContent(model.state, { scope.launch { model.refresh() } }, Modifier.padding(padding)) {
            val person = model.person(id) ?: return@LoadableContent EmptyState("They aren\u2019t in the team list", "Their record may have been archived.", Modifier.padding(padding))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(bottom = 24.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(person.name, app.api.absoluteUrl(person.avatarUrl), size = 144.dp)
                    Text(
                        person.preferredName?.takeIf { it.isNotBlank() } ?: person.name, Modifier.padding(top = 16.dp),
                        style = MaterialTheme.typography.headlineMediumEmphasized, textAlign = TextAlign.Center,
                    )
                    val line = listOfNotNull(person.jobTitle, person.pronouns).filter { it.isNotBlank() }.joinToString(" \u00B7 ")
                    if (line.isNotEmpty()) Text(line, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    person.email?.let { email ->
                        FilledTonalButton({ openOutside(context, "mailto:$email") }, Modifier.padding(top = 16.dp)) {
                            Icon(Icons.Rounded.Mail, null, Modifier.padding(end = 8.dp))
                            Text("Email")
                        }
                    }
                }
                if (person.currentClients.isNotEmpty()) SectionHeader("Works on")
                person.currentClients.forEachIndexed { index, client ->
                    val known = app.clientBook.clients?.firstOrNull { it.slug == client.slug }
                    GroupRow(
                        client.name, position = RowPosition(index, person.currentClients.size),
                        leading = { ClientMark(client.name, app.api.absoluteUrl(known?.logoUrl), known?.brandColour) },
                        onClick = client.slug?.let { slug -> { navigator.open(ClientRoute(slug, client.name)) } },
                    )
                }
                SectionHeader("About")
                val facts = listOf(
                    "Email" to person.email, "Department" to person.department, "Reports to" to person.managerName, "Works in" to person.primaryStack,
                    "Type" to person.employmentLabel, "Started" to person.startDate?.atOffset(ZoneOffset.UTC)?.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)),
                ).filter { !it.second.isNullOrBlank() }
                facts.forEachIndexed { index, (label, value) -> GroupRow(value.orEmpty(), position = RowPosition(index, facts.size), overline = label) }
            }
        }
    }
}
