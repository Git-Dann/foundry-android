package uk.co.gitwork.foundry.backstage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.LeaveAllowance
import uk.co.gitwork.foundry.core.model.daysText
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.BackstageArea
import uk.co.gitwork.foundry.shell.BackstageRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header

/**
 * Backstage: what holiday you have left, anything waiting on you, then your leave, your expenses and
 * who's off. A row says what a thing is and where it stands; tapping it opens the details.
 */
@Composable
fun BackstageScreen() {
    val model = sessionModel { BackstageModel(it) }
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf<BackstageSheet?>(null) }
    val open: (BackstageSheet) -> Unit = { sheet = it }

    LifecycleResumeEffect(model) {
        val reading = scope.launch { model.refresh() }
        onPauseOrDispose { reading.cancel() }
    }
    ErrorSnackbar(model.error) { model.error = null }
    DetailPage("Backstage", navigator::back, floatingActionButton = { NewMenu(model, open) }) { padding ->
        LoadableContent(model.state, model::reload, Modifier.padding(padding)) {
            Refreshable({ model.refresh() }) { BackstageList(model, padding, open) }
        }
    }
    BackstageSheets(sheet, model) { sheet = it }
}

@Composable
private fun BackstageList(model: BackstageModel, padding: PaddingValues, open: (BackstageSheet) -> Unit) {
    val navigator = LocalNavigator.current
    fun go(area: BackstageArea) = navigator.open(BackstageRoute(area))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp)) {
        if (model.missing.isNotEmpty()) item("missing") {
            // Said plainly: an empty section would read as nothing there.
            GroupRow("Some of this didn\u2019t load", Modifier.animateItem(), supporting = "Missing ${model.missing.sentence()}. Tap to try again.") { model.reload() }
        }
        model.allowance?.let { allowance -> item("allowance") { AllowanceCard(allowance, Modifier.animateItem()) } }

        if (model.leaveToApprove.isNotEmpty() || model.expensesToReview.isNotEmpty()) {
            header("Needs your approval")
            val leave = model.leaveToApprove
            val count = leave.size + model.expensesToReview.size
            group(leave, { "approve:${it.id}" }) { request, position ->
                PersonLeaveRow(request, model, RowPosition(position.index, count), Modifier.animateItem(), deciding = true, open = open)
            }
            group(model.expensesToReview, { "review:${it.id}" }) { expense, position ->
                ExpenseRow(expense, model, RowPosition(position.index + leave.size, count), Modifier.animateItem(), showsPerson = true, deciding = true, open = open)
            }
        }
        if (model.expensesToPay.isNotEmpty()) {
            header("To pay back")
            group(model.expensesToPay, { "pay:${it.id}" }) { expense, position ->
                ExpenseRow(expense, model, position, Modifier.animateItem(), showsPerson = true, deciding = true, open = open)
            }
        }

        val upcoming = model.upcomingLeave
        header("Your leave", action = if (model.leave.size > upcoming.size) "See all" else null) { go(BackstageArea.LEAVE) }
        if (upcoming.isEmpty()) item("no-leave") { GroupRow("No leave booked", Modifier.animateItem(), supporting = "Request some time off") { open(BackstageSheet.RequestLeave) } }
        group(upcoming, { "leave:${it.id}" }) { request, position -> LeaveRow(request, model, position, Modifier.animateItem(), open) }

        if (model.canClaimExpenses) {
            val recent = model.expenses.take(5)
            header("Your expenses", action = if (model.expenses.size > recent.size) "See all" else null) { go(BackstageArea.EXPENSES) }
            if (recent.isEmpty() && "your expenses" !in model.missing) item("no-expenses") {
                GroupRow("No expenses", Modifier.animateItem(), supporting = "Scan a receipt and claim it back") { open(BackstageSheet.AddExpense) }
            }
            group(recent, { "expense:${it.id}" }) { expense, position -> ExpenseRow(expense, model, position, Modifier.animateItem(), open = open) }
        }

        header("Who\u2019s off", action = "Calendar") { go(BackstageArea.CALENDAR) }
        val count = model.absences.size + model.away.size
        if (count == 0 && "the team calendar" !in model.missing && "who\u2019s out today" !in model.missing) item("everyone-in") {
            GroupRow("Everyone\u2019s in", Modifier.animateItem(), supporting = "Until ${Dates.weekdayDay(model.windowEnd)}")
        }
        group(model.absences, { "absence:${it.id}" }) { absence, position -> AbsenceRow(absence, model, RowPosition(position.index, count), Modifier.animateItem(), open) }
        group(model.away, { "away:${it.id}" }) { away, position -> AwayRow(away, model.today, RowPosition(position.index + model.absences.size, count), Modifier.animateItem()) }

        header("Team")
        group(buildList {
            add("Coming up" to BackstageArea.COMING_UP)
            if (model.canApproveLeave) add("Everyone\u2019s leave" to BackstageArea.TEAM_LEAVE)
            if (model.canClaimExpenses) add("Everyone\u2019s expenses" to BackstageArea.TEAM_EXPENSES)
            if (model.canManageAllowances) add("Holiday allowances" to BackstageArea.ALLOWANCES)
        }, { it.first }) { (title, area), position -> GroupRow(title, position = position) { go(area) } }
    }
}

/** What's left, large, and how much of the year is spoken for. */
@Composable
private fun AllowanceCard(allowance: LeaveAllowance, modifier: Modifier) = Column(modifier) {
    val left = if (allowance.allocated > 0) (allowance.remaining / allowance.allocated).toFloat().coerceIn(0f, 1f) else 0f
    Card(
        Modifier.padding(horizontal = PageMargin).fillMaxWidth().semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = FoundryTheme.card),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(allowance.remaining.daysText, style = FoundryTheme.figure, color = if (allowance.remaining < 0) FoundryTheme.severity.danger else MaterialTheme.colorScheme.onSurface)
            Text("of ${days(allowance.allocated)} holiday left", color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearWavyProgressIndicator({ left }, Modifier.padding(vertical = 16.dp).fillMaxWidth())
            Text(
                listOfNotNull("${days(allowance.used)} booked", if (allowance.pending > 0) "${days(allowance.pending)} waiting for approval" else null).joinToString(" \u00B7 "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    GroupNote("Your holiday year runs ${Dates.range(allowance.periodStart, allowance.periodEnd)}." + if (allowance.pending > 0) " Days waiting aren\u2019t taken off until they\u2019re approved." else "")
}

/** Everything new, from Google's own floating action button menu. */
@Composable
private fun NewMenu(model: BackstageModel, open: (BackstageSheet) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    BackHandler(expanded) { expanded = false }
    class New(val label: String, val icon: ImageVector, val sheet: BackstageSheet)
    val choices = buildList {
        add(New("Request leave", Icons.Rounded.BeachAccess, BackstageSheet.RequestLeave))
        if (model.canClaimExpenses) add(New("Add expense", Icons.Rounded.Receipt, BackstageSheet.AddExpense))
        add(New(if (model.canApproveLeave) "Mark someone off" else "Mark yourself off", Icons.Rounded.PersonOff, BackstageSheet.MarkOff))
    }
    FloatingActionButtonMenu(
        expanded, modifier = Modifier.offset(16.dp, 16.dp), // It brings a margin of its own; the page already gives one.
        button = {
            ToggleFloatingActionButton(expanded, { expanded = it }, Modifier.semantics { stateDescription = if (expanded) "Open" else "Closed"; contentDescription = "New" }) {
                val icon = rememberVectorPainter(if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add)
                Icon(icon, null, Modifier.animateIcon({ checkedProgress }))
            }
        },
    ) {
        choices.forEach { new -> FloatingActionButtonMenuItem({ expanded = false; open(new.sheet) }, { Text(new.label) }, { Icon(new.icon, null) }) }
    }
}

/** "your leave, the team and who's out today". */
internal fun List<String>.sentence(): String = if (size < 2) firstOrNull().orEmpty() else dropLast(1).joinToString(", ") + " and " + last()
