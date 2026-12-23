package uk.co.gitwork.foundry.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.text.Markdown
import uk.co.gitwork.foundry.core.text.inline

/**
 * Markdown as native text: wiki pages, document notes, Dispatch's answers. Selectable, with links.
 * [folds] turns a heading that asks a question into one that opens (web §184). [streaming] lets an
 * answer grow smoothly as it arrives.
 */
@Composable
fun MarkdownText(markdown: String, modifier: Modifier = Modifier, folds: Boolean = false, streaming: Boolean = false) {
    val parts = remember(markdown, folds) {
        Markdown.parse(markdown).let { if (folds) Markdown.fold(it) else it.map(Markdown.Part::Plain) }
    }
    SelectionContainer(modifier) {
        Column(
            Modifier.fillMaxWidth().then(if (streaming) Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec()) else Modifier),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            parts.forEach { part ->
                when (part) {
                    is Markdown.Part.Plain -> Block(part.block)
                    is Markdown.Part.Question -> Question(part)
                }
            }
        }
    }
}

/** One line of Markdown, for a row or a comment. */
@Composable
fun inlineMarkdown(text: String): AnnotatedString {
    val link = MaterialTheme.colorScheme.primary
    val code = MaterialTheme.colorScheme.surfaceContainerHighest
    return remember(text, link, code) {
        buildAnnotatedString {
            Markdown.inline(text).forEach { span ->
                val style = SpanStyle(
                    fontWeight = if (span.bold) FontWeight.SemiBold else null,
                    fontStyle = if (span.italic) FontStyle.Italic else null,
                    fontFamily = if (span.code) FontFamily.Monospace else null,
                    background = if (span.code) code else Color.Unspecified,
                    textDecoration = if (span.strike) TextDecoration.LineThrough else null,
                )
                val url = span.link?.takeIf { it.startsWith("http") || it.startsWith("mailto:") || it.startsWith("tel:") }
                if (url == null) withStyle(style) { append(span.text) }
                else withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(link, textDecoration = TextDecoration.Underline)))) {
                    withStyle(style) { append(span.text) }
                }
            }
        }
    }
}

@Composable
private fun Block(block: Markdown.Block) {
    val type = MaterialTheme.typography
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    when (block) {
        is Markdown.Block.Heading -> Text(
            inlineMarkdown(block.text),
            Modifier.padding(top = 8.dp).semantics { heading() },
            style = when (block.level) { 1 -> type.titleLargeEmphasized; 2 -> type.titleMediumEmphasized; else -> type.titleSmallEmphasized },
        )
        is Markdown.Block.Paragraph -> Text(inlineMarkdown(block.text), style = type.bodyLarge)
        is Markdown.Block.Items -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            block.items.forEach { item ->
                Row(Modifier.padding(start = (item.depth * 20).dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val checked = item.checked
                    if (checked == null) Text(item.number?.let { "$it." } ?: "•", Modifier.widthIn(min = 16.dp), color = quiet, style = type.bodyLarge)
                    else Icon(
                        if (checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                        if (checked) "Done" else "Not done", Modifier.size(24.dp),
                        tint = if (checked) MaterialTheme.colorScheme.primary else quiet,
                    )
                    Text(inlineMarkdown(item.text), Modifier.weight(1f), style = type.bodyLarge)
                }
            }
        }
        is Markdown.Block.Code -> Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(
                block.text, Modifier.horizontalScroll(rememberScrollState()).padding(16.dp),
                style = type.bodyMedium, fontFamily = FontFamily.Monospace, softWrap = false,
            )
        }
        is Markdown.Block.Quote -> Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            Text(inlineMarkdown(block.text), color = quiet, style = type.bodyLarge)
        }
        Markdown.Block.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
        is Markdown.Block.Table -> Table(block)
    }
}

/** Material has no data table for Compose, so this is one: columns scroll sideways, text wraps. */
@Composable
private fun Table(table: Markdown.Block.Table) = Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
    Column(Modifier.horizontalScroll(rememberScrollState()).width(IntrinsicSize.Max)) {
        TableRow(table.header, isHeader = true)
        table.rows.forEach { row -> HorizontalDivider(); TableRow(row, isHeader = false) }
    }
}

@Composable
private fun TableRow(cells: List<String>, isHeader: Boolean) = Row {
    cells.forEach { cell ->
        Text(
            inlineMarkdown(cell), Modifier.width(160.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            style = if (isHeader) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Question(question: Markdown.Part.Question) {
    var open by rememberSaveable(question.text) { mutableStateOf(false) }
    val motion = MaterialTheme.motionScheme
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .clickable(role = Role.Button) { open = !open }
                    .semantics { stateDescription = if (open) "Open" else "Closed" }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(inlineMarkdown(question.text), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Rounded.ExpandMore, null, Modifier.rotate(if (open) 180f else 0f))
            }
            AnimatedVisibility(open, enter = expandVertically(motion.defaultSpatialSpec()), exit = shrinkVertically(motion.defaultSpatialSpec())) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    question.answer.forEach { Block(it) }
                }
            }
        }
    }
}
