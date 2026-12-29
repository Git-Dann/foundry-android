package uk.co.gitwork.foundry.work.todos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.mywork.MyWorkDraft
import uk.co.gitwork.foundry.mywork.MyWorkList
import uk.co.gitwork.foundry.mywork.MyWorkPlace
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.MessageDialog

/**
 * One line and it's added, on top of the keyboard, as Google Tasks does it. A day, a time or a
 * "#list" in the line is understood and shown underneath. [day] is the calendar's chosen day.
 * [onAdd] says what went wrong, or null; it stays open until the to-do is saved, so the line is never lost.
 */
@Composable
fun QuickAddSheet(
    place: MyWorkPlace?, day: String?, lists: List<MyWorkList>,
    onDismiss: () -> Unit, onDetails: (MyWorkDraft) -> Unit, onAdd: suspend (MyWorkDraft) -> String?,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    // The sheet asks before a line that was typed goes.
    FoundrySheet(onDismiss, edited = text.isNotBlank(), sending = saving) { close ->
        val focus = remember { FocusRequester() }
        val draft = draft(text, place, lists, day)
        val fits = text.isNotBlank() && draft.title.length <= 500
        val scope = rememberCoroutineScope()
        var failure by remember { mutableStateOf<String?>(null) }
        val add: () -> Unit = {
            if (fits && !saving) {
                saving = true
                scope.launch {
                    failure = try { onAdd(draft) } finally { saving = false }
                    if (failure == null) close()
                }
            }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }

        TextField(
            text, { text = it.replace("\n", " ") }, Modifier.fillMaxWidth().padding(horizontal = 8.dp).focusRequester(focus),
            textStyle = MaterialTheme.typography.titleLarge, placeholder = { Text("New to-do", style = MaterialTheme.typography.titleLarge) },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        val summary = whenAndWhere(draft.dueDate, draft.dueTime, null, lists.firstOrNull { it.id == draft.listId }?.name)
        Text(
            summary.ifEmpty { "Try \u201CCall Harry Fri 3pm\u201D" }, Modifier.padding(horizontal = 24.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = if (summary.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        )
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp, top = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            TextButton({ onDetails(if (text.isBlank()) draft.copy(title = "") else draft); close() }, enabled = !saving) { Text("Add details") }
            Button(add, enabled = fits && !saving) { if (saving) LoadingIndicator(Modifier.size(24.dp)) else Text("Save") }
        }
        failure?.let { MessageDialog("Couldn\u2019t save", it) { failure = null } }
    }
}
