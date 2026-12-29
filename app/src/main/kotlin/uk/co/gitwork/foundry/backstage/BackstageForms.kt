package uk.co.gitwork.foundry.backstage

import android.net.Uri
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.AbsenceDraft
import uk.co.gitwork.foundry.core.model.BackstageAbsence
import uk.co.gitwork.foundry.core.model.BackstageChannel
import uk.co.gitwork.foundry.core.model.BackstageDay
import uk.co.gitwork.foundry.core.model.BackstageExpense
import uk.co.gitwork.foundry.core.model.BackstageLeave
import uk.co.gitwork.foundry.core.model.CoverableClient
import uk.co.gitwork.foundry.core.model.ExpenseCategory
import uk.co.gitwork.foundry.core.model.ExpenseDraft
import uk.co.gitwork.foundry.core.model.ExpensePatch
import uk.co.gitwork.foundry.core.model.LeaveDraft
import uk.co.gitwork.foundry.core.model.LeavePatch
import uk.co.gitwork.foundry.core.model.LeaveStatus
import uk.co.gitwork.foundry.core.model.LeaveType
import uk.co.gitwork.foundry.core.model.MoneyEntry
import uk.co.gitwork.foundry.core.model.daysText
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.DateRow
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.Pictures
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import java.time.LocalDate

/** You first, then everyone else: whose leave, expense or absence this is. */
private fun BackstageModel.everyone(): List<String> = listOf(userId) + team.map { it.id }.filter { it != userId }
private fun BackstageModel.nameOf(id: String) = if (id == userId) "You" else person(id).name

/**
 * Request leave, or change a request. The working days count as the dates change, worked out the way
 * the server will. An approver may file it for someone else, with that person's bank holidays.
 */
@Composable
fun LeaveForm(model: BackstageModel, editing: BackstageLeave?, onDismiss: () -> Unit) {
    val me = model.userId
    val original = rememberSaveable(saver = jsonSaver<LeaveDraft>()) {
        if (editing == null) {
            val next = BackstageDay.nextWorkingDay(model.today, model.daysOff(me))
            LeaveDraft(LeaveType.ANNUAL, next, next, halfDayStart = false, halfDayEnd = false, reason = null, countsToAllowance = true)
        } else {
            // One day has one half-day switch, the second; the server reads either flag as half that day.
            val oneDay = editing.startDate == editing.endDate
            LeaveDraft(
                editing.type, editing.startDate, editing.endDate, !oneDay && editing.halfDayStart, editing.halfDayEnd || (oneDay && editing.halfDayStart),
                editing.reason?.trim()?.ifEmpty { null }, editing.countsToAllowance, editing.user.id.takeIf { it != me },
            )
        }
    }
    var draft by rememberSaveable(stateSaver = jsonSaver<LeaveDraft>()) { mutableStateOf(original) }
    var note by rememberSaveable { mutableStateOf(original.reason.orEmpty()) }
    val person = draft.userId ?: me
    val isMine = person == me
    val oneDay = draft.startDate == draft.endDate
    val now = draft.copy(halfDayStart = draft.halfDayStart && !oneDay, reason = note.trim().ifEmpty { null })
    val days = model.workingDays(now)

    LaunchedEffect(draft.startDate, draft.endDate) { model.prepareDaysOff(draft.startDate, draft.endDate) }
    LaunchedEffect(person) { model.loadBalance(person) }

    FormScreen(
        if (editing == null) "Request leave" else "Edit leave", if (editing == null) "Request" else "Save", onDismiss,
        edited = now != original, canSave = days > 0 && note.length <= 500 && (editing == null || now != original),
        onSave = { if (editing == null) model.request(now) else model.edit(editing, now, LeavePatch.between(original, now)) },
    ) {
        val choosesPerson = editing == null && model.canApproveLeave
        if (choosesPerson) ChoiceRow("For", person, model.everyone(), model::nameOf, RowPosition(0, 2)) { draft = draft.copy(userId = it.takeIf { id -> id != me }) }
        ChoiceRow("Type", draft.type, LeaveType.entries, { it.label }, if (choosesPerson) RowPosition(1, 2) else RowPosition.Only) { draft = draft.copy(type = it, countsToAllowance = it.countsByDefault) }

        SectionHeader("When")
        val rows = if (oneDay) 3 else 4
        DateRow("First day", draft.startDate, RowPosition(0, rows)) { draft = draft.copy(startDate = it, endDate = maxOf(it, draft.endDate)) }
        DateRow("Last day", draft.endDate, RowPosition(1, rows), allowed = draft.startDate..LocalDate.MAX) { draft = draft.copy(endDate = it) }
        if (!oneDay) SwitchRow("Half day on the first day", draft.halfDayStart, RowPosition(2, rows)) { draft = draft.copy(halfDayStart = it) }
        SwitchRow(if (oneDay) "Half day" else "Half day on the last day", draft.halfDayEnd, RowPosition(rows - 1, rows)) { draft = draft.copy(halfDayEnd = it) }
        // What this request already holds in the allowance, which an edit replaces.
        val held = editing?.takeIf { it.countsToAllowance && (it.status == LeaveStatus.PENDING || it.status == LeaveStatus.APPROVED) }?.workingDays ?: 0.0
        GroupNote(leaveSummary(days, model.balances[person]?.takeIf { now.countsToAllowance }?.let { it.remaining - it.pending + held - days }, isMine))

        SwitchRow("Take it from ${if (isMine) "your" else "their"} allowance", draft.countsToAllowance) { draft = draft.copy(countsToAllowance = it) }
        TextFieldRow(
            "Note", note, { note = it }, Modifier.padding(top = 8.dp), singleLine = false, minLines = 2, isError = note.length > 500,
            supporting = if (note.length > 500) "That\u2019s ${note.length - 500} characters too long." else if (isMine) "Your approver sees this." else "They and their approvers see this.",
        )
    }
}

/** "3 days off work. Leaves 15½ days." [left] is null when it doesn't come out of the allowance, or that isn't known. */
internal fun leaveSummary(days: Double, left: Double?, isMine: Boolean): String {
    if (days <= 0) return "Those days are all weekends or bank holidays, so there\u2019s nothing to book."
    val off = "${days(days)} off work."
    return when {
        left == null -> off
        left < 0 -> "$off That\u2019s ${(-left).daysText} more than ${if (isMine) "you" else "they"} have left."
        else -> "$off Leaves ${days(left)}."
    }
}

/**
 * Claim an expense: the receipt first, which fills in what it can read, then the amount, who was paid
 * and when. The same form changes one that hasn't been reviewed, and can swap its receipt.
 */
@Composable
fun ExpenseForm(model: BackstageModel, editing: BackstageExpense?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val today = remember { LocalDate.now() }
    var person by rememberSaveable { mutableStateOf(editing?.user?.id ?: model.userId) }
    var amount by rememberSaveable { mutableStateOf(editing?.let { MoneyEntry.text(it.amount) }.orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(editing?.currency ?: "GBP") }
    var category by rememberSaveable { mutableStateOf(editing?.category ?: ExpenseCategory.TRAVEL) }
    var vendor by rememberSaveable { mutableStateOf(editing?.vendor.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(editing?.occurredOn ?: today) }
    var notes by rememberSaveable { mutableStateOf(editing?.notes.orEmpty()) }
    var receipt by rememberSaveable { mutableStateOf<Uri?>(null) }
    /** The receipt whose words have been read, so turning the phone doesn't read it again. */
    var read by rememberSaveable { mutableStateOf<Uri?>(null) }
    val reading = receipt != null && receipt != read

    val value = MoneyEntry.amount(amount, 1_000_000.0)
    val draft = value?.let { ExpenseDraft(it, currency, category, vendor.trim().ifEmpty { null }, date, notes.trim().ifEmpty { null }, person.takeIf { id -> id != model.userId }) }
    val original by rememberSaveable(stateSaver = jsonSaver<ExpenseDraft?>()) { mutableStateOf(draft) }
    val changed = receipt != null || (if (editing == null) amount.isNotEmpty() || vendor.isNotEmpty() || notes.isNotEmpty() else draft != original)

    LaunchedEffect(receipt) {
        val uri = receipt?.takeIf { it != read } ?: return@LaunchedEffect
        val found = Receipts.read(context, uri)
        // Only what they haven't filled in: their own typing always wins.
        if (amount.isEmpty()) found.amount?.let { amount = MoneyEntry.text(it) }
        if (vendor.isEmpty()) found.vendor?.let { vendor = it }
        if (editing == null && date == today) found.date?.let { date = it }
        read = uri
    }

    FormScreen(
        if (editing == null) "Add expense" else "Edit expense", if (editing == null) "Add" else "Save", onDismiss,
        edited = changed, canSave = draft != null && !reading && changed,
        onSave = save@{
            val sending = draft ?: return@save null
            val picture = receipt?.let { Pictures.jpeg(context, it) ?: return@save "That picture couldn\u2019t be opened. Try scanning it instead." }
            try {
                if (editing == null) {
                    // The expense is in even when its receipt isn't, so the form closes and says so.
                    model.add(sending, picture)?.let { scope.launch { snackbar.showSnackbar(it) } }
                    null
                } else {
                    model.edit(editing, sending, ExpensePatch.between(original ?: sending, sending))
                        ?: picture?.let { model.attach(it, editing.id) }?.let { "Your changes were saved, but the new receipt didn\u2019t upload. $it" }
                }
            } catch (failure: ApiError) { failure.message }
        },
    ) {
        SectionHeader("Receipt")
        val chosen = receipt
        if (chosen != null) {
            ReceiptPicture(chosen)
            GroupRow("Remove this receipt", supporting = if (reading) "Reading it\u2026" else null) { receipt = null }
        } else {
            if (editing?.hasReceipt == true) ReceiptImage(editing, model.receiptVersion(editing.id))
            ReceiptPicker(replacing = editing?.hasReceipt == true) { receipt = it }
            if (editing == null) GroupNote("Foundry fills in what it can read. Check it before you add it.")
        }
        SectionHeader("Details")
        TextFieldRow("Amount", amount, { amount = it }, prefix = MoneyEntry.symbol(currency), keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        TextFieldRow("Paid to", vendor, { vendor = it }, keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
        val choosesPerson = editing == null && model.canClaimExpenses
        val rows = if (choosesPerson) 4 else 3
        ChoiceRow("Category", category, ExpenseCategory.entries, { it.label }, RowPosition(0, rows)) { category = it }
        DateRow("Date", date, RowPosition(1, rows), allowed = LocalDate.of(2000, 1, 1)..today) { date = it }
        ChoiceRow("Currency", currency, MoneyEntry.currencies(editing?.currency), { "${MoneyEntry.name(it)} ($it)" }, RowPosition(2, rows)) { currency = it }
        if (choosesPerson) ChoiceRow("For", person, model.everyone(), model::nameOf, RowPosition(3, rows)) { person = it }
        TextFieldRow("Notes", notes, { notes = it }, singleLine = false, minLines = 2)
    }
}

private val LAST_CHANNEL = stringPreferencesKey("backstage.absenceChannel")

/**
 * Marking someone out from today: who, why, until when and, for an approver, who picks up a client
 * while they're gone. Not leave: nothing to approve, and it never touches the allowance.
 */
@Composable
fun MarkOffForm(model: BackstageModel, onDismiss: () -> Unit) {
    val prefs = LocalApp.current.prefs
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val today = remember { LocalDate.now() }
    // An approver is usually marking someone else; anyone else can only mark themselves.
    var person by rememberSaveable { mutableStateOf(if (model.canApproveLeave) null else model.userId) }
    var kind by rememberSaveable { mutableStateOf(BackstageAbsence.Kind.ILL) }
    var lastDay by rememberSaveable { mutableStateOf(today) }
    var note by rememberSaveable { mutableStateOf("") }
    var covering by rememberSaveable { mutableStateOf(false) }
    var clients by remember { mutableStateOf<List<CoverableClient>?>(null) }
    var clientsProblem by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var client by rememberSaveable(stateSaver = jsonSaver<CoverableClient?>()) { mutableStateOf(null) }
    var cover by rememberSaveable { mutableStateOf<String?>(null) }
    var channels by remember { mutableStateOf<List<BackstageChannel>>(emptyList()) }
    var channel by rememberSaveable(stateSaver = jsonSaver<BackstageChannel?>()) { mutableStateOf(null) }
    var channelIsSet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        channels = model.channels()
        if (channelIsSet) return@LaunchedEffect
        val last = prefs.get(LAST_CHANNEL)
        channel = channels.firstOrNull { it.id == last }
        channelIsSet = true
    }
    LaunchedEffect(person, covering, attempt) {
        clients = null
        clientsProblem = null
        if (cover == person) cover = null
        val who = person
        if (!covering || who == null) return@LaunchedEffect
        try { clients = model.coverableClients(who) } catch (failure: ApiError) { clientsProblem = failure.message }
        // The one they chose, if it's still there to choose.
        client = client?.takeIf { chosen -> clients.orEmpty().any { it.clientId == chosen.clientId } }
    }

    val coverIsReady = !covering || clients?.isEmpty() == true || (client != null && cover != null)
    FormScreen(
        if (model.canApproveLeave) "Mark someone off" else "Mark yourself off", "Mark off", onDismiss,
        edited = note.isNotEmpty() || lastDay != today, canSave = person != null && note.length <= 500 && coverIsReady,
        onSave = save@{
            val who = person ?: return@save null
            val covered = client?.takeIf { covering && cover != null }
            val draft = AbsenceDraft(
                who, kind, note.trim().ifEmpty { null }, today, lastDay.takeIf { it != today }, channel?.id, channel?.let { "#${it.name}" },
                cover?.takeIf { covered != null }, covered?.clientId,
            )
            try {
                model.mark(draft)?.let { scope.launch { snackbar.showSnackbar(it) } }
                prefs.set(LAST_CHANNEL, channel?.id)
                null
            } catch (failure: ApiError) { failure.message }
        },
    ) {
        val rows = if (model.canApproveLeave) 3 else 2
        if (model.canApproveLeave) ChoiceRow("Who", person, model.everyone(), { it?.let(model::nameOf) ?: "Choose" }, RowPosition(0, rows)) { person = it; client = null }
        ChoiceRow("Status", kind, BackstageAbsence.Kind.entries, { it.label }, RowPosition(rows - 2, rows)) { kind = it }
        // Thirty days, as on the web.
        DateRow("Until", lastDay, RowPosition(rows - 1, rows), allowed = today..today.plusDays(29)) { lastDay = it }
        val length = lastDay.toEpochDay() - today.toEpochDay() + 1
        GroupNote(if (length == 1L) "Just today." else "From today, for $length days.")
        TextFieldRow(
            "Note", note, { note = it }, singleLine = false, isError = note.length > 500,
            supporting = if (note.length > 500) "That\u2019s ${note.length - 500} characters too long." else "Everyone on the team can see this.",
        )

        if (model.canApproveLeave && person != null) {
            SectionHeader("Cover")
            val list = clients
            val showsChoices = covering && !list.isNullOrEmpty()
            SwitchRow("Arrange cover", covering, RowPosition(0, if (showsChoices) 3 else 1)) { covering = it }
            if (showsChoices) {
                ChoiceRow("Client", client, list.orEmpty(), { chosen -> chosen?.let { "${it.clientName}, ${it.taskCount} open ${if (it.taskCount == 1) "task" else "tasks"}" } ?: "Choose" }, RowPosition(1, 3)) { client = it }
                ChoiceRow("Covered by", cover, model.team.map { it.id }.filter { it != person }, { it?.let(model::nameOf) ?: "Choose" }, RowPosition(2, 3)) { cover = it }
            }
            if (covering) when {
                clientsProblem != null -> GroupRow("Couldn\u2019t load their clients", supporting = "$clientsProblem Tap to try again.") { attempt += 1 }
                list == null -> GroupNote("Finding their clients\u2026")
                list.isEmpty() -> GroupNote("They have no open tasks on any client, so there\u2019s nothing to cover.")
                cover != null && cover in client?.assignedUserIds.orEmpty() -> GroupNote("${model.person(cover!!).name} is already on ${client?.clientName}, so they\u2019d be listed there twice.")
                else -> GroupNote("They join the client and its open tasks until the absence ends or you end the cover.")
            }
        }
        if (channels.isNotEmpty()) {
            SectionHeader("Slack")
            ChoiceRow("Announce in", channel, listOf<BackstageChannel?>(null) + channels, { it?.let { found -> "#${found.name}" } ?: "Don\u2019t post" }) { channel = it }
        }
    }
}
