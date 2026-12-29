package uk.co.gitwork.foundry.work.tasks

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.TaskMentions
import uk.co.gitwork.foundry.core.model.TaskUserRef
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.work.kept

/** Where the team talks about a task. "@" offers the people who can be mentioned. */
@Composable
fun CommentBar(model: TaskModel, onSent: () -> Unit = {}) {
    val app = LocalApp.current
    val api = app.api
    val scope = rememberCoroutineScope()
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(app.drafts["task:${model.id}"].orEmpty().let { TextFieldValue(it, TextRange(it.length)) }) }
    LaunchedEffect(text.text) { if (text.text.isBlank()) app.drafts -= "task:${model.id}" else app.drafts["task:${model.id}"] = text.text }
    var mentioned by rememberSaveable(stateSaver = kept<List<TaskUserRef>>()) { mutableStateOf(emptyList()) }
    var sending by remember { mutableStateOf(false) }
    val offered = model.mentionable(text.text)
    val canSend = text.text.isNotBlank() && !sending

    Surface(color = FoundryTheme.page) {
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
            AnimatedVisibility(offered.isNotEmpty()) {
                Column(Modifier.padding(top = 8.dp)) {
                    offered.forEachIndexed { index, person ->
                        GroupRow(person.name, position = RowPosition(index, offered.size), leading = { Avatar(person.name, api.absoluteUrl(person.avatarUrl), size = 32.dp) }) {
                            val done = TaskMentions.completing(text.text, person.name)
                            text = TextFieldValue(done, TextRange(done.length))
                            if (person !in mentioned) mentioned = mentioned + person
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
                TextField(
                    text, { text = it }, Modifier.weight(1f), maxLines = 5, shape = RoundedCornerShape(28.dp),
                    placeholder = { Text(if (LocalDensity.current.fontScale < 1.5f) "Add a comment, @ to mention" else "Add a comment", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = FoundryTheme.card, unfocusedContainerColor = FoundryTheme.card,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                AnimatedVisibility(text.text.isNotBlank()) {
                    FilledIconButton(
                        {
                            sending = true
                            scope.launch {
                                if (model.comment(text.text, mentioned)) { text = TextFieldValue(); mentioned = emptyList(); onSent() }
                                sending = false
                            }
                        },
                        Modifier.padding(bottom = 4.dp), enabled = canSend,
                    ) { Icon(Icons.AutoMirrored.Rounded.Send, "Send") }
                }
            }
        }
    }
}
