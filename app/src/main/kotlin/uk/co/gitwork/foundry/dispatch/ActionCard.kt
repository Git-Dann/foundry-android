package uk.co.gitwork.foundry.dispatch

import androidx.compose.material3.ripple
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.DispatchActionPreview
import uk.co.gitwork.foundry.core.model.DispatchActionPreview.Style
import uk.co.gitwork.foundry.core.model.DispatchActionPreview.Warning
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.PageMargin

/**
 * A change Dispatch proposes, cut to what you decide on: the thing itself, whether the client sees
 * it, and two buttons. Everything else is in the form the main button opens, already filled in.
 */
@Composable
internal fun ActionCard(turn: Turn.Action, chat: DispatchChat) {
    val preview = remember(turn.card) { DispatchActionPreview.of(turn.card) }
    val state = turn.state
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    Haptics(state)

    Box(Modifier.fillMaxWidth().padding(horizontal = PageMargin)) {
        Surface(
            Modifier.fillMaxWidth().alpha(if ((state as? ActionState.Decided)?.status == "cancelled") 0.6f else 1f)
                .clip(MaterialTheme.shapes.extraLarge)
                .combinedClickable(null, if (preview.isEditable && state == ActionState.Pending) ripple() else null, onLongClickLabel = "More", onLongClick = { menu = true }) {
                    if (preview.isEditable && state == ActionState.Pending) reviewing = true
                },
            MaterialTheme.shapes.extraLarge, FoundryTheme.card,
        ) {
            Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
                Header(preview)
                Content(preview)
                if (preview.isDestructive) {
                    Text("This can\u2019t be undone", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                AnimatedContent(state as? ActionState.Decided, contentKey = { it != null }) { decided ->
                    if (decided == null) {
                        Buttons(
                            preview, working = state == ActionState.Working, onCancel = { chat.settle(turn.card, confirm = false) },
                            onConfirm = { if (preview.isEditable) reviewing = true else chat.settle(turn.card, confirm = true) },
                        )
                    } else Outcome(decided, preview)
                }
            }
        }
        val waiting = state == ActionState.Pending
        ActionMenu(menu, { menu = false }, listOfNotNull(
            MenuAction("Review\u2026", Icons.Rounded.Tune) { reviewing = true }.takeIf { waiting && preview.isEditable },
            MenuAction("Change this\u2026", Icons.Rounded.Edit) { chat.revise(turn.card) }.takeIf { waiting },
            MenuAction("Copy", Icons.Rounded.ContentCopy) { scope.launch { clipboard.put(preview.summary) } },
        ))
    }
    if (reviewing) ReviewForm(preview, onDismiss = { reviewing = false }) { edits -> chat.decide(turn.card, confirm = true, edits) }
}

/** What kind of change it is, and whether the client sees it. */
@Composable
private fun Header(preview: DispatchActionPreview) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Text(preview.kind, Modifier.weight(1f, fill = false), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
    if (Warning.CLIENT_VISIBLE in preview.warnings) {
        Row(
            Modifier.semantics(mergeDescendants = true) { contentDescription = "Public: your client will see this" },
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Visibility, null, Modifier.size(18.dp), FoundryTheme.severity.warning)
            Text("Public", color = FoundryTheme.severity.warning, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun Content(preview: DispatchActionPreview) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val only = preview.items.singleOrNull().takeIf { preview.style == Style.CREATE }
    Text(only?.title ?: preview.title, style = MaterialTheme.typography.titleLarge)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodyMedium
    when {
        only != null -> {}
        preview.style == Style.CREATE -> {
            preview.items.take(3).forEach { Text("\u2022  ${it.title}", color = quiet, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (preview.items.size > 3) Text("and ${preview.items.size - 3} more", color = quiet, style = small)
        }
        preview.message != null -> Text(preview.message.orEmpty(), color = quiet, style = small, maxLines = 3, overflow = TextOverflow.Ellipsis)
        else -> preview.changes?.let { Text(it, color = quiet, style = small) }
    }
}

/** Side by side, or one under the other when the words are too big for that. */
@Composable
private fun Buttons(preview: DispatchActionPreview, working: Boolean, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val cancel = @Composable { modifier: Modifier ->
        FilledTonalButton(onCancel, modifier.heightIn(min = 48.dp), enabled = !working) { Text("Cancel") }
    }
    val confirm = @Composable { modifier: Modifier ->
        Button(
            onConfirm, modifier.heightIn(min = 48.dp), enabled = !working,
            colors = if (preview.isDestructive) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
        ) { if (working) LoadingIndicator(Modifier.size(24.dp)) else Text(preview.confirmTitle) }
    }
    if (LocalDensity.current.fontScale > 1.3f) {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
            confirm(Modifier.fillMaxWidth())
            cancel(Modifier.fillMaxWidth())
        }
    } else Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
        cancel(Modifier.weight(1f))
        confirm(Modifier.weight(1f))
    }
}

/** What became of it, where the buttons were. */
@Composable
private fun Outcome(decided: ActionState.Decided, preview: DispatchActionPreview) {
    val (icon, colour) = when (decided.status) {
        "done" -> Icons.Rounded.CheckCircle to FoundryTheme.severity.success
        "cancelled" -> null to MaterialTheme.colorScheme.onSurfaceVariant
        else -> Icons.Rounded.Error to MaterialTheme.colorScheme.error
    }
    Row(Modifier.heightIn(min = 32.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), colour)
        Text(decided.message.ifEmpty { preview.outcome(decided.status) }, color = colour, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun Haptics(state: ActionState) {
    val haptics = LocalHapticFeedback.current
    var before by remember { mutableStateOf(state) }
    LaunchedEffect(state) {
        if (state != before && state is ActionState.Decided) when (state.status) {
            "done" -> haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            "failed" -> haptics.performHapticFeedback(HapticFeedbackType.Reject)
        }
        before = state
    }
}

private fun DispatchActionPreview.outcome(status: String): String = when (status) {
    "done" -> when {
        style != Style.CREATE -> "Done"
        items.size == 1 -> "Task created"
        else -> "Tasks created"
    }
    "cancelled" -> "Cancelled"
    else -> "That didn\u2019t work"
}

/** "Changes status and due date": what it touches. The values are in the form. */
internal val DispatchActionPreview.changes: String? get() {
    val names = fields.map { it.label.lowercase() }.filter { it.isNotEmpty() }
    if (names.isEmpty()) return fields.joinToString("\n") { it.value }.ifEmpty { null }
    return "Changes " + if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " and " + names.last()
}

internal val DispatchActionPreview.summary: String get() = buildList {
    add(title)
    items.forEach { add(listOfNotNull(it.title, it.owner, it.due, it.estimate).joinToString(" \u00B7 ")) }
    fields.forEach { add(if (it.label.isEmpty()) it.value else "${it.label}: ${it.value}") }
    message?.let(::add)
}.joinToString("\n")
