package uk.co.gitwork.foundry.clients

import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientFact
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.canManageClients
import uk.co.gitwork.foundry.core.model.canPlaceDevelopers
import uk.co.gitwork.foundry.core.model.portalUrl
import uk.co.gitwork.foundry.dispatch.askDispatch
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.share.ClientShortcuts
import uk.co.gitwork.foundry.shell.AtlasClientRoute
import uk.co.gitwork.foundry.shell.BoardRoute
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.WikiRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.BackButton
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.ClientTheme
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.isLargeText

/**
 * A client's page, in the colours of their logo: who they are and where to go at the top, on a band
 * that shrinks into the bar, then how the work is going, who's on it, and what's been agreed.
 */
@Composable
internal fun ClientPage(model: ClientModel, onBack: () -> Unit) {
    val app = LocalApp.current
    val client = model.summary
    val logo = app.api.absoluteUrl(client.logoUrl)
    ClientTheme(client.name, logo, client.brandColour) {
        Box(Modifier.grows("client:${client.slug}", MaterialTheme.shapes.extraLarge).fillMaxSize()) { Page(model, client, logo, onBack) }
    }
}

@Composable
private fun Page(model: ClientModel, client: ClientSummary, logo: String?, onBack: () -> Unit) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val canManage = app.me?.canManageClients == true
    val canPlace = app.me?.canPlaceDevelopers == true

    // The bar names the page once the name itself has gone under it.
    var nameEnds by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    val named by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > nameEnds } }
    // A link to a client that's gone has nobody to show.
    val isMissing = model.detail == null && client.id.isEmpty() && model.failure != null
    val isKnown = client.name.isNotBlank() && !isMissing
    val band = if (isKnown) MaterialTheme.colorScheme.secondaryContainer else FoundryTheme.page
    val onBand = MaterialTheme.colorScheme.onSecondaryContainer

    LaunchedEffect(model) { model.refreshFacts() }
    LaunchedEffect(client.slug, client.logoUrl) { if (app.clientBook.menu.any { it.slug == client.slug }) ClientShortcuts.used(context.applicationContext, client) }

    fun run(work: suspend () -> String?) { scope.launch { work()?.let { snackbar.showSnackbar(it) } } }
    fun copy(text: String) { scope.launch { clipboard.setClipEntry(ClipData.newPlainText(client.name, text).toClipEntry()) } }
    fun wrong(fact: ClientFact) = scope.launch { model.markWrong(fact, snackbar) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    AnimatedVisibility(named, enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()), exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())) {
                        Text(client.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (isMissing) return@TopAppBar
                    IconButton({ app.shareClient(client, context) }) { Icon(Icons.Rounded.Share, "Share") }
                    OverflowMenu(buildList {
                        val address = app.api.baseUrl.portalUrl(client.slug).toString()
                        if (app.canUseAtlas) add(MenuAction("Ask Atlas") { navigator.open(AtlasClientRoute(client.slug, client.name)) })
                        add(MenuAction("Open on the web") { openWeb(context, address) })
                        add(MenuAction("Copy link") { copy(address) })
                        if (!canManage || model.detail == null) return@buildList
                        add(MenuAction("New project", group = 1) { model.open = Open.AddProject })
                        add(MenuAction("Edit client", group = 1) { model.open = Open.Edit })
                        when (client.status) {
                            "ACTIVE" -> add(MenuAction("Pause client", group = 1) { model.open = Open.Pause })
                            "INACTIVE" -> add(MenuAction("Make active", group = 1) { run(model::activate) })
                        }
                        add(MenuAction("Delete client", destructive = true, group = 2) { model.open = Open.Delete })
                    })
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = band, scrolledContainerColor = band,
                    navigationIconContentColor = onBand, titleContentColor = onBand, actionIconContentColor = onBand,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = FoundryTheme.page,
    ) { padding ->
        val sides = LocalLayoutDirection.current
        // With nothing to show, the page itself says why.
        Refreshable({ model.refresh(); if (model.detail != null) run { model.failure?.message } }, Modifier.padding(top = padding.calculateTopPadding(), start = padding.calculateStartPadding(sides), end = padding.calculateEndPadding(sides))) {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = padding.calculateBottomPadding() + 32.dp)) {
                if (isKnown) item("hero") {
                    Hero(client, logo, model.detail?.client?.city, model.detail?.client?.createdAt?.localDay()?.year, onNameEnds = { nameEnds = it }) {
                        app.askDispatch(navigator, client.slug, client.name)
                    }
                }
                when {
                    isMissing ->
                        item("failed") { EmptyState("Couldn\u2019t load this client", model.failure?.message, Modifier.fillParentMaxHeight(0.8f), action = "Try again") { scope.launch { model.refresh() } } }
                    !model.hasLoaded -> item("loading") { LoadingState(Modifier.fillParentMaxHeight(0.4f)) }
                    else -> {
                        if (model.detail == null) model.failure?.let { why ->
                            item("failed") { EmptyState("Couldn\u2019t load this client", why.message, Modifier.fillParentMaxHeight(0.4f), action = "Try again") { scope.launch { model.refresh() } } }
                        }
                        clientSections(
                            model, client, app, canManage, canPlace,
                            actions = SectionActions(
                                person = { model.open = Open.Person(it) },
                                addDeveloper = { model.open = Open.AddDeveloper },
                                project = { model.open = Open.EditProject(it) },
                                task = { task -> navigator.open(TaskRoute(task.id, client.slug, task.title)) },
                                follow = { href, title -> app.follow(href, title, client, navigator, context) },
                                allFacts = { navigator.open(ClientFactsRoute(client.slug, client.name)) },
                                wrong = { wrong(it) },
                                copy = ::copy,
                                web = { openWeb(context, it) },
                                contact = { context.contact(it) },
                            ),
                        )
                    }
                }
            }
        }
    }

    val close = { model.open = null }
    when (val now = model.open) {
        null -> Unit
        Open.Edit -> model.detail?.client?.let { record ->
            EditClientForm(record, close) { draft, before ->
                model.save(draft, before).also { if (it == null && model.slug != client.slug) navigator.renamed(client.slug, ClientRoute(model.slug, draft.name)) }
            }
        }
        Open.Pause -> PauseSheet(client.name, close, model::pause)
        Open.Delete -> ConfirmDialog(
            "Delete ${client.name}?",
            "It comes off every list and its team comes off it. Everything on it is kept, and you can bring it back from Recently deleted.",
            confirm = "Delete", onDismiss = close,
        ) { model.open = null; run { model.delete().also { if (it == null) onBack() } } }
        Open.AddDeveloper -> AddDeveloper(model, close)
        Open.AddProject -> ProjectForm(model, null, close)
        is Open.EditProject -> ProjectForm(model, now.project, close)
        is Open.Person -> TeamMemberSheet(now.member, client, model.timeline, takeOff = if (canPlace) model::takeOff else null, onDismiss = close)
    }
}

/** The client's logo, name and one line about them, then the two places the work happens. */
@Composable
private fun Hero(client: ClientSummary, logo: String?, city: String?, since: Int?, onNameEnds: (Float) -> Unit, onAsk: () -> Unit) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(scheme.secondaryContainer, RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp)).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ClientMark(client.name, logo, client.brandColour, Modifier.travels("logo:${client.slug}"), size = 144.dp)
        Text(
            client.name, Modifier.padding(top = 20.dp).onPlaced { onNameEnds(it.boundsInParent().bottom) }.semantics { heading() },
            style = MaterialTheme.typography.headlineLargeEmphasized, color = scheme.onSecondaryContainer, textAlign = TextAlign.Center,
        )
        val facts = line(client.standing, city, since?.let { "Since $it" })
        if (facts.isNotEmpty()) Text(facts, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge, color = scheme.onSecondaryContainer, textAlign = TextAlign.Center)
        Row(Modifier.padding(top = 24.dp).widthIn(max = 440.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val quiet = ButtonDefaults.buttonColors(scheme.surfaceBright, scheme.onSurface)
            HeroButton("Board", Icons.Rounded.ViewKanban, Modifier.weight(1f), ButtonDefaults.buttonColors()) { navigator.open(BoardRoute(client.slug, client.name)) }
            HeroButton("Wiki", Icons.AutoMirrored.Rounded.MenuBook, Modifier.weight(1f), quiet) { navigator.open(WikiRoute(client.slug, name = client.name)) }
            if (app.me?.canUseDispatch == true) FilledIconButton(
                onAsk, IconButtonDefaults.shapes(), Modifier.size(IconButtonDefaults.mediumContainerSize()),
                colors = IconButtonDefaults.filledIconButtonColors(scheme.surfaceBright, scheme.onSurface),
            ) { Icon(Icons.Rounded.Forum, "Ask Dispatch about ${client.name}", Modifier.size(IconButtonDefaults.mediumIconSize)) }
        }
    }
}

@Composable
private fun HeroButton(label: String, icon: ImageVector, modifier: Modifier, colours: ButtonColors, onClick: () -> Unit) {
    val height = ButtonDefaults.MediumContainerHeight
    // At the largest text sizes there's no room for the picture beside the word.
    val showsIcon = !isLargeText
    Button(onClick, ButtonDefaults.shapesFor(height), modifier.heightIn(min = height), colors = colours, contentPadding = PaddingValues(horizontal = 16.dp)) {
        if (showsIcon) {
            Icon(icon, null, Modifier.size(ButtonDefaults.iconSizeFor(height)))
            Spacer(Modifier.size(ButtonDefaults.iconSpacingFor(height)))
        }
        Text(label, style = ButtonDefaults.textStyleFor(height), maxLines = 1)
    }
}

/** Says what pausing does, with room to say why. It stays open, with what was typed, if Foundry refuses. */
@Composable
private fun PauseSheet(name: String, onDismiss: () -> Unit, pause: suspend (String) -> String?) {
    val scope = rememberCoroutineScope()
    var note by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    FoundrySheet(onDismiss, "Pause $name?", edited = note.isNotBlank(), sending = sending) { close ->
        Text(
            "Everyone working on it comes off the client. Making it active again doesn\u2019t put them back.",
            Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextFieldRow("Why (optional)", note, { note = it })
        Button({
            sending = true
            scope.launch {
                problem = pause(note)
                sending = false
                if (problem == null) close()
            }
        }, Modifier.align(Alignment.End).padding(horizontal = PageMargin, vertical = 8.dp), enabled = !sending) { Text("Pause") }
        problem?.let { MessageDialog("Couldn\u2019t pause it", it) { problem = null } }
    }
}
