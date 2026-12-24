package uk.co.gitwork.foundry.backstage

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import uk.co.gitwork.foundry.core.model.BackstageAbsence
import uk.co.gitwork.foundry.core.model.BackstageExpense
import uk.co.gitwork.foundry.core.model.BackstageLeave
import uk.co.gitwork.foundry.core.model.ExpenseStatus
import uk.co.gitwork.foundry.core.model.LeaveStatus
import uk.co.gitwork.foundry.core.model.LeaveType
import uk.co.gitwork.foundry.core.model.daysText
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.home.money
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ActionRow
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwipeAction
import java.time.LocalDate

/** Your own leave: the dates, the kind and length, and where it stands. */
@Composable
fun LeaveRow(request: BackstageLeave, model: BackstageModel, position: RowPosition, modifier: Modifier = Modifier, open: (BackstageSheet) -> Unit) = ActionRow(
    position, modifier, start = if (model.canEdit(request)) SwipeAction("Edit", Icons.Rounded.Edit) { open(BackstageSheet.EditLeave(request.id)) } else null,
) { menu ->
    GroupRow(
        request.dates, position = position, supporting = "${request.type.label} \u00B7 ${days(request.workingDays)} \u00B7 ${request.status.label}",
        leading = { StatusIcon(request.status.icon, request.status.colour) },
        onLongClick = menu, onLongClickLabel = "More actions",
    ) { open(BackstageSheet.Leave(request.id)) }
}

/** Someone's leave among everyone's, or waiting on you. */
@Composable
fun PersonLeaveRow(request: BackstageLeave, model: BackstageModel, position: RowPosition, modifier: Modifier = Modifier, deciding: Boolean = false, open: (BackstageSheet) -> Unit) {
    val api = LocalApp.current.api
    val edit = if (!deciding && model.canEdit(request)) SwipeAction("Edit", Icons.Rounded.Edit) { open(BackstageSheet.EditLeave(request.id)) } else null
    ActionRow(
        position, modifier,
        start = if (deciding) SwipeAction("Approve", Icons.Rounded.Check) { model.approve(request) } else edit,
        end = if (deciding && model.canDecline(request)) SwipeAction("Decline", Icons.Rounded.Close, destructive = true) { open(BackstageSheet.Decline(request.id)) } else null,
    ) { menu ->
        GroupRow(
            if (request.user.id == model.userId) "You" else request.user.name, position = position,
            supporting = listOfNotNull(request.type.label, request.dates, if (deciding) days(request.workingDays) else request.status.label).joinToString(" \u00B7 "),
            leading = { Avatar(request.user.name, api.absoluteUrl(request.user.avatarUrl)) },
            onLongClick = menu, onLongClickLabel = "More actions",
        ) { open(BackstageSheet.Leave(request.id)) }
    }
}

/** An expense: who was paid, what for, how much and where it stands. [showsPerson] puts whose it is first. */
@Composable
fun ExpenseRow(expense: BackstageExpense, model: BackstageModel, position: RowPosition, modifier: Modifier = Modifier, showsPerson: Boolean = false, deciding: Boolean = false, open: (BackstageSheet) -> Unit) {
    val api = LocalApp.current.api
    val start = when {
        deciding && expense.status == ExpenseStatus.SUBMITTED -> SwipeAction("Approve", Icons.Rounded.Check) { model.settle(expense, ExpenseStatus.APPROVED) }
        deciding -> SwipeAction("Mark as paid", Icons.Rounded.Payments) { model.settle(expense, ExpenseStatus.REIMBURSED) }
        model.canEdit(expense) -> SwipeAction("Edit", Icons.Rounded.Edit) { open(BackstageSheet.EditExpense(expense.id)) }
        else -> null
    }
    val end = if (deciding && expense.status == ExpenseStatus.SUBMITTED) SwipeAction("Reject", Icons.Rounded.Close, destructive = true) { open(BackstageSheet.Reject(expense.id)) } else null
    val day = Dates.short(expense.occurredOn)
    ActionRow(position, modifier, start, end) { menu ->
        GroupRow(
            if (showsPerson) expense.user.name else expense.title, position = position,
            supporting = listOfNotNull(
                if (showsPerson) expense.title else expense.category.label.takeIf { it != expense.title },
                day, if (deciding) null else expense.status.label,
            ).joinToString(" \u00B7 "),
            leading = { if (showsPerson) Avatar(expense.user.name, api.absoluteUrl(expense.user.avatarUrl)) else StatusIcon(expense.status.icon, expense.status.colour) },
            trailing = { Text(money(expense.amount, expense.currency), style = MaterialTheme.typography.bodyMedium) },
            onLongClick = menu, onLongClickLabel = "More actions",
        ) { open(BackstageSheet.Expense(expense.id)) }
    }
}

@Composable
fun AbsenceRow(absence: BackstageAbsence, model: BackstageModel, position: RowPosition, modifier: Modifier = Modifier, open: (BackstageSheet) -> Unit) {
    val api = LocalApp.current.api
    val until = if (absence.end > model.today) "${absence.label} until ${Dates.weekdayDay(absence.end)}" else "${absence.label} today"
    GroupRow(
        if (absence.userId == model.userId) "You" else absence.userName, modifier, position,
        supporting = listOfNotNull(until, absence.cover).joinToString(" \u00B7 "),
        leading = { Avatar(absence.userName, api.absoluteUrl(absence.userAvatarUrl)) },
    ) { open(BackstageSheet.Absence(absence.id)) }
}

@Composable
fun AwayRow(away: BackstageModel.Away, today: LocalDate, position: RowPosition, modifier: Modifier = Modifier) {
    val api = LocalApp.current.api
    GroupRow(
        away.person.name, modifier, position, supporting = awayDetail(away, today),
        leading = { Avatar(away.person.name, api.absoluteUrl(away.person.avatarUrl)) },
    )
}

/** "Annual leave · Back after Fri 26 Dec". The kind is only said to those the server tells. */
internal fun awayDetail(away: BackstageModel.Away, today: LocalDate): String {
    val whenAway = when {
        away.first == away.last -> (if (away.first == today) "Today" else Dates.weekdayDay(away.first)) + if (away.isHalfDay) ", half day" else ""
        away.first <= today -> "Back after ${Dates.weekdayDay(away.last)}"
        else -> Dates.range(away.first, away.last)
    }
    return listOfNotNull(away.type.label.takeIf { away.type != LeaveType.OTHER }, whenAway).joinToString(" \u00B7 ")
}

@Composable
private fun StatusIcon(icon: ImageVector, colour: Color) = Icon(icon, null, tint = colour)

// Words, and a shape and colour for each state

internal fun days(value: Double): String = "${value.daysText} ${if (value > 0 && value <= 1) "day" else "days"}"
internal val BackstageLeave.dates: String get() =
    if (startDate == endDate) Dates.weekdayDay(startDate) + (if (startDate.year != LocalDate.now().year) " ${startDate.year}" else "") + (if (halfDayStart || halfDayEnd) ", half day" else "")
    else Dates.range(startDate, endDate)
internal val BackstageExpense.title: String get() = vendor?.takeIf { it.isNotBlank() } ?: category.label

internal val LeaveStatus.label: String get() = when (this) {
    LeaveStatus.PENDING -> "Pending"
    LeaveStatus.APPROVED -> "Approved"
    LeaveStatus.REJECTED -> "Declined"
    LeaveStatus.CANCELLED -> "Cancelled"
}
private val LeaveStatus.icon: ImageVector get() = when (this) {
    LeaveStatus.PENDING -> Icons.Rounded.Schedule
    LeaveStatus.APPROVED -> Icons.Rounded.CheckCircle
    LeaveStatus.REJECTED -> Icons.Rounded.Cancel
    LeaveStatus.CANCELLED -> Icons.Rounded.RemoveCircle
}
private val LeaveStatus.colour: Color @Composable get() = when (this) {
    LeaveStatus.PENDING -> FoundryTheme.severity.warning
    LeaveStatus.APPROVED -> FoundryTheme.severity.success
    LeaveStatus.REJECTED -> FoundryTheme.severity.danger
    LeaveStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
}

internal val ExpenseStatus.label: String get() = when (this) {
    ExpenseStatus.SUBMITTED -> "Submitted"
    ExpenseStatus.APPROVED -> "Approved"
    ExpenseStatus.REJECTED -> "Rejected"
    ExpenseStatus.REIMBURSED -> "Paid"
}
private val ExpenseStatus.icon: ImageVector get() = when (this) {
    ExpenseStatus.SUBMITTED -> Icons.Rounded.Schedule
    ExpenseStatus.APPROVED -> Icons.Rounded.CheckCircle
    ExpenseStatus.REJECTED -> Icons.Rounded.Cancel
    ExpenseStatus.REIMBURSED -> Icons.Rounded.Payments
}
private val ExpenseStatus.colour: Color @Composable get() = when (this) {
    ExpenseStatus.SUBMITTED -> FoundryTheme.severity.warning
    ExpenseStatus.APPROVED, ExpenseStatus.REIMBURSED -> FoundryTheme.severity.success
    ExpenseStatus.REJECTED -> FoundryTheme.severity.danger
}
