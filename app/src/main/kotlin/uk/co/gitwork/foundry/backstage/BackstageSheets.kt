package uk.co.gitwork.foundry.backstage

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import uk.co.gitwork.foundry.core.model.BackstageAbsence
import uk.co.gitwork.foundry.core.model.BackstageDecider
import uk.co.gitwork.foundry.core.model.BackstageExpense
import uk.co.gitwork.foundry.core.model.BackstageLeave
import uk.co.gitwork.foundry.core.model.BackstageMember
import uk.co.gitwork.foundry.core.model.ExpenseStatus
import uk.co.gitwork.foundry.core.model.LeaveStatus
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.home.money
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.Facts
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Pictures
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SheetButtons
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import java.time.LocalDate

/** What a row opens. Each holds an id, so an open sheet shows a change made from it. */
@Serializable
sealed interface BackstageSheet {
    @Serializable data object RequestLeave : BackstageSheet
    @Serializable data object AddExpense : BackstageSheet
    @Serializable data object MarkOff : BackstageSheet
    @Serializable data class Leave(val id: String) : BackstageSheet
    @Serializable data class EditLeave(val id: String) : BackstageSheet
    @Serializable data class Decline(val id: String) : BackstageSheet
    @Serializable data class Expense(val id: String) : BackstageSheet
    @Serializable data class EditExpense(val id: String) : BackstageSheet
    @Serializable data class Reject(val id: String) : BackstageSheet
    @Serializable data class Absence(val id: String) : BackstageSheet
    @Serializable data class Balance(val member: BackstageMember) : BackstageSheet
}

/** Keeps something of Foundry's own when the phone is turned, as text. */
internal inline fun <reified T> jsonSaver(): Saver<T, String> =
    Saver(save = { value -> if (value == null) null else Json.encodeToString(value) }, restore = { Json.decodeFromString<T>(it) })

/** The sheet a page has open, still open after the phone is turned. */
@Composable
internal fun rememberSheet(): MutableState<BackstageSheet?> = rememberSaveable(stateSaver = jsonSaver<BackstageSheet?>()) { mutableStateOf(null) }

@Composable
fun BackstageSheets(sheet: BackstageSheet?, model: BackstageModel, show: (BackstageSheet?) -> Unit) {
    val close = { show(null) }
    when (sheet) {
        null -> Unit
        BackstageSheet.RequestLeave -> LeaveForm(model, null, close)
        BackstageSheet.AddExpense -> ExpenseForm(model, null, close)
        BackstageSheet.MarkOff -> MarkOffForm(model, close)
        is BackstageSheet.Leave -> model.leave(sheet.id)?.let { LeaveSheet(it, model, show) }
        is BackstageSheet.EditLeave -> model.leave(sheet.id)?.let { LeaveForm(model, it, close) }
        is BackstageSheet.Decline -> model.leave(sheet.id)?.let { request ->
            ReasonSheet("Decline ${request.user.name}\u2019s leave", "${request.type.label}, ${request.dates}", "Decline", { model.decline(request, it) }, close)
        }
        is BackstageSheet.Expense -> model.expense(sheet.id)?.let { ExpenseSheet(it, model, show) }
        is BackstageSheet.EditExpense -> model.expense(sheet.id)?.let { ExpenseForm(model, it, close) }
        is BackstageSheet.Reject -> model.expense(sheet.id)?.let { expense ->
            ReasonSheet("Reject ${expense.user.name}\u2019s expense", "${expense.title}, ${money(expense.amount, expense.currency)}", "Reject", { model.reject(expense, it) }, close)
        }
        is BackstageSheet.Absence -> model.absence(sheet.id)?.let { AbsenceSheet(it, model, close) }
        is BackstageSheet.Balance -> BalanceSheet(sheet.member, model, close)
    }
}

/** Rows of things to do at the foot of a sheet. */
@Composable
private fun Ways(vararg ways: Pair<String, () -> Unit>?) {
    val shown = ways.filterNotNull()
    if (shown.isNotEmpty()) Column(Modifier.padding(top = 20.dp)) {
        shown.forEachIndexed { index, (title, run) -> GroupRow(title, position = RowPosition(index, shown.size), onClick = run) }
    }
}

private fun decided(verb: String, by: BackstageDecider?, on: LocalDate?): String? = by?.let { "$verb by ${it.name}" + (on?.let { day -> " on ${Dates.short(day)}" } ?: "") + "." }

@Composable
private fun LeaveSheet(request: BackstageLeave, model: BackstageModel, show: (BackstageSheet?) -> Unit) {
    val isMine = request.user.id == model.userId
    val withdraws = isMine && request.status == LeaveStatus.PENDING
    FoundrySheet({ show(null) }, if (isMine) request.type.label else "${request.user.name}\u2019s leave") { close ->
        var asking by remember { mutableStateOf(false) }
        Facts(
            "Type" to request.type.label.takeIf { !isMine }, "Dates" to request.dates, "Half day" to request.halfDays,
            "Working days" to days(request.workingDays) + if (request.countsToAllowance) "" else ", not from the allowance",
            "Status" to request.status.label, "Note" to request.reason,
            (if (request.status == LeaveStatus.REJECTED) "Why it was declined" else "Approver\u2019s note") to request.rejectionNote,
        )
        decided(if (request.status == LeaveStatus.REJECTED) "Declined" else "Approved", request.approvedBy, request.approvedAt)?.let { GroupNote(it) }
        if (model.canApprove(request)) {
            if (isMine) GroupNote("As an Admin you can sign off your own.")
            SheetButtons("Approve", { model.approve(request); close() }, if (model.canDecline(request)) "Decline" else null, secondaryIsDestructive = true) { show(BackstageSheet.Decline(request.id)) }
        }
        Ways(
            if (model.canEdit(request)) "Edit" to { show(BackstageSheet.EditLeave(request.id)) } else null,
            if (model.canCancel(request)) (if (withdraws) "Withdraw request" else "Cancel leave") to { asking = true } else null,
        )
        if (asking) ConfirmDialog(
            if (withdraws) "Withdraw this request?" else "Cancel this leave?",
            if (request.status != LeaveStatus.APPROVED) null else if (request.countsToAllowance) "The days go back into ${if (isMine) "your" else "their"} allowance." else "It comes off the team calendar.",
            if (withdraws) "Withdraw" else "Cancel leave", dismiss = "Keep it", onDismiss = { asking = false },
        ) { asking = false; model.cancel(request); close() }
    }
}

private val BackstageLeave.halfDays: String? get() = when {
    startDate == endDate || (!halfDayStart && !halfDayEnd) -> null
    halfDayStart && halfDayEnd -> "First and last day"
    halfDayStart -> "First day"
    else -> "Last day"
}

@Composable
private fun ExpenseSheet(expense: BackstageExpense, model: BackstageModel, show: (BackstageSheet?) -> Unit) = FoundrySheet({ show(null) }, expense.title) { close ->
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val reviews = model.canReview(expense)
    val waiting = expense.status == ExpenseStatus.SUBMITTED

    Facts(
        "Amount" to money(expense.amount, expense.currency), "Claimed by" to expense.user.name.takeIf { expense.user.id != model.userId },
        "Category" to expense.category.label, "Date" to Dates.short(expense.occurredOn), "Status" to expense.status.label, "Notes" to expense.notes,
        (if (expense.status == ExpenseStatus.REJECTED) "Why it was rejected" else "Reviewer\u2019s note") to expense.reviewNote,
    )
    val verb = when (expense.status) { ExpenseStatus.REJECTED -> "Rejected"; ExpenseStatus.REIMBURSED -> "Paid"; else -> "Approved" }
    decided(verb, expense.reviewedBy, expense.reviewedAt)?.let { GroupNote(it) }
    if (expense.hasReceipt) {
        SectionHeader("Receipt")
        ReceiptImage(expense, model.receiptVersion(expense.id))
        if (expense.receiptResolved == true) GroupNote("Only a small copy is kept once an expense has been reviewed.")
    } else if (model.canEdit(expense)) {
        SectionHeader("Receipt")
        if (uploading) GroupRow("Uploading\u2026") else ReceiptPicker { uri ->
            uploading = true
            scope.launch {
                val jpeg = Pictures.jpeg(context, uri)
                problem = if (jpeg == null) "That picture couldn\u2019t be opened. Try scanning it instead." else model.attach(jpeg, expense.id)
                uploading = false
            }
        }
        GroupNote("No receipt yet. Add one before it\u2019s reviewed.")
    }

    if (reviews && waiting) SheetButtons("Approve", { model.settle(expense, ExpenseStatus.APPROVED); close() }, "Reject", secondaryIsDestructive = true) { show(BackstageSheet.Reject(expense.id)) }
    if (reviews && expense.status == ExpenseStatus.APPROVED) SheetButtons("Mark as paid", { model.settle(expense, ExpenseStatus.REIMBURSED); close() })
    Ways(
        if (reviews && waiting) "It\u2019s already been paid back" to { model.settle(expense, ExpenseStatus.REIMBURSED); close() } else null,
        if (model.canEdit(expense)) "Edit" to { show(BackstageSheet.EditExpense(expense.id)) } else null,
        if (model.canEdit(expense)) "Delete expense" to { deleting = true } else null,
    )
    if (deleting) ConfirmDialog("Delete this expense?", "It hasn\u2019t been reviewed yet, so it can still be taken back.", "Delete", onDismiss = { deleting = false }) { deleting = false; model.delete(expense); close() }
    problem?.let { MessageDialog("The receipt didn\u2019t upload", it) { problem = null } }
}

/** Turning something down, with room to say why: the reason is what the person reads. */
@Composable
private fun ReasonSheet(title: String, what: String, confirm: String, run: suspend (String?) -> String?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var reason by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    FoundrySheet(onDismiss, title, edited = reason.isNotBlank(), sending = sending) { close ->
        Text(what, Modifier.padding(horizontal = PageMargin + 8.dp).padding(bottom = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextFieldRow(
            "Reason", reason, { reason = it }, singleLine = false, minLines = 3, isError = reason.length > 1000,
            supporting = if (reason.length > 1000) "That\u2019s ${reason.length - 1000} characters too long." else "Optional. They see it with your decision.",
        )
        SheetButtons(confirm, {
            sending = true
            scope.launch {
                problem = run(reason.trim().ifEmpty { null })
                sending = false
                if (problem == null) close()
            }
        }, "Cancel", enabled = !sending && reason.length <= 1000, onSecondary = close)
        problem?.let { MessageDialog("That didn\u2019t go through", it) { problem = null } }
    }
}

@Composable
private fun AbsenceSheet(absence: BackstageAbsence, model: BackstageModel, onDismiss: () -> Unit) {
    val isMine = absence.userId == model.userId
    FoundrySheet(onDismiss, if (isMine) "You\u2019re marked off" else absence.userName) { close ->
        var ending by remember { mutableStateOf(false) }
        var removing by remember { mutableStateOf(false) }
        Facts("Status" to absence.label, "Dates" to Dates.range(absence.start, absence.end), "Note" to absence.note, "Cover" to absence.cover)
        listOfNotNull(
            absence.createdByName?.let { "Marked by $it." },
            absence.slackChannelName?.takeIf { absence.slackPosted == true }?.let { "Posted in #${it.removePrefix("#")}." },
        ).takeIf { it.isNotEmpty() }?.let { GroupNote(it.joinToString(" ")) }
        Ways(
            if (absence.cover != null && model.canApproveLeave) "End cover" to { ending = true } else null,
            if (model.canRemove(absence)) (if (isMine) "I\u2019m back" else "Remove") to { removing = true } else null,
        )
        if (ending) ConfirmDialog(
            "End this cover?", "${absence.coverUserName ?: "They"} come${if (absence.coverUserName == null) "" else "s"} off ${absence.coverClientName ?: "the client"} and its tasks. The absence stays.",
            "End cover", destructive = false, onDismiss = { ending = false },
        ) { ending = false; model.endCover(absence) }
        if (removing) ConfirmDialog(
            if (isMine) "Back already?" else "Remove this absence?", if (absence.cover == null) "It comes off the calendar." else "It comes off the calendar, and the cover ends.",
            if (isMine) "I\u2019m back" else "Remove", destructive = !isMine, onDismiss = { removing = false },
        ) { removing = false; model.remove(absence); close() }
    }
}

/** One person's allowance: what they've booked and, for whoever may, their days a year and whether they approve leave. */
@Composable
private fun BalanceSheet(member: BackstageMember, model: BackstageModel, onDismiss: () -> Unit) {
    val allowance = model.balances[member.id]
    val wasStandard = allowance?.isDefaultAllowance ?: true
    val was = allowance?.allocated?.toInt()?.toString().orEmpty()
    var standard by rememberSaveable { mutableStateOf(wasStandard) }
    var typed by rememberSaveable { mutableStateOf(was) }
    var saving by remember { mutableStateOf(false) }
    FoundrySheet(onDismiss, member.name, edited = standard != wasStandard || !standard && typed.trim() != was, sending = saving) { close ->
        val scope = rememberCoroutineScope()
        var problem by remember { mutableStateOf<String?>(null) }
        var approving by remember { mutableStateOf<Boolean?>(null) }
        var approverSet by rememberSaveable { mutableStateOf<Boolean?>(null) }
        val whole = typed.trim().toIntOrNull()?.takeIf { it in 0..366 }

        if (allowance != null) {
            Facts("Left" to days(allowance.remaining), "Booked" to days(allowance.used), "Waiting for approval" to days(allowance.pending).takeIf { allowance.pending > 0 })
            GroupNote("Their holiday year runs ${Dates.range(allowance.periodStart, allowance.periodEnd)}" + if (allowance.fromStartDate) ", from the day they started." else ".")
        }
        if (allowance != null && model.canChangeAllowance(member.id)) {
            SectionHeader("Allowance")
            SwitchRow("Use the standard allowance", standard, supporting = "What the business gives everyone") { standard = it }
            if (!standard) TextFieldRow(
                "Days a year", typed, { typed = it }, Modifier.padding(top = 8.dp), isError = whole == null,
                supporting = if (whole == null) "Enter a whole number of days, 0 to 366." else null, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            if (standard != wasStandard || (!standard && whole?.toDouble() != allowance.allocated)) SheetButtons("Save", {
                saving = true
                scope.launch {
                    problem = model.setAllowance(member.id, if (standard) null else whole)
                    saving = false
                    if (problem == null) close()
                }
            }, enabled = !saving && (standard || whole != null))
        }
        if (model.isAdmin && member.id != model.userId) {
            SectionHeader("Approving leave")
            GroupRow("Let them approve leave", position = RowPosition(0, 2), enabled = !saving) { approving = true }
            GroupRow("Stop them approving leave", position = RowPosition(1, 2), enabled = !saving) { approving = false }
            GroupNote(when (approverSet) {
                true -> "${member.name} can approve leave now."
                false -> "${member.name} can\u2019t approve leave now."
                null -> "Foundry doesn\u2019t say here whether they already can. Staff on the web does."
            })
        }
        approving?.let { allow ->
            ConfirmDialog(
                if (allow) "Let ${member.name} approve leave?" else "Stop ${member.name} approving leave?",
                if (allow) "They\u2019ll see everyone\u2019s requests and allowances, and can mark people off." else "Requests stop going to them.",
                if (allow) "Let them approve" else "Stop them", destructive = !allow, onDismiss = { approving = null },
            ) {
                approving = null
                saving = true
                scope.launch {
                    problem = model.setApprover(member.id, allow)
                    if (problem == null) approverSet = allow
                    saving = false
                }
            }
        }
        problem?.let { MessageDialog("That didn\u2019t save", it) { problem = null } }
    }
}
