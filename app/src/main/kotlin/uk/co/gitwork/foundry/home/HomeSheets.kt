package uk.co.gitwork.foundry.home

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.MutableState
import uk.co.gitwork.foundry.core.model.BackstageApi
import uk.co.gitwork.foundry.backstage.ReceiptImage
import uk.co.gitwork.foundry.ui.SectionHeader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ExpenseClaim
import uk.co.gitwork.foundry.core.model.LeaveRequest
import uk.co.gitwork.foundry.core.model.NeedsYouAction
import uk.co.gitwork.foundry.core.model.NeedsYouHold
import uk.co.gitwork.foundry.core.model.NeedsYouItem
import uk.co.gitwork.foundry.core.model.NeedsYouUpdate
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.monitors.MonitorsModel
import uk.co.gitwork.foundry.monitors.title
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.Facts
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SheetButtons
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow

/** What a row on Home opens. */
sealed interface HomeSheet {
    data class Item(val item: NeedsYouItem) : HomeSheet
    data class Leave(val request: LeaveRequest) : HomeSheet
    data class Expense(val claim: ExpenseClaim) : HomeSheet
    data object Standup : HomeSheet
}

@Composable
fun HomeSheetContent(sheet: HomeSheet, model: HomeModel, onDismiss: () -> Unit) {
    when (sheet) {
        is HomeSheet.Item -> NeedsYouSheet(sheet.item, model, onDismiss)
        is HomeSheet.Leave -> LeaveSheet(sheet.request, model, onDismiss)
        is HomeSheet.Expense -> ExpenseSheet(sheet.claim, model, onDismiss)
        HomeSheet.Standup -> model.myDay.valueOrNull?.let { StandupForm(it, model, onDismiss) }
    }
}

private val statuses = listOf("investigating", "identified", "monitoring", "resolved")

/** The item in full: why it's here, what you can do about it and the way to it. */
@Composable
private fun NeedsYouSheet(item: NeedsYouItem, model: HomeModel, onDismiss: () -> Unit) {
    val message = rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    FoundrySheet(onDismiss, item.title, edited = message.value.isNotBlank(), sending = sending) { close -> NeedsYouDetails(item, model, message, sending, { sending = it }, close) }
}

@Composable
private fun NeedsYouDetails(item: NeedsYouItem, model: HomeModel, words: MutableState<String>, sending: Boolean, onSending: (Boolean) -> Unit, close: () -> Unit) {
    var message by words
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val post = item.actions.firstOrNull { it is NeedsYouAction.PostUpdate }
    val quick = item.actions.filter { it.runsInOneTap }
    var status by remember { mutableStateOf(statuses.first()) }
    var isPublic by remember { mutableStateOf(false) }
    var snoozing by remember { mutableStateOf(false) }
    // Taking an incident on comes first; the words for an update are asked for only when you choose to post one.
    var posting by remember { mutableStateOf(post != null && quick.isEmpty()) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(Modifier.padding(horizontal = PageMargin + 8.dp).padding(bottom = 16.dp)) {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Text(listOfNotNull(item.sourceName, item.clientName, item.since?.let { Dates.ago(it) }).joinToString(" \u00B7 "), color = quiet, style = MaterialTheme.typography.bodyMedium)
        if (item.detail.isNotEmpty()) Text(item.detail, Modifier.padding(top = 12.dp))
        if (item.why.isNotEmpty()) Text(item.why, Modifier.padding(top = 8.dp), color = quiet)
    }
    if (item.source == "monitors") MonitorCheck(item, model)
    if (posting && post != null) {
        ChoiceRow("Status", status, statuses, { it.replaceFirstChar(Char::uppercase) }, RowPosition(0, 2)) { status = it }
        SwitchRow("Show on the status page", isPublic, RowPosition(1, 2)) { isPublic = it }
        TextFieldRow("What\u2019s happening", message, { message = it }, singleLine = false, minLines = 2)
        failure?.let { GroupNote(it) }
        SheetButtons("Post update", {
            onSending(true)
            // Closes once it's posted. Until then the words stay, so a failure loses nothing.
            scope.launch {
                failure = model.post(post, item, NeedsYouUpdate(status, message.trim(), isPublic))?.message
                onSending(false)
                if (failure == null) close()
            }
        }, enabled = message.isNotBlank() && !sending)
    } else if (quick.isNotEmpty()) {
        val other = quick.getOrNull(1) ?: post
        SheetButtons(quick[0].title, { model.run(quick[0], item); close() }, other?.title, secondaryIsDestructive = other?.isDismissal == true) {
            if (other == null || other == post) posting = true else { model.run(other, item); close() }
        }
    }

    class Way(val title: String, val icon: ImageVector?, val run: () -> Unit)
    val route = item.nativeRoute
    val ways = buildList {
        if (route != null) add(Way(item.action, null) { close(); navigator.open(route, context) })
        else add(Way("${item.action} on the web", Icons.AutoMirrored.Rounded.OpenInNew) { openWeb(context, item.href) })
        if (item.canHold && item.isOpen) add(Way("Snooze", Icons.Rounded.Snooze) { snoozing = true })
        if (item.canHold && !item.isOpen) add(Way("Bring back", Icons.AutoMirrored.Rounded.Undo) { model.hold(item, NeedsYouHold.Clear); close() })
        if (item.canDismiss && item.isOpen) add(Way("Dismiss", Icons.Rounded.Close) { model.dismiss(item); close() })
    }
    Column(Modifier.padding(top = 20.dp)) {
        ways.forEachIndexed { index, way ->
            Box {
                GroupRow(way.title, position = RowPosition(index, ways.size), trailing = way.icon?.let { { Icon(it, null) } }, onClick = way.run)
                if (way.title == "Snooze") SnoozeMenu(snoozing, { snoozing = false }) { model.hold(item, it); close() }
            }
        }
    }
}

/**
 * What a monitor's alarm rests on: the address it checks, what it answered and when, with a way to
 * look again. An alarm about a development address is worth telling apart from one about the live service.
 */
@Composable
private fun MonitorCheck(item: NeedsYouItem, model: HomeModel) {
    val monitors = sessionModel { MonitorsModel(it.api) }
    val scope = rememberCoroutineScope()
    var isChecking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { monitors.refresh() }
    fun check() = scope.launch {
        isChecking = true
        monitors.error = null
        try { monitors.checkNow(); model.refresh() } finally { isChecking = false }
    }
    val monitor = monitors.state.valueOrNull?.clients?.flatMap { it.monitors }?.firstOrNull { it.id == item.id.removePrefix("monitors:") }
    if (monitor != null) {
        Facts(
            "Checks" to monitor.target, "Now" to listOfNotNull(monitor.state.title, monitor.statusCode?.toString() ?: monitor.error).joinToString(", "),
            "Last checked" to monitor.checkedAt?.let { Dates.ago(it) },
        )
    }
    GroupRow(
        "Check again", Modifier.padding(top = 8.dp), trailing = if (isChecking) ({ LoadingIndicator(Modifier.size(24.dp)) }) else null,
        onClick = if (isChecking) null else ({ check() }),
    )
    if (monitor?.checksTestAddress == true) GroupNote("This is a development address, so the live site may be fine. Point the monitor at the live address in Monitors.")
    monitors.error?.let { GroupNote(it.message) }
}

@Composable
private fun LeaveSheet(request: LeaveRequest, model: HomeModel, onDismiss: () -> Unit) = FoundrySheet(onDismiss, "${request.user.name}\u2019s leave") { close ->
    Facts("Type" to request.typeLabel, "Dates" to Dates.range(request.startDate.localDay(), request.endDate.localDay()), "Working days" to request.length, "Reason" to request.reason)
    var asking by remember { mutableStateOf(false) }
    SheetButtons("Approve", { model.decide(request, true); close() }, "Decline", secondaryIsDestructive = true) { asking = true }
    if (asking) ConfirmDialog("Decline ${request.user.name}\u2019s leave?", confirm = "Decline", onDismiss = { asking = false }) { asking = false; model.decide(request, false); close() }
}

@Composable
private fun ExpenseSheet(claim: ExpenseClaim, model: HomeModel, onDismiss: () -> Unit) = FoundrySheet(onDismiss, claim.title) { close ->
    Facts(
        "Amount" to money(claim.amount, claim.currency), "Claimed by" to claim.user.name, "Date" to Dates.short(claim.occurredOn.localDay()),
        "Category" to claim.category.lowercase().replaceFirstChar(Char::uppercase), "Receipt" to "None".takeIf { !claim.hasReceipt }, "Notes" to claim.notes,
    )
    // Nobody should say yes to money without seeing what it was for.
    if (claim.hasReceipt) { SectionHeader("Receipt"); ReceiptImage(BackstageApi.receiptPath(claim.id)) }
    var asking by remember { mutableStateOf(false) }
    SheetButtons("Approve", { model.review(claim, true); close() }, "Reject", secondaryIsDestructive = true) { asking = true }
    if (asking) ConfirmDialog("Reject this expense?", confirm = "Reject", onDismiss = { asking = false }) { asking = false; model.review(claim, false); close() }
}
