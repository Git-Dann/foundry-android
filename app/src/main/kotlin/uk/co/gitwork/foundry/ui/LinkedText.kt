package uk.co.gitwork.foundry.ui

import android.util.Patterns
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink

private val links = Regex("https?://[^\\s<>\"]*[^\\s<>\".,;:!?)\\]']")

/** What someone typed, with its web and email addresses made tappable. */
@Composable
fun linkedText(text: String): AnnotatedString {
    val style = TextLinkStyles(SpanStyle(MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val found = links.findAll(text).map { it.range to it.value }.toList()
    val emails = Regex(Patterns.EMAIL_ADDRESS.pattern()).findAll(text).map { it.range to "mailto:${it.value}" }
        .filter { (range, _) -> found.none { range.first in it.first } }
    return buildAnnotatedString {
        var at = 0
        (found + emails).sortedBy { it.first.first }.forEach { (range, address) ->
            append(text.substring(at, range.first))
            withLink(LinkAnnotation.Url(address, style)) { append(text.substring(range)) }
            at = range.last + 1
        }
        append(text.substring(at))
    }
}
