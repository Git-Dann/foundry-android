package uk.co.gitwork.foundry.dispatch

import android.content.ClipData
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.DispatchCitation
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.shareText

internal suspend fun Clipboard.put(text: String) = setClipEntry(ClipEntry(ClipData.newPlainText(null, text)))

/** One thing said in the chat, by either side. */
@Composable
internal fun TurnView(turn: Turn, chat: DispatchChat, modifier: Modifier) = Box(modifier.fillMaxWidth()) {
    when (turn) {
        is Turn.Question -> Question(turn.text)
        is Turn.Answer -> Answer(turn)
        is Turn.Action -> ActionCard(turn, chat)
        is Turn.Notice -> Text(
            turn.text, Modifier.padding(horizontal = PageMargin + 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** What the person asked, in a bubble of their own. */
@Composable
internal fun Question(text: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(start = 56.dp, end = PageMargin), Alignment.CenterEnd) {
        Surface(
            Modifier.clip(MaterialTheme.shapes.extraLarge).combinedClickable(null, null, onLongClickLabel = "More", onLongClick = { menu = true }, onClick = {}),
            MaterialTheme.shapes.extraLarge, MaterialTheme.colorScheme.secondaryContainer,
        ) { Text(text, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) }
        ActionMenu(menu, { menu = false }, listOf(MenuAction("Copy", Icons.Rounded.ContentCopy) { scope.launch { clipboard.put(text) } }))
    }
}

/** The answer is plain text on the page, with where it came from and what you can do with it under it. */
@Composable
private fun Answer(answer: Turn.Answer) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    // Dispatch links to Foundry by path. In full, a link also works once it's been copied or shared.
    val site = LocalApp.current.api.absoluteUrl("/")?.trimEnd('/').orEmpty()
    val text = remember(answer.text, site) { answer.text.replace("](/", "]($site/") }
    SelectionContainer(Modifier.padding(horizontal = PageMargin + 4.dp)) { MarkdownText(text, streaming = !answer.finished) }
    if (answer.sources.isNotEmpty()) Sources(answer.sources)
    AnimatedVisibility(answer.finished && text.isNotEmpty()) { AnswerActions(text) }
}

@Composable
internal fun AnswerActions(text: String) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }
    Row(Modifier.padding(horizontal = 8.dp)) {
        IconButton({ scope.launch { clipboard.put(text); copied = true } }) {
            AnimatedContent(copied) {
                Icon(if (it) Icons.Rounded.Check else Icons.Rounded.ContentCopy, if (it) "Copied" else "Copy", Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton({ shareText(context, text) }) { Icon(Icons.Rounded.Share, "Share", Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** What the answer was read from. An icon only when the sources are of different kinds. */
@Composable
private fun Sources(sources: List<DispatchCitation>) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val mixed = sources.distinctBy { icon(it.kind) }.size > 1
    LazyRow(contentPadding = PaddingValues(horizontal = PageMargin + 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(sources.distinctBy { it.kind to it.id }, key = { "${it.kind} ${it.id}" }) { source ->
            AssistChip(
                onClick = { source.href?.let { openFromChat(it, navigator, context) } },
                label = { Text(source.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                enabled = source.href != null,
                leadingIcon = if (mixed) { { Icon(icon(source.kind), null, Modifier.size(AssistChipDefaults.IconSize)) } } else null,
                colors = AssistChipDefaults.assistChipColors(
                    leadingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant, disabledLeadingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

private fun icon(kind: String): ImageVector = when (kind) {
    "task" -> Icons.Rounded.TaskAlt
    "meeting" -> Icons.Rounded.Groups
    "wiki", "page" -> Icons.AutoMirrored.Rounded.MenuBook
    "document" -> Icons.AutoMirrored.Rounded.Article
    "drive", "file" -> Icons.Rounded.Folder
    "slack" -> Icons.Rounded.Tag
    "release" -> Icons.Rounded.NewReleases
    "code" -> Icons.Rounded.Code
    "design" -> Icons.Rounded.Palette
    "mail" -> Icons.Rounded.Mail
    else -> Icons.Rounded.Link
}
