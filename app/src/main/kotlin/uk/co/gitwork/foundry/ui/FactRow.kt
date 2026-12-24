package uk.co.gitwork.foundry.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** One thing about something: its name on the left and its value on the right, or underneath when the text is large. */
class Fact(val label: String, val value: String?, val colour: Color = Color.Unspecified, val onClick: (() -> Unit)? = null)

@Composable
fun FactRow(fact: Fact, position: RowPosition) {
    val value: (@Composable () -> Unit)? = fact.value?.let {
        { Text(it, Modifier.widthIn(max = 220.dp), fact.colour.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant }, textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium) }
    }
    val under = LocalDensity.current.fontScale > 1.3f
    GroupRow(
        position = position,
        supporting = if (under && fact.value != null) { { Text(fact.value, color = fact.colour) } } else null,
        trailing = value.takeUnless { under },
        onClick = fact.onClick,
    ) { Text(fact.label) }
}

/** The facts there are, drawn as one group. */
@Composable
fun Facts(facts: List<Fact?>) {
    val shown = facts.filterNotNull()
    shown.forEachIndexed { index, fact -> FactRow(fact, RowPosition(index, shown.size)) }
}
