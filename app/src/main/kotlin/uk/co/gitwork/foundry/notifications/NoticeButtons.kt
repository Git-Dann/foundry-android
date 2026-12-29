package uk.co.gitwork.foundry.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.FoundryNotification
import uk.co.gitwork.foundry.core.model.NoticeAction
import uk.co.gitwork.foundry.core.model.NoticeButton
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.SheetButtons
import uk.co.gitwork.foundry.ui.TextFieldRow

/** What the notification's own buttons do, on its row in the list. They go once one has worked. */
@Composable
fun NoticeButtons(item: FoundryNotification, action: NoticeAction, onDone: () -> Unit) {
    val app = LocalApp.current
    val foundry = LocalContext.current.foundry
    var sending by remember { mutableStateOf<NoticeButton?>(null) }
    var typing by rememberSaveable { mutableStateOf<NoticeButton?>(null) }
    var failure by remember { mutableStateOf<Pair<NoticeButton, String>?>(null) }

    // Leaving the page doesn't stop it: the person has already decided.
    fun run(button: NoticeButton, words: String?, after: (String?) -> Unit) {
        sending = button
        app.viewModelScope.launch {
            val error = NoticeActions.run(foundry, action, button, words)
            sending = null
            if (error == null) onDone()
            after(error?.message)
        }
    }

    FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        action.buttons.forEachIndexed { index, button ->
            val press: () -> Unit = { if (button.asks != null) typing = button else run(button, null) { why -> failure = why?.let { button to it } } }
            val label: @Composable () -> Unit = { if (sending == button) LoadingIndicator(Modifier.size(24.dp)) else Text(button.title) }
            if (index == 0) FilledTonalButton(press, enabled = sending == null) { label() } else TextButton(press, enabled = sending == null) { label() }
        }
    }
    typing?.let { button -> WordsSheet(button, item.words, sending != null, { typing = null }) { words, after -> run(button, words, after) } }
    failure?.let { (button, why) -> MessageDialog(button.failed, why) { failure = null } }
}

/** A reply, or a reason. What was typed stays until Foundry has it. */
@Composable
private fun WordsSheet(button: NoticeButton, about: String, sending: Boolean, onDismiss: () -> Unit, onSend: (String, (String?) -> Unit) -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    var failure by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    FoundrySheet(onDismiss, button.title, edited = words.isNotBlank(), sending = sending) { close ->
        LaunchedEffect(Unit) { focus.requestFocus() }
        TextFieldRow(
            button.asks.orEmpty(), words, { words = it }, Modifier.focusRequester(focus), supporting = about, singleLine = false, minLines = 3,
            keyboard = KeyboardOptions(KeyboardCapitalization.Sentences),
        )
        SheetButtons(if (button == NoticeButton.REPLY) "Send" else button.title, { onSend(words) { why -> if (why == null) close() else failure = why } }, enabled = words.isNotBlank() && !sending)
    }
    failure?.let { MessageDialog(button.failed, it) { failure = null } }
}
