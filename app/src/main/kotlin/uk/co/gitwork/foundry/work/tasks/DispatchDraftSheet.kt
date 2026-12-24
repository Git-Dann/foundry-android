package uk.co.gitwork.foundry.work.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.DispatchDraft
import uk.co.gitwork.foundry.core.model.DispatchDraftApi
import uk.co.gitwork.foundry.core.model.DispatchDraftRequest
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.MarkdownText

/** Offered while a field is short enough to be worth it. */
@Composable
fun DispatchDraftButton(written: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if (written.trim().length >= 240) return
    TextButton(onClick, modifier, contentPadding = ButtonDefaults.TextButtonWithIconContentPadding) {
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(ButtonDefaults.IconSize))
        Text(if (written.isBlank()) "Draft with Dispatch" else "Improve with Dispatch", Modifier.padding(start = ButtonDefaults.IconSpacing))
    }
}

/**
 * Dispatch's draft of one field of a CLIENT task, to read before using. It writes only when asked and
 * saves nothing. Never offer this for a to-do: those are private and no AI reads them.
 */
@Composable
fun DispatchDraftSheet(request: DispatchDraftRequest, onDismiss: () -> Unit, onUse: (String) -> Unit) = FoundrySheet(onDismiss, "Dispatch\u2019s draft") { close ->
    val api = LocalApp.current.api
    var state by remember { mutableStateOf<Loadable<DispatchDraft>>(Loadable.Loading) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        state = Loadable.Loading
        state = try { Loadable.Ready(api.send(DispatchDraftApi.write(request))) } catch (error: ApiError) { Loadable.Failed(error) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(16.dp)) {
        when (val now = state) {
            Loadable.Loading -> Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                LoadingIndicator(Modifier.size(56.dp))
                Text("Reading the task and the client\u2019s project\u2026", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is Loadable.Failed -> Refused(now.error.message) { tries++ }
            is Loadable.Ready -> {
                val text = now.value.text
                if (text == null) Refused(now.value.reason ?: "There wasn\u2019t enough to go on.") { tries++ } else {
                    Box(Modifier.fillMaxWidth().background(FoundryTheme.card, RoundedCornerShape(16.dp)).padding(16.dp)) { MarkdownText(text) }
                    val sources = now.value.sources.orEmpty()
                    if (sources.isNotEmpty()) {
                        Text(
                            "From " + sources.joinToString(" \u00B7 ") { it.label }, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
                        TextButton({ tries++ }) { Text("Try again") }
                        TextButton(close) { Text("Discard") }
                        Button({ onUse(text); close() }) { Text("Use draft") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Refused(why: String, onRetry: () -> Unit) {
    Text(why, style = MaterialTheme.typography.bodyLarge)
    TextButton(onRetry) { Text("Try again") }
}
