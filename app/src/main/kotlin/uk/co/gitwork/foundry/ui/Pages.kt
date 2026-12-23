package uk.co.gitwork.foundry.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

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
    Scaffold(
        modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                subtitle = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                navigationIcon = { BackButton(onBack) },
                actions = actions,
                colors = pageBarColours(),
                scrollBehavior = scroll,
            )
        },
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        containerColor = FoundryTheme.page,
    ) { content(it) }
}

/** A bar the colour of its page, a shade deeper once something is under it. */
@Composable
fun pageBarColours() = TopAppBarDefaults.topAppBarColors(
    containerColor = FoundryTheme.page, scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
)

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
}

/** A short job or a few choices, from the bottom. It opens as tall as its content. */
@Composable
fun FoundrySheet(onDismiss: () -> Unit, title: String? = null, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val state = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(onDismiss, sheetState = state) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            if (title != null) {
                Text(title, Modifier.padding(horizontal = PageMargin + 8.dp).padding(bottom = 12.dp), style = MaterialTheme.typography.titleLargeEmphasized)
            }
            content(close)
        }
    }
}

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
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var discarding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val close = { if (edited && !saving) discarding = true else if (!saving) onDismiss() }

    FullScreenDialog(close) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = pageBarColours(),
                    navigationIcon = { IconButton(close) { Icon(Icons.Rounded.Close, "Close") } },
                    actions = {
                        actions()
                        Button(
                            onClick = {
                                saving = true
                                scope.launch {
                                    failure = try { onSave() } finally { saving = false }
                                    if (failure == null) onDismiss()
                                }
                            },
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
    failure?.let { MessageDialog("Couldn\u2019t save", it) { failure = null } }
}

@Composable
fun FullScreenDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { content() }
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
