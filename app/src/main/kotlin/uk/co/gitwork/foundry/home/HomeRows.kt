package uk.co.gitwork.foundry.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.ExpenseClaim
import uk.co.gitwork.foundry.core.model.HomeTask
import uk.co.gitwork.foundry.core.model.LeaveRequest
import uk.co.gitwork.foundry.core.model.NeedsYouHold
import uk.co.gitwork.foundry.core.model.NeedsYouItem
import uk.co.gitwork.foundry.core.model.SnoozePreset
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.dispatch.askDispatch
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.ActionRow
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.SwipeRow
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Currency
import java.util.Locale

/** Something waiting on you: what it is and who it's about. Everything else is a tap away. */
@Composable
fun NeedsYouRow(item: NeedsYouItem, model: HomeModel, position: RowPosition, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var snoozing by remember { mutableStateOf(false) }
    val primary = item.primaryAction?.takeIf { it.runsInOneTap }
    val urgent = item.severity == NeedsYouItem.Severity.CRITICAL
    Box(modifier) {
        SwipeRow(
            position,
            start = primary?.let { SwipeAction(it.title, Icons.Rounded.Check) { model.run(it, item) } },
            end = when {
                !item.canHold -> null
                item.isOpen -> SwipeAction("Snooze", Icons.Rounded.Snooze) { snoozing = true }
                else -> SwipeAction("Bring back", Icons.AutoMirrored.Rounded.Undo) { model.hold(item, NeedsYouHold.Clear) }
            },
        ) {
            GroupRow(
                Modifier, position,
                supporting = { Text(item.subtitle, color = if (urgent) FoundryTheme.severity.danger else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                onLongClick = { menu = true }, onLongClickLabel = "More actions", onClick = onOpen,
            ) { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        NeedsYouMenu(item, model, menu) { menu = false }
        SnoozeMenu(snoozing, { snoozing = false }) { model.hold(item, it) }
    }
}

/** Everything that can be done about an item: the same from its card and its row. */
@Composable
fun NeedsYouMenu(item: NeedsYouItem, model: HomeModel, open: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    var snoozing by remember { mutableStateOf(false) }
    ActionMenu(open, onDismiss, buildList {
        item.actions.filter { it.runsInOneTap }.forEach { action -> add(MenuAction(action.title, destructive = action.isDismissal) { model.run(action, item) }) }
        if (item.canHold) {
            if (item.isOpen) add(MenuAction("Snooze", Icons.Rounded.Snooze, group = 1) { snoozing = true })
            else add(MenuAction("Bring back", Icons.AutoMirrored.Rounded.Undo, group = 1) { model.hold(item, NeedsYouHold.Clear) })
        }
        if (item.canDismiss && item.isOpen) add(MenuAction("Dismiss", Icons.Rounded.Close, group = 1) { model.hold(item, NeedsYouHold.Dismiss) })
        val route = item.nativeRoute
        if (route != null) add(MenuAction(item.action, group = 2) { navigator.open(route, context) })
        else add(MenuAction("Open on the web", Icons.AutoMirrored.Rounded.OpenInNew, group = 2) { openWeb(context, item.href) })
    })
    SnoozeMenu(snoozing, { snoozing = false }) { model.hold(item, it) }
}

@Composable
fun SnoozeMenu(open: Boolean, onDismiss: () -> Unit, onHold: (NeedsYouHold) -> Unit) =
    ActionMenu(open, onDismiss, SnoozePreset.entries.map { preset -> MenuAction(preset.title) { onHold(NeedsYouHold.Snooze(preset.until(Instant.now()))) } })

/** Who it's about, else where it came from; when it comes back, if it's snoozed; and "Urgent" in words as well as colour. */
internal val NeedsYouItem.subtitle: String get() {
    val until = hold?.takeIf { it.state == NeedsYouItem.Hold.State.SNOOZED }?.until
    if (until != null) return "Snoozed until ${Dates.dayAndTime(until).replaceFirstChar(Char::lowercase)}"
    val about = clientName ?: sourceName
    return if (severity == NeedsYouItem.Severity.CRITICAL) "Urgent \u00B7 $about" else about
}

internal val NeedsYouItem.sourceName: String get() = if (source == "requests") "Client requests" else source.replaceFirstChar(Char::uppercase)

/** A client task as Google Tasks draws one: a circle to tick, and the task, which opens. */
@Composable
fun TaskRow(task: HomeTask, model: HomeModel, position: RowPosition, modifier: Modifier = Modifier) {
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    val done = model.isTicked(task)
    val overdue = task.isOverdue() && !done
    val toggle = {
        haptics.performHapticFeedback(if (done) HapticFeedbackType.ToggleOff else HapticFeedbackType.Confirm)
        model.toggle(task)
    }
    Box(modifier) {
        SwipeRow(position, start = SwipeAction(if (done) "Not done" else "Done", if (done) Icons.AutoMirrored.Rounded.Undo else Icons.Rounded.Check, run = toggle)) {
            GroupRow(
                Modifier, position,
                supporting = {
                    Text(
                        if (overdue) "Overdue \u00B7 ${task.client.name}" else task.client.name, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (overdue) FoundryTheme.severity.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                leading = { Checkbox(done, { toggle() }, Modifier.semantics { contentDescription = if (done) "Mark as not done" else "Mark as done" }) },
                onLongClick = { menu = true }, onLongClickLabel = "More actions",
                onClick = { navigator.open(TaskRoute(task.id, task.client.slug, task.title)) },
            ) {
                Text(
                    task.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
                )
            }
        }
        TaskMenu(task, model, menu) { menu = false }
    }
}

/** What else can be done with a task: the same from its card and its row. */
@Composable
fun TaskMenu(task: HomeTask, model: HomeModel, open: Boolean, onDismiss: () -> Unit) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val app = LocalApp.current
    val done = model.isTicked(task)
    ActionMenu(open, onDismiss, listOfNotNull(
        MenuAction(if (done) "Mark as not done" else "Mark as done", if (done) Icons.AutoMirrored.Rounded.Undo else Icons.Rounded.Check) { model.toggle(task) },
        MenuAction("Ask Dispatch", Icons.Rounded.Forum) { app.askDispatch(navigator, task.client.slug, task.client.name, task.id) }
            .takeIf { app.me?.canUseDispatch == true },
        MenuAction("Open on the web", Icons.AutoMirrored.Rounded.OpenInNew) { openWeb(context, task.webPath) },
    ))
}

/** Leave waiting on you: who, and how long. */
@Composable
fun LeaveRow(request: LeaveRequest, model: HomeModel, position: RowPosition, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val app = LocalApp.current
    DecisionRow(
        position, modifier, "Decline ${request.user.name}\u2019s leave?", "Decline", { model.decide(request, true) }, { model.decide(request, false) },
    ) { onLongClick ->
        GroupRow(
            request.user.name, position = position, supporting = "${request.typeLabel} \u00B7 ${request.length}",
            leading = { Avatar(request.user.name, app.api.absoluteUrl(request.user.avatarUrl)) },
            onLongClick = onLongClick, onLongClickLabel = "More actions", onClick = onOpen,
        )
    }
}

/** An expense waiting for review: what it was for, who claimed it and how much. */
@Composable
fun ExpenseRow(claim: ExpenseClaim, model: HomeModel, position: RowPosition, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val app = LocalApp.current
    DecisionRow(
        position, modifier, "Reject this expense?", "Reject", { model.review(claim, true) }, { model.review(claim, false) },
    ) { onLongClick ->
        GroupRow(
            claim.title, position = position, supporting = claim.user.name,
            leading = { Avatar(claim.user.name, app.api.absoluteUrl(claim.user.avatarUrl)) },
            trailing = { Text(money(claim.amount, claim.currency), style = MaterialTheme.typography.bodyMedium) },
            onLongClick = onLongClick, onLongClickLabel = "More actions", onClick = onOpen,
        )
    }
}

@Composable
private fun DecisionRow(
    position: RowPosition, modifier: Modifier, question: String, refuse: String,
    onApprove: () -> Unit, onRefuse: () -> Unit, row: @Composable (onLongClick: (() -> Unit)?) -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    ActionRow(position, modifier, SwipeAction("Approve", Icons.Rounded.Check, run = onApprove), SwipeAction(refuse, Icons.Rounded.Close, destructive = true) { asking = true }, row = row)
    if (asking) ConfirmDialog(question, confirm = refuse, onDismiss = { asking = false }) { asking = false; onRefuse() }
}

internal val LeaveRequest.length: String get() {
    val days = if (workingDays % 1 == 0.0) "${workingDays.toInt()}" else "$workingDays"
    return "$days ${if (workingDays == 1.0) "day" else "days"}"
}

/** £64.20, or "64.2 XYZ" for a code the phone doesn't know. */
internal fun money(amount: Double, currency: String): String = try {
    NumberFormat.getCurrencyInstance(Locale.UK).also { it.currency = Currency.getInstance(currency) }.format(amount)
} catch (_: IllegalArgumentException) { "$amount $currency" }

internal fun Instant.localDay() = atZone(ZoneId.systemDefault()).toLocalDate()

/** The shape of a row that's on its way. */
@Composable
internal fun PlaceholderRow(position: RowPosition) {
    @Composable fun bar(width: Int, height: Int) =
        Box(Modifier.size(width.dp, height.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
    GroupRow(Modifier.clearAndSetSemantics {}, position, supporting = { bar(96, 10) }) { bar(200, 14) }
}
