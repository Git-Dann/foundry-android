package uk.co.gitwork.foundry.dispatch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.Dispatch
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.AccountRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.LocalOpenMenu
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ClientChoices
import uk.co.gitwork.foundry.ui.ClientPickerSheet
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.SnackbarMessage
import uk.co.gitwork.foundry.ui.pageBarColours
import kotlin.math.max

/** The chat's column: the whole width of a phone, a readable measure on anything wider. */
private val chatWidth = 720.dp

/** Dispatch: the brief it opens on, the conversation, and the question box riding on the keyboard. */
@Composable
fun DispatchScreen() {
    val app = LocalApp.current
    val desk = app.dispatch
    val chat = desk.chat
    var picking by rememberSaveable { mutableStateOf(false) }
    var showingHistory by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(desk, app.me?.isAdmin) { desk.open(app.me) }
    LaunchedEffect(desk) { desk.refreshHistory() }
    LaunchedEffect(app.clientBook) { if (app.clientBook.clients == null) app.clientBook.refresh() }

    // Someone who may ask about everything is told so by the server; until then, by their role.
    val mayAskCompany = desk.history?.company ?: (app.me?.isAdmin == true)

    AboveKeyboard {
        Scaffold(
            topBar = {
                DispatchBar(
                    onHistory = { showingHistory = true }.takeIf { !desk.history?.conversations.isNullOrEmpty() },
                    onNew = chat?.takeIf { it.turns.isNotEmpty() }?.let { { desk.start(it.clientSlug, it.clientName) } },
                )
            },
            bottomBar = {
                if (chat != null) Box(Modifier.fillMaxWidth().background(FoundryTheme.page), Alignment.Center) {
                    Composer(chat, onPickClient = { picking = true }, Modifier.widthIn(max = chatWidth))
                }
            },
            snackbarHost = { SnackbarHost(LocalSnackbar.current) },
            containerColor = FoundryTheme.page,
            contentWindowInsets = WindowInsets(0),
        ) { padding ->
            when {
                chat != null -> CompositionLocalProvider(LocalUriHandler provides rememberChatUriHandler()) { Conversation(chat, padding) }
                desk.needsClient -> LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                    item {
                        Greeting("Who do you want to ask about?")
                        ClientChoices(null, DispatchDesk.WHOLE_COMPANY.takeIf { mayAskCompany }, { desk.start(Dispatch.COMPANY_SLUG, DispatchDesk.WHOLE_COMPANY) }) {
                            desk.start(it.slug, it.name)
                        }
                    }
                }
                else -> LoadingState(Modifier.padding(padding))
            }
        }
    }
    if (picking) {
        ClientPickerSheet(
            "Ask about", selected = chat?.clientSlug?.takeIf { it != Dispatch.COMPANY_SLUG }, onDismiss = { picking = false },
            first = DispatchDesk.WHOLE_COMPANY.takeIf { mayAskCompany },
            onFirst = { desk.start(Dispatch.COMPANY_SLUG, DispatchDesk.WHOLE_COMPANY) },
        ) { desk.start(it.slug, it.name) }
    }
    if (showingHistory) HistorySheet { showingHistory = false }
}

/** The bar of an assistant's own app: the menu, its name, your earlier chats and a new one. */
@Composable
private fun DispatchBar(onHistory: (() -> Unit)?, onNew: (() -> Unit)?) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    TopAppBar(
        title = { Text("Dispatch") },
        navigationIcon = {
            IconButton(LocalOpenMenu.current) {
                BadgedBox({ if (app.bell.unread > 0) Badge() }) {
                    Icon(Icons.Rounded.Menu, if (app.bell.unread > 0) "Menu, ${app.bell.unread} unread" else "Menu")
                }
            }
        },
        actions = {
            if (onNew != null) IconButton(onNew) { Icon(Icons.Rounded.Add, "New chat") }
            if (onHistory != null) IconButton(onHistory) { Icon(Icons.Rounded.History, "Earlier chats") }
            IconButton({ navigator.open(AccountRoute) }) { Avatar(app.name, app.api.absoluteUrl(app.me?.avatarUrl), size = 32.dp) }
        },
        colors = pageBarColours(),
    )
}

@Composable
private fun Conversation(chat: DispatchChat, padding: PaddingValues) {
    val list = remember(chat) { LazyListState() }
    var following by remember(chat) { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val navigator = LocalNavigator.current

    LaunchedEffect(chat) { chat.loadBrief() }
    SnackbarMessage(chat.message) { chat.message = null }

    // The newest words stay in view while an answer arrives, until the reader scrolls away from them.
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) following = false }
    }
    LaunchedEffect(list) {
        snapshotFlow { !list.isScrollInProgress && !list.canScrollForward }.collect { if (it) following = true }
    }
    LaunchedEffect(list, following) {
        if (!following) return@LaunchedEffect
        snapshotFlow {
            val layout = list.layoutInfo
            Triple(layout.totalItemsCount, layout.viewportSize.height, layout.visibleItemsInfo.lastOrNull()?.let { it.offset + it.size })
        }.collect { (count) -> if (chat.turns.isNotEmpty() && count > 0) list.requestScrollToItem(count - 1) }
    }
    LaunchedEffect(chat.turns.size) { if (chat.turns.lastOrNull() is Turn.Question) following = true }
    LaunchedEffect(navigator.reselected) { if (navigator.reselected > 0) { following = false; list.animateScrollToItem(0) } }

    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
        if (chat.isLoading) {
            LoadingState(Modifier.padding(padding))
            return@Box
        }
        LazyColumn(Modifier.widthIn(max = chatWidth).fillMaxSize(), list, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            if (chat.turns.isEmpty()) {
                item("brief") { Brief(chat) }
            } else {
                items(chat.turns, key = { it.id }, contentType = { it::class }) { TurnView(it, chat, Modifier.animateItem()) }
                if (chat.isAnswering) item("working") { Working(chat) }
            }
            item("end") { Spacer(Modifier.height(4.dp)) }
        }
        val behind by remember(list) { derivedStateOf { !following && list.canScrollForward } }
        AnimatedVisibility(
            behind && chat.turns.isNotEmpty(), Modifier.align(Alignment.BottomCenter).padding(padding).padding(bottom = 8.dp),
            enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut(),
        ) {
            FilledTonalIconButton({ scope.launch { list.animateScrollToItem(list.layoutInfo.totalItemsCount - 1); following = true } }) {
                Icon(Icons.Rounded.ArrowDownward, "Go to the newest message")
            }
        }
    }
}

/** What Dispatch is up to while it answers: nothing once the words are arriving. */
@Composable
private fun Working(chat: DispatchChat) {
    val writing = chat.status == null && chat.turns.lastOrNull() is Turn.Answer
    if (writing) return
    val text = chat.status ?: "Thinking\u2026"
    Row(
        Modifier.padding(horizontal = PageMargin).semantics(mergeDescendants = true) { contentDescription = "Dispatch is working: $text"; liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        LoadingIndicator(Modifier.size(28.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Keeps the page above the keyboard. The keyboard is measured from the bottom of the window, which
 * includes the tab bar under this page, so what's already beneath the page is taken off first.
 */
@Composable
private fun AboveKeyboard(content: @Composable () -> Unit) {
    val keyboard = WindowInsets.ime
    val bar = WindowInsets.navigationBars
    var beneath by remember { mutableIntStateOf(0) }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { beneath = it.findRootCoordinates().size.height - (it.positionInRoot().y.toInt() + it.size.height) }
            .layout { page, constraints ->
                val lift = max(0, max(keyboard.getBottom(this), bar.getBottom(this)) - beneath)
                val placed = page.measure(constraints.offset(vertical = -lift))
                layout(constraints.maxWidth, constraints.maxHeight) { placed.place(0, 0) }
            },
    ) { content() }
}

@Composable
internal fun Greeting(line: String?) {
    val first = LocalApp.current.me?.firstName
    Column(Modifier.padding(horizontal = PageMargin + 4.dp, vertical = 16.dp), Arrangement.spacedBy(4.dp)) {
        Text(if (first == null) "Hello" else "Hello, $first", style = MaterialTheme.typography.displaySmallEmphasized)
        if (line != null) Text(line, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
