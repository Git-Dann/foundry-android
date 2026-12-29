package uk.co.gitwork.foundry.atlas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.AtlasDirectory
import uk.co.gitwork.foundry.core.model.AtlasSource
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.AtlasClientRoute
import uk.co.gitwork.foundry.shell.AtlasMapRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.pageBarColours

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
        Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.SpaceBetween) {
            Text("Atlas", style = MaterialTheme.typography.bodyLarge)
            Text(model.state, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        model.directory.valueOrNull?.let {
            AtlasMapView(it, model.isOnline, Modifier.fillMaxWidth().height(228.dp).padding(start = 8.dp, end = 8.dp, bottom = 8.dp).clearAndSetSemantics {})
        }
    }
    GroupNote("What Atlas reads and the clients it can answer about.")
}

/** The whole picture. Tap anything on it to see what it is. */
@Composable
fun AtlasMapScreen() {
    val navigator = LocalNavigator.current
    val app = LocalApp.current
    val model = sessionModel { AtlasModel(it.api) }
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var left by remember { mutableIntStateOf(0) }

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
        bottomBar = { model.directory.valueOrNull?.let { Caption(model, it, selected, left) } },
        containerColor = FoundryTheme.page,
    ) { padding ->
        LoadableContent(model.directory, { scope.launch { model.loadDirectory() } }, Modifier.padding(padding)) { directory ->
            AtlasMapView(directory, model.isOnline, Modifier.fillMaxSize().padding(padding), selected, { left = it }) { selected = it }
        }
    }
}

@Composable
private fun Caption(model: AtlasModel, directory: AtlasDirectory, selected: String?, left: Int) {
    val navigator = LocalNavigator.current
    val client = directory.clients.firstOrNull { "client:${it.slug}" == selected }
    val source = AtlasSource.entries.firstOrNull { "source:${it.key}" == selected }
    Card(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(PageMargin), MaterialTheme.shapes.extraLarge, CardDefaults.cardColors(containerColor = FoundryTheme.card),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(client?.name ?: source?.label ?: title(model), style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    when {
                        client != null -> "${client.open} open. ${client.created} in and ${client.done} done in 4 weeks."
                        source != null -> source.covers
                        model.failure != null -> model.failure?.message.orEmpty()
                        !directory.online -> "It comes back when the Work Mac is awake and connected."
                        directory.clients.isEmpty() -> "Reading your business\u2019s records through Foundry."
                        else -> "A bigger client has more open work. A thicker line has moved more in 4 weeks." +
                            if (left == 0) "" else " $left quieter ${if (left == 1) "client isn\u2019t" else "clients aren\u2019t"} shown."
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (client != null) Button({ navigator.open(AtlasClientRoute(client.slug, client.name)) }) { Text("Ask") }
        }
    }
}

internal fun title(model: AtlasModel): String = when {
    model.failure != null -> "Couldn\u2019t reach Atlas"
    model.directory.valueOrNull?.online == false -> "Atlas is offline"
    else -> model.state
}
