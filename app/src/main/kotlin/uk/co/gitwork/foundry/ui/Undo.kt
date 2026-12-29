package uk.co.gitwork.foundry.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Says what was done, with Undo, and whether they took it. Whatever was being said makes way. A thing
 * that can't be taken back once Foundry has it waits for the answer before it's sent.
 */
suspend fun SnackbarHostState.offersUndo(said: String): Boolean {
    currentSnackbarData?.dismiss()
    // With no page there to show it (the app's been left), the answer is no rather than never.
    return withTimeoutOrNull(60_000) { showSnackbar(said, "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed } ?: false
}

private val shown = mutableStateListOf<Any>()

/** Every page has a place for these, but with two side by side only the newer one shows it. */
@Composable
fun PageSnackbar() {
    val page = remember { Any() }
    DisposableEffect(page) {
        shown += page
        onDispose { shown -= page }
    }
    if (shown.lastOrNull() === page) SnackbarHost(LocalSnackbar.current)
}
