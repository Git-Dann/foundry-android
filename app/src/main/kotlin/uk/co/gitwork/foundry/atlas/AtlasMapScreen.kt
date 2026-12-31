package uk.co.gitwork.foundry.atlas

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.AtlasDirectory
import uk.co.gitwork.foundry.core.model.AtlasGlobe
import uk.co.gitwork.foundry.core.model.AtlasSource
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.AtlasClientRoute
import uk.co.gitwork.foundry.shell.AtlasMapRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.pageBarColours

private val nothingYet = AtlasDirectory(online = true, clients = emptyList())

/** Settings' small picture of Atlas: tap it for the full one. Gone if Atlas isn't for this person or this business. */
@Composable
fun AtlasMapCard() {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val model = sessionModel { AtlasModel(it.api) }
    LaunchedEffect(Unit) {
        launch { model.loadDirectory() }
        app.clientBook.refresh()
    }
    if (model.isRefused) return
    Card(
        { navigator.open(AtlasMapRoute) }, Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 16.dp),
        shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = FoundryTheme.card),
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text("Atlas", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Dot(model)
            Text(model.status.words, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Always there, the same size: Atlas on its own until its clients are known, then with them round it.
        AtlasGlobeView(model.directory.valueOrNull ?: nothingYet, model.status, Modifier.fillMaxWidth().height(228.dp), ground = FoundryTheme.card)
    }
    GroupNote("What Atlas reads and the clients it can answer about.")
}

/** The whole globe, over a card for each client. Swipe the cards and it turns to each in turn; tap it and the cards follow. */
@Composable
fun AtlasMapScreen() {
    val navigator = LocalNavigator.current
    val app = LocalApp.current
    val model = sessionModel { AtlasModel(it.api) }
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    // The Mac checks in all the time; so does this while it's open.
    LifecycleResumeEffect(model) {
        val reading = scope.launch {
            launch { app.clientBook.refresh() }
            while (true) { model.loadDirectory(); delay(30_000) }
        }
        onPauseOrDispose { reading.cancel() }
    }
    Scaffold(
        topBar = { TopAppBar({ Text("Atlas") }, navigationIcon = { BackButton(navigator::back) }, colors = pageBarColours()) },
        bottomBar = { model.directory.valueOrNull?.let { Cards(model, it, selected) { id -> selected = id } } },
        containerColor = FoundryTheme.page,
    ) { padding ->
        val directory = model.directory
        // Nothing to turn, and nothing kept from last time: say why, and offer another go.
        if (directory is Loadable.Failed) LoadableContent(directory, { scope.launch { model.loadDirectory() } }, Modifier.padding(padding)) { }
        else AtlasGlobeView(directory.valueOrNull ?: nothingYet, model.status, Modifier.fillMaxSize().padding(padding), selected) { selected = it }
    }
}

@Composable
private fun Cards(model: AtlasModel, directory: AtlasDirectory, selected: String?, onSelect: (String?) -> Unit) {
    val globe = remember(directory) { AtlasGlobe(directory) }
    val pager = rememberPagerState { globe.clients.size + 1 }
    val chosen = globe.clients.indexOfFirst { it.id == selected } + 1
    val latest by rememberUpdatedState(selected)
    LaunchedEffect(chosen) { if (pager.targetPage != chosen) pager.animateScrollToPage(chosen) }
    // Only a finger on the cards turns the globe: scrolling them there from a tap passes everyone between.
    LaunchedEffect(pager, globe) {
        var swiped = false
        launch { pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) swiped = true } }
        snapshotFlow { if (pager.isScrollInProgress) null else pager.currentPage }.collect { page ->
            if (page == null || !swiped) return@collect
            swiped = false
            val id = globe.clients.getOrNull(page - 1)?.id
            // A source has no card of its own: it's told about on the first.
            if (id != latest && !(id == null && globe.body(latest)?.kind is AtlasGlobe.Kind.Source)) onSelect(id)
        }
    }
    HorizontalPager(
        pager, Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 12.dp),
        contentPadding = PaddingValues(horizontal = 20.dp), pageSpacing = 8.dp, beyondViewportPageCount = 1,
        key = { globe.clients.getOrNull(it - 1)?.id ?: "atlas" },
    ) { page ->
        when (val kind = globe.clients.getOrNull(page - 1)?.kind) {
            is AtlasGlobe.Kind.Client -> ClientCard(kind.client)
            else -> Overview(model, directory, (globe.body(selected)?.kind as? AtlasGlobe.Kind.Source)?.source)
        }
    }
}

/** Atlas as a whole, or what a chosen source is. */
@Composable
private fun Overview(model: AtlasModel, directory: AtlasDirectory, source: AtlasSource?) = GlobeCard({
    if (source != null) SourceMark(source, size = 40.dp)
    Column(Modifier.weight(1f)) {
        Text(source?.label ?: title(model), style = MaterialTheme.typography.titleMediumEmphasized)
        Text(
            when {
                source != null -> source.covers
                model.failure != null -> model.failure?.message.orEmpty()
                model.status == AtlasStatus.OFFLINE -> "Asleep until the Work Mac wakes up."
                directory.clients.isEmpty() -> "Reading your business\u2019s records."
                else -> "The bigger a client, the more it has open."
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}) {
    Figure(directory.clients.size, if (directory.clients.size == 1) "Client" else "Clients")
    Figure(directory.clients.sumOf { it.open }, "Open")
    Figure(directory.done, "Done, 4 weeks")
}

@Composable
private fun ClientCard(client: AtlasDirectory.Client) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val known = app.clientBook.find(client.slug)
    GlobeCard({
        ClientMark(client.name, app.api.absoluteUrl(known?.logoUrl), known?.brandColour)
        Text(client.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized)
        Button({ navigator.open(AtlasClientRoute(client.slug, client.name)) }, Modifier.semantics { contentDescription = "Ask about ${client.name}" }) { Text("Ask") }
    }) {
        Figure(client.open, "Open")
        Figure(client.created, "New, 4 weeks")
        Figure(client.done, "Done, 4 weeks")
    }
}

@Composable
private fun GlobeCard(heading: @Composable RowScope.() -> Unit, figures: @Composable RowScope.() -> Unit) =
    Card(Modifier.fillMaxWidth(), MaterialTheme.shapes.extraLarge, CardDefaults.cardColors(containerColor = FoundryTheme.card)) {
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically, heading)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), content = figures)
        }
    }

@Composable
private fun RowScope.Figure(value: Int, label: String) = Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
    Text("%,d".format(value), style = MaterialTheme.typography.headlineSmallEmphasized.copy(fontFeatureSettings = "tnum"))
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal fun title(model: AtlasModel): String = when (model.status) {
    AtlasStatus.UNREACHABLE -> "Couldn\u2019t reach Atlas"
    AtlasStatus.OFFLINE -> "Atlas is offline"
    else -> model.status.words
}
