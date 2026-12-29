package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiSectionGroup
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.PortalWebRoute
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.shell.WikiRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.AvatarStack
import uk.co.gitwork.foundry.ui.CardGrid
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.Face
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.SearchPage
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.shareText

/** A client's wiki: the client, then the sections that are switched on, in the web's groups, each saying where it stands. */
@Composable
fun WikiHome(route: WikiRoute) = WikiFrame(route.slug, route.name) { model, wiki -> WikiContents(model, wiki, route.section) }

/** [leaveOut] is what a client has as tabs, and [lead] what's waiting on them, above everything else. */
@Composable
fun WikiContents(model: WikiModel, wiki: ClientWiki, startAt: String? = null, leaveOut: Set<WikiSectionId> = emptySet(), lead: LazyListScope.() -> Unit = {}) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copy = rememberCopy()
    var search by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf(false) }
    var opening by remember { mutableStateOf<WikiSectionId?>(null) }
    val url = model.webUrl()
    val words = search.trim()
    val hits by produceState<List<WikiHit>?>(null, words, wiki, model.invoices) {
        value = if (words.isEmpty()) null else withContext(Dispatchers.Default) { wiki.search(words, wiki.shownSections(model.invoices)) }
    }
    fun open(section: WikiSectionId, item: String? = null) = navigator.open(WikiPageRoute(model.slug, section, item))

    // A link can name a section. One that's switched off, or that only the web draws, stays here.
    LaunchedEffect(startAt, model.sections) {
        val section = WikiSectionId.of(startAt)
        if (!asked && section != null && section.isNative && section in model.sections) { asked = true; open(section) }
    }

    SearchPage("Search the wiki", search, { search = it }, navigator::back, actions = {
        // A client's own address is their way in, so it isn't handed round from here.
        if (!model.isClient) OverflowMenu(listOf(
            MenuAction("Open in browser", Icons.AutoMirrored.Rounded.OpenInNew) { openWeb(context, url) },
            MenuAction("Share link", Icons.Rounded.Share) { shareText(context, url, "${model.name} wiki") },
            MenuAction("Copy link", Icons.Rounded.ContentCopy) { copy("Wiki link", url) },
        ))
    }) { padding ->
        Refreshable({ model.load() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                if (words.isNotEmpty()) hits?.let { results(it, words) { hit -> open(hit.section, hit.item) } }
                else sections(model, wiki, opening, leaveOut, lead) { section ->
                    if (section.isNative) open(section)
                    else if (model.isClient) navigator.open(PortalWebRoute(section))
                    else if (opening == null) {
                        opening = section
                        scope.launch { try { openWeb(context, model.signedInUrl(section.webId(wiki))) } finally { opening = null } }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.sections(model: WikiModel, wiki: ClientWiki, opening: WikiSectionId?, leaveOut: Set<WikiSectionId>, lead: LazyListScope.() -> Unit, open: (WikiSectionId) -> Unit) {
    item("client") { ClientCard(model, wiki, Modifier.animateItem()) }
    lead()
    WikiSectionGroup.entries.forEach { group ->
        val (wide, small) = model.sections.filter { it.group == group && it !in leaveOut }.partition { it.hasGlance(wiki) }
        if (wide.isEmpty() && small.isEmpty()) return@forEach
        header(group.title)
        // What's worth more than a figure takes the width of the page; the rest sit side by side.
        wide.forEachIndexed { index, section ->
            item(section.id) { GlanceCard(section, wiki, Modifier.animateItem().padding(top = if (index > 0) 8.dp else 0.dp).acrossPage()) { open(section) } }
        }
        if (small.isNotEmpty()) item("cards:${group.id}") {
            CardGrid(small.size, Modifier.animateItem().padding(top = if (wide.isEmpty()) 0.dp else 8.dp)) { index, cell ->
                val section = small[index]
                SectionCard(section, model.isClient, wiki.stateOf(section, model.invoices), opening == section, cell) { open(section) }
            }
        }
    }
    item("foot") { Spacer(Modifier.padding(12.dp)) }
}

/** The client in their own colours, with their live and staging sites a tap away. */
@Composable
private fun ClientCard(model: WikiModel, wiki: ClientWiki, modifier: Modifier) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val under = wiki.updatedAt?.let { "Updated ${ago(it)}" } ?: wiki.website?.takeIf { it.isNotBlank() }?.let(::hostOf)
    Card(modifier.padding(top = 8.dp).acrossPage(), MaterialTheme.shapes.extraLarge, CardDefaults.cardColors(scheme.secondaryContainer, scheme.onSecondaryContainer)) {
        Column(Modifier.padding(20.dp)) {
            ClientMark(model.name, app.api.absoluteUrl(model.logoUrl), model.brandColour, size = 80.dp)
            Column(Modifier.padding(top = 16.dp).semantics(mergeDescendants = true) {}) {
                Text(wiki.clientName, style = MaterialTheme.typography.headlineMediumEmphasized)
                if (under != null) Text(under)
            }
            val live = webAddress(wiki.headerLinks?.productionUrl)
            val staging = webAddress(wiki.headerLinks?.stagingUrl)
            if (live != null || staging != null) FlowRow(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                if (live != null) Button({ openWeb(context, live) }, ButtonDefaults.shapes()) { SiteLabel("Live site", Icons.Rounded.Language) }
                if (staging != null) Button({ openWeb(context, staging) }, ButtonDefaults.shapes(), colors = ButtonDefaults.buttonColors(scheme.surfaceBright, scheme.onSurface)) { SiteLabel("Staging", Icons.Rounded.Construction) }
            }
        }
    }
}

@Composable
private fun SiteLabel(text: String, icon: ImageVector) {
    Icon(icon, null, Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
    Text(text)
}

/** A section: what it is, the figure across from it, and what the figure counts or what's newest. */
@Composable
private fun SectionCard(section: WikiSectionId, isClient: Boolean, state: SectionState, opening: Boolean, modifier: Modifier, onClick: () -> Unit) = WikiCard(modifier, onClick) {
    CardHead(start = { Icon(section.icon, null, tint = MaterialTheme.colorScheme.primary) }) {
        if (opening) LoadingIndicator(Modifier.size(24.dp))
        else if (!section.isNative && !isClient) WebArrow()
        else if (state.figure != null) Text(
            state.figure, Modifier.semantics { contentDescription = state.spoken ?: state.figure }, maxLines = 1,
            style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"),
        )
    }
    CardWords(section.title, state.words)
}

private val ClientWiki.headline: ClientWiki.Metric? get() = metrics.metrics.firstOrNull { it.hidden != true && it.value != null && it.history.orEmpty().filterNotNull().size >= 2 }

/** The sections whose state is worth more than a figure. */
internal fun WikiSectionId.hasGlance(wiki: ClientWiki): Boolean = when (this) {
    WikiSectionId.DELIVERY -> wiki.deliverySummary().percent != null
    WikiSectionId.METRICS -> wiki.headline != null
    WikiSectionId.MONITORS -> wiki.monitors.monitors.any { !it.isPaused }
    WikiSectionId.TEAM -> wiki.team.size + wiki.productTeam.size > 1
    else -> false
}

/** How far along the work is, the main figure and its line, whether everything's up, or the faces of who's on it. */
@Composable
private fun GlanceCard(section: WikiSectionId, wiki: ClientWiki, modifier: Modifier, onClick: () -> Unit) = WikiCard(modifier, onClick) {
    Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(section.icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(section.title, style = MaterialTheme.typography.titleMedium)
    }
    when (section) {
        WikiSectionId.DELIVERY -> {
            val summary = wiki.deliverySummary()
            RingRow((summary.percent ?: 0) / 100f) {
                CardWords("${summary.done} of ${summary.total} done", summary.nextMilestone?.let { "Next: ${it.name}, ${utcDay(it.date)}" })
            }
        }
        WikiSectionId.METRICS -> wiki.headline?.let { metric ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
                MetricWords(metric, Modifier.weight(1f))
                MetricLine(metric, Modifier.weight(1f).height(56.dp))
            }
        }
        WikiSectionId.MONITORS -> MonitorHealth(wiki.monitors.monitors)
        else -> {
            val app = LocalApp.current
            val people = wiki.productTeam + wiki.team
            AvatarStack(
                people.map { Face(it.name, app.api.absoluteUrl(it.avatarUrl)) },
                Modifier.semantics { contentDescription = people.joinToString(", ") { it.name } }, size = 48.dp, max = 6,
            )
        }
    }
}

private fun LazyListScope.results(hits: List<WikiHit>, words: String, open: (WikiHit) -> Unit) {
    if (hits.isEmpty()) item("none") { EmptyState("Nothing found", "Nothing in this wiki matches \u201C$words\u201D.", Modifier.fillParentMaxHeight(0.6f)) }
    hits.groupBy { it.group }.forEach { (title, found) ->
        header(title)
        group(found.distinct(), { "$title:${it.section}:${it.item}:${it.title}:${it.snippet}" }) { hit, position ->
            GroupRow(hit.title, Modifier.animateItem(), position, supporting = hit.snippet) { open(hit) }
        }
    }
}
