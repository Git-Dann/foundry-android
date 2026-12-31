package uk.co.gitwork.foundry.ui

import androidx.core.view.WindowCompat
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError

/** Something Foundry refused, said once at the foot of the screen. */
@Composable
fun ErrorSnackbar(error: ApiError?, onShown: () -> Unit) {
    val snackbar = LocalSnackbar.current
    LaunchedEffect(error) {
        if (error == null) return@LaunchedEffect
        // Showing it takes seconds; clearing the error first would cancel this.
        snackbar.showSnackbar(error.message)
        onShown()
    }
}

/** Short messages at the foot of the screen, with Undo where it makes sense. One host for the app. */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

/**
 * A page you went into: its name large under the bar, shrinking into it as you scroll. The content
 * gets the padding to use as `contentPadding`, so lists run under the system bars.
 */
@Composable
fun DetailPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val label = remember { AddLabel() }
    Scaffold(
        modifier.nestedScroll(scroll.nestedScrollConnection).nestedScroll(label),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                subtitle = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                navigationIcon = { LocalPageMenu.current?.invoke() ?: BackButton(onBack) },
                actions = actions,
                colors = pageBarColours(),
                scrollBehavior = scroll,
            )
        },
        bottomBar = bottomBar,
        floatingActionButton = { CompositionLocalProvider(LocalAddLabel provides label, floatingActionButton) },
        snackbarHost = { PageSnackbar() },
        containerColor = FoundryTheme.page,
    ) { content(it) }
}

/** A bar the colour of its page, a shade deeper once something is under it. */
@Composable
fun pageBarColours() = TopAppBarDefaults.topAppBarColors(
    containerColor = FoundryTheme.page, scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
)

/** What a page that is a tab's own has in place of Back. */
val LocalPageMenu = staticCompositionLocalOf<(@Composable () -> Unit)?> { null }

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
}

/**
 * A short job or a few choices, from the bottom. It opens as tall as its content. One with something typed in it
 * ([edited]) asks before a swipe, a tap outside or Back throws that away, and none of them close it while it's [sending].
 */
@Composable
fun FoundrySheet(onDismiss: () -> Unit, title: String? = null, edited: Boolean = false, sending: Boolean = false, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val asks by rememberUpdatedState(edited)
    val waits by rememberUpdatedState(sending)
    var closing by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf(false) }
    val state = rememberBottomSheetState(
        initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { next ->
            val may = next != SheetValue.Hidden || closing || !asks && !waits
            if (!may && !waits) discarding = true
            may
        },
    )
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { closing = true; scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(onDismiss, sheetState = state) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            if (title != null) {
                Text(title, Modifier.padding(horizontal = PageMargin + 8.dp).padding(bottom = 12.dp), style = MaterialTheme.typography.titleLargeEmphasized)
            }
            content(close)
        }
        if (discarding) ConfirmDialog("Discard your changes?", confirm = "Discard", dismiss = "Keep editing", onDismiss = { discarding = false }) { discarding = false; close() }
    }
}

/** The choice at the foot of a sheet: the main action, and the other one beside it when there is one. */
@Composable
fun SheetButtons(
    primary: String,
    onPrimary: () -> Unit,
    secondary: String? = null,
    secondaryIsDestructive: Boolean = false,
    enabled: Boolean = true,
    onSecondary: () -> Unit = {},
) {
    @Composable fun Main(modifier: Modifier) = Button(onPrimary, modifier.heightIn(min = 56.dp), enabled = enabled) { Text(primary, textAlign = TextAlign.Center) }
    @Composable fun Other(modifier: Modifier) = if (secondary != null) OutlinedButton(
        onSecondary, modifier.heightIn(min = 56.dp), enabled = enabled,
        colors = if (secondaryIsDestructive) ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.outlinedButtonColors(),
    ) { Text(secondary, textAlign = TextAlign.Center) } else Unit

    val place = Modifier.fillMaxWidth().padding(horizontal = PageMargin + 8.dp).padding(top = 20.dp)
    // Side by side, large words break in the middle; one above the other they don't.
    if (isLargeText) Column(place, Arrangement.spacedBy(8.dp)) { Main(Modifier.fillMaxWidth()); Other(Modifier.fillMaxWidth()) }
    else Row(place, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Other(Modifier.weight(1f)); Main(Modifier.weight(1f)) }
}

/** Asked before a form is sent, when sending reaches other people. */
class FormQuestion(val title: String, val text: String, val confirm: String)

/**
 * A form over the whole screen, as Google Calendar edits an event: ✕, a title and one button.
 * [edited] asks before throwing changes away. [onSave] returns null when it worked, or what to say.
 */
@Composable
fun FormScreen(
    title: String,
    saveLabel: String,
    onDismiss: () -> Unit,
    edited: Boolean,
    canSave: Boolean,
    onSave: suspend () -> String?,
    question: FormQuestion? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var discarding by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val save: () -> Unit = {
        saving = true
        scope.launch {
            failure = try { onSave() } finally { saving = false }
            if (failure == null) onDismiss()
        }
    }
    val close = { if (edited && !saving) discarding = true else if (!saving) onDismiss() }

    FullScreenDialog(close) {
        val scroll = TopAppBarDefaults.pinnedScrollBehavior()
        Scaffold(
            Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = pageBarColours(), scrollBehavior = scroll,
                    navigationIcon = { IconButton(close) { Icon(Icons.Rounded.Close, "Close") } },
                    actions = {
                        actions()
                        Button(
                            onClick = { if (question == null) save() else asking = true },
                            enabled = canSave && !saving,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        ) { if (saving) LoadingIndicator(Modifier.size(24.dp)) else Text(saveLabel) }
                    },
                )
            },
            containerColor = FoundryTheme.page,
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 32.dp)) { content() }
            }
        }
    }
    if (discarding) {
        ConfirmDialog("Discard your changes?", confirm = "Discard", dismiss = "Keep editing", onDismiss = { discarding = false }) { discarding = false; onDismiss() }
    }
    if (asking && question != null) {
        ConfirmDialog(question.title, question.text, question.confirm, destructive = false, onDismiss = { asking = false }) { asking = false; save() }
    }
    failure?.let { MessageDialog("Couldn\u2019t ${saveLabel.replaceFirstChar(Char::lowercase)}", it) { failure = null } }
}

@Composable
fun FullScreenDialog(onDismiss: () -> Unit, closesOnBack: Boolean = true, content: @Composable () -> Unit) {
    Dialog(onDismiss, DialogProperties(dismissOnBackPress = closesOnBack, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        // It's a window of its own, so it has to say that the clock and battery sit on a light page.
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).run { isAppearanceLightStatusBars = isLight; isAppearanceLightNavigationBars = isLight }
        }
        content()
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String? = null,
    confirm: String,
    dismiss: String = "Cancel",
    destructive: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismiss,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = {
            TextButton(onConfirm) { Text(confirm, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        },
        dismissButton = { TextButton(onDismiss) { Text(dismiss) } },
    )
}

@Composable
fun MessageDialog(title: String, text: String, onDismiss: () -> Unit) {
    AlertDialog(onDismiss, title = { Text(title) }, text = { Text(text) }, confirmButton = { TextButton(onDismiss) { Text("OK") } })
}
