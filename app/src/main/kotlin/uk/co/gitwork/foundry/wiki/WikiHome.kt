package uk.co.gitwork.foundry.wiki

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.ui.platform.LocalContext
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
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.shell.WikiRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.SearchPage
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.shareText

/** A client's wiki: the client, then the sections that are switched on, in the web's groups, each saying where it stands. */
@Composable
fun WikiHome(route: WikiRoute) = WikiFrame(route.slug, route.name) { model, wiki ->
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
    fun open(section: WikiSectionId, item: String? = null) = navigator.open(WikiPageRoute(route.slug, section, item))

    // A link can name a section. One that's switched off, or that only the web draws, stays here.
    LaunchedEffect(route.section, model.sections) {
        val section = WikiSectionId.of(route.section)
        if (!asked && section != null && section.isNative && section in model.sections) { asked = true; open(section) }
    }

    SearchPage("Search the wiki", search, { search = it }, navigator::back, actions = {
        OverflowMenu(listOf(
            MenuAction("Open in browser", Icons.AutoMirrored.Rounded.OpenInNew) { openWeb(context, url) },
            MenuAction("Share link", Icons.Rounded.Share) { shareText(context, url, "${model.name} wiki") },
            MenuAction("Copy link", Icons.Rounded.ContentCopy) { copy("Wiki link", url) },
        ))
    }) { padding ->
        Refreshable({ model.load() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                if (words.isNotEmpty()) hits?.let { results(it, words) { hit -> open(hit.section, hit.item) } }
                else sections(model, wiki, opening) { section ->
                    if (section.isNative) open(section)
                    else if (opening == null) {
                        opening = section
                        scope.launch { try { openWeb(context, model.signedInUrl(section.webId(wiki))) } finally { opening = null } }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.sections(model: WikiModel, wiki: ClientWiki, opening: WikiSectionId?, open: (WikiSectionId) -> Unit) {
    item("client") { ClientHeader(model, wiki, Modifier.animateItem()) }
    val links = listOf("Production" to wiki.headerLinks?.productionUrl, "Staging" to wiki.headerLinks?.stagingUrl)
        .mapNotNull { (title, link) -> webAddress(link)?.let { title to it } }
    group(links, { "link:${it.first}" }) { (title, link), position -> LinkRow(title, link, position, Modifier.animateItem()) }
    WikiSectionGroup.entries.forEach { group ->
        val shown = model.sections.filter { it.group == group }
        if (shown.isEmpty()) return@forEach
        header(group.title)
        group(shown, { it.id }) { section, position ->
            val state = wiki.stateOf(section, model.invoices)
            GroupRow(
                section.title, Modifier.animateItem(), position,
                trailing = when {
                    opening == section -> { { LoadingIndicator(Modifier.size(24.dp)) } }
                    !section.isNative -> { { WebArrow() } }
                    state != null -> { { Text(state, style = MaterialTheme.typography.bodyMedium) } }
                    else -> null
                },
            ) { open(section) }
        }
    }
    item("foot") { Spacer(Modifier.padding(12.dp)) }
}

@Composable
private fun ClientHeader(model: WikiModel, wiki: ClientWiki, modifier: Modifier) {
    val app = LocalApp.current
    val client = app.clientBook.find(model.slug)
    val under = wiki.updatedAt?.let { "Updated ${ago(it)}" } ?: wiki.website?.takeIf { it.isNotBlank() }?.let(::hostOf)
    Row(
        modifier.padding(horizontal = PageMargin + 4.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        ClientMark(model.name, app.api.absoluteUrl(client?.logoUrl), client?.brandColour, size = 64.dp)
        Column {
            Text(wiki.clientName, style = MaterialTheme.typography.headlineSmallEmphasized)
            if (under != null) Text(under, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun LazyListScope.results(hits: List<WikiHit>, words: String, open: (WikiHit) -> Unit) {
    if (hits.isEmpty()) item("none") { EmptyState("Nothing found", "Nothing in this wiki matches \u201C$words\u201D.", Modifier.fillParentMaxHeight(0.6f)) }
    hits.groupBy { it.group }.forEach { (title, found) ->
        header(title)
        group(found, { "$title:${it.section}:${it.item}" }) { hit, position ->
            GroupRow(hit.title, Modifier.animateItem(), position, supporting = hit.snippet) { open(hit) }
        }
    }
}
