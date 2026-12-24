package uk.co.gitwork.foundry.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Where a row sits in its group: the group's ends are rounder, as Android's own Settings draws them. */
@Immutable
data class RowPosition(val index: Int, val count: Int) {
    val shapes: ListItemShapes @Composable get() = ListItemDefaults.segmentedShapes(index, count)

    companion object { val Only = RowPosition(0, 1) }
}

/** The side margin of everything on a page. */
val PageMargin = 16.dp

/**
 * One row of a group. [supporting] is one quiet line; [leading] a face, a logo or an icon that tells
 * this row from the next; [trailing] a value or a control.
 */
@Composable
fun GroupRow(
    title: String,
    modifier: Modifier = Modifier,
    position: RowPosition = RowPosition.Only,
    supporting: String? = null,
    overline: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    titleLines: Int = 2,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) = GroupRow(
    modifier, position, supporting?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    overline?.let { { Text(it) } }, leading, trailing, enabled, onLongClick, onLongClickLabel, onClick,
) { Text(title, maxLines = titleLines, overflow = TextOverflow.Ellipsis) }

/** The same row with its own content, for the few that need more than words. */
@Composable
fun GroupRow(
    modifier: Modifier = Modifier,
    position: RowPosition = RowPosition.Only,
    supporting: (@Composable () -> Unit)? = null,
    overline: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val row = modifier
        .padding(start = PageMargin, end = PageMargin, top = if (position.index > 0) ListItemDefaults.SegmentedGap else 0.dp)
        .fillMaxWidth()
    val colours = ListItemDefaults.segmentedColors(containerColor = FoundryTheme.card, disabledContainerColor = FoundryTheme.card)
    if (onClick == null) {
        SegmentedListItem(position.shapes, row, enabled, leading, trailing, overline, supporting, colors = colours, content = content)
    } else {
        SegmentedListItem(
            onClick, position.shapes, row, enabled, leading, trailing, overline, supporting,
            colors = colours, onLongClick = onLongClick, onLongClickLabel = onLongClickLabel, content = content,
        )
    }
}

/** A run of rows drawn as one group. */
fun <T> LazyListScope.group(
    items: List<T>,
    key: ((T) -> Any)? = null,
    contentType: Any? = "row",
    row: @Composable LazyItemScope.(item: T, position: RowPosition) -> Unit,
) = items(items.size, key = key?.let { k -> { k(items[it]) } }, contentType = { contentType }) {
    row(items[it], RowPosition(it, items.size))
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = PageMargin + 4.dp, end = if (action == null) PageMargin else 4.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMediumEmphasized)
        if (action != null) TextButton(onAction) { Text(action) }
    }
}

/** A heading as its own item, with nothing under it when there's nothing to say. */
fun LazyListScope.header(title: String, key: Any = "header:$title", action: String? = null, onAction: () -> Unit = {}) =
    item(key = key, contentType = "header") { SectionHeader(title, Modifier.animateItem(), action, onAction) }

/** A quiet line under a group. */
@Composable
fun GroupNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.padding(horizontal = PageMargin + 4.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** One thing about something: what it is and what it says. With [onClick] it leads somewhere, so its label comes first. */
class Fact(val label: String, val value: String?, val colour: Color = Color.Unspecified, val onClick: (() -> Unit)? = null)

/** The facts there are, as one group: what each is, over what it says, as Google Contacts lists a person's details. */
@Composable
fun Facts(facts: List<Fact?>) {
    val shown = facts.filterNotNull().filter { it.onClick != null || !it.value.isNullOrBlank() }
    shown.forEachIndexed { index, fact ->
        val position = RowPosition(index, shown.size)
        if (fact.onClick != null) GroupRow(fact.label, position = position, supporting = fact.value, onClick = fact.onClick)
        else GroupRow(position = position, overline = { Text(fact.label) }) { Text(fact.value.orEmpty(), color = fact.colour, maxLines = 12, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
fun Facts(vararg facts: Pair<String, String?>) = Facts(facts.map { (label, value) -> Fact(label, value) })
