package uk.co.gitwork.foundry.backstage

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.BackstageExpense
import uk.co.gitwork.foundry.core.model.BackstageLeave
import uk.co.gitwork.foundry.core.model.ExpenseStatus
import uk.co.gitwork.foundry.core.model.LeaveStatus
import uk.co.gitwork.foundry.core.model.LeaveType
import uk.co.gitwork.foundry.core.model.StaffingAlert
import uk.co.gitwork.foundry.core.model.TextRules
import uk.co.gitwork.foundry.core.model.daysText
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.home.money
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.session.sessionModel
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.ErrorSnackbar
import uk.co.gitwork.foundry.ui.FilterField
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

// The longer lists: all of your own leave or expenses, or everyone's for whoever looks after them.

/** A page over one of the model's lists: it reads it on opening, says what went wrong, and hosts what its rows open. */
@Composable
private fun <S : Any> BackstageListPage(
    title: String,
    subtitle: String? = null,
    load: suspend (BackstageModel) -> Unit,
    isEmpty: (BackstageModel) -> Boolean,
    statuses: List<S> = emptyList(),
    label: (S) -> String = { "" },
    empty: String,
    searches: Boolean = false,
    content: LazyListScope.(model: BackstageModel, status: S?, search: String, open: (BackstageSheet) -> Unit) -> Boolean,
) {
    val model = sessionModel { BackstageModel(it) }
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Loadable<Unit>>(if (isEmpty(model)) Loadable.Loading else Loadable.Ready(Unit)) }
    var status by rememberSaveable { mutableStateOf<S?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var filtering by remember { mutableStateOf(false) }
    var sheet by rememberSheet()
    suspend fun read() {
        try { load(model); state = Loadable.Ready(Unit) } catch (failure: ApiError) { if (state is Loadable.Ready) model.error = failure else state = Loadable.Failed(failure) }
    }
    LaunchedEffect(Unit) { read() }
    ErrorSnackbar(model.error) { model.error = null }
    DetailPage(title, navigator::back, subtitle = status?.let(label) ?: subtitle, actions = {
        if (statuses.isNotEmpty()) Box {
            IconButton({ filtering = true }) { Icon(Icons.Rounded.FilterList, "Filter by status") }
            ChoiceMenu(filtering, { filtering = false }, status, listOf<S?>(null) + statuses, { it?.let(label) ?: "All" }) { status = it }
        }
    }) { padding ->
        LoadableContent(state, { state = Loadable.Loading; scope.launch { read() } }, Modifier.padding(padding)) {
            Refreshable({ read() }) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                    if (searches) item("search") { FilterField(search, { search = it }, "Search by name") }
                    if (!content(model, status, search.trim()) { sheet = it }) item("empty") {
                        if (search.isNotBlank()) EmptyState("Nothing found", "Nobody matches \u201C$search\u201D.", Modifier.fillParentMaxHeight(0.7f))
                        else EmptyState(empty, status?.let { "Nothing here is ${label(it).lowercase()}." }, Modifier.fillParentMaxHeight(0.7f))
                    }
                }
            }
        }
    }
    BackstageSheets(sheet, model) { sheet = it }
}

@Composable
fun LeaveListScreen(everyone: Boolean) = BackstageListPage(
    if (everyone) "Everyone\u2019s leave" else "Your leave", load = { if (everyone) it.loadTeamLeave() else it.refresh() },
    isEmpty = { if (everyone) true else it.leave.isEmpty() }, statuses = LeaveStatus.entries, label = { it.label }, empty = "No leave", searches = everyone,
) { model, status, search, open ->
    val shown = (if (everyone) model.teamLeave else model.leave).filter { (status == null || it.status == status) && (search.isEmpty() || TextRules.contains(it.user.name, search)) }
    leaveSections(shown, model.today).forEach { (title, requests) ->
        header(title)
        group(requests, { it.id }) { request, position ->
            if (everyone) PersonLeaveRow(request, model, position, Modifier.animateItem(), open = open) else LeaveRow(request, model, position, Modifier.animateItem(), open)
        }
    }
    shown.isNotEmpty()
}

/** What's still to come, soonest first; then the past by year, latest first. */
internal fun leaveSections(leave: List<BackstageLeave>, today: LocalDate): List<Pair<String, List<BackstageLeave>>> {
    val (ahead, past) = leave.partition { it.endDate >= today }
    return listOf("Now and coming up" to ahead.sortedBy { it.startDate }).filter { it.second.isNotEmpty() } +
        past.sortedByDescending { it.startDate }.groupBy { it.startDate.year }.map { "${it.key}" to it.value }
}

@Composable
fun ExpenseListScreen(everyone: Boolean) = BackstageListPage(
    if (everyone) "Everyone\u2019s expenses" else "Your expenses", load = { if (everyone) it.loadAllExpenses() else it.refresh() },
    isEmpty = { if (everyone) true else it.expenses.isEmpty() }, statuses = ExpenseStatus.entries, label = { it.label }, empty = "No expenses", searches = everyone,
) { model, status, search, open ->
    val shown = (if (everyone) model.allExpenses else model.expenses).filter { (status == null || it.status == status) && (search.isEmpty() || TextRules.contains(it.user.name, search)) }
    shown.groupBy { YearMonth.from(it.occurredOn) }.forEach { (month, expenses) ->
        header(Dates.month(month.atDay(1)))
        group(expenses, { it.id }) { expense, position -> ExpenseRow(expense, model, position, Modifier.animateItem(), showsPerson = everyone, open = open) }
        item("total:$month") { GroupNote("Total ${expenseTotals(expenses)}", Modifier.animateItem()) }
    }
    shown.isNotEmpty()
}

/** Currencies are never added together: "£128.40 and US$12.00". Rejected ones aren't owed. */
internal fun expenseTotals(expenses: List<BackstageExpense>): String {
    val owed = expenses.filter { it.status != ExpenseStatus.REJECTED }.groupBy { it.currency }
    if (owed.isEmpty()) return money(0.0, expenses.firstOrNull()?.currency ?: "GBP")
    return owed.toSortedMap().map { (currency, list) -> money(list.sumOf { it.amount }, currency) }.sentence()
}

/** What to plan around in the next 30 days: days when several people are off, public holidays, and time off that's booked. */
@Composable
fun ComingUpScreen() {
    val api = LocalApp.current.api
    BackstageListPage<LeaveStatus>("Coming up", "Next 30 days", { it.loadAlerts() }, { it.alerts.isEmpty() }, empty = "Nothing coming up") { model, _, _, _ ->
        val clashes = model.alerts.filterIsInstance<StaffingAlert.Clash>()
        val holidays = model.alerts.filterIsInstance<StaffingAlert.Holiday>()
        val leave = model.alerts.filterIsInstance<StaffingAlert.Leave>()
        if (clashes.isNotEmpty()) header("Several people off")
        group(clashes, { it.id }) { clash, position -> GroupRow(clash.users.map { it.name }.sentence(), position = position, overline = Dates.weekdayDay(clash.date), titleLines = 6) }
        if (holidays.isNotEmpty()) header("Public holidays")
        group(holidays, { it.id }) { holiday, position ->
            val off = holiday.affectedMembers
            val who = when { off.isEmpty() -> null; off.size <= 3 -> "${off.map { it.name }.sentence()} off"; else -> "${off.size} people off" }
            GroupRow(holiday.name, position = position, overline = Dates.weekdayDay(holiday.date), supporting = listOfNotNull(countryName(holiday.country), who).joinToString(" \u00B7 "))
        }
        if (leave.isNotEmpty()) header("Time off")
        group(leave, { it.id }) { alert, position ->
            GroupRow(
                alert.user.name, position = position,
                supporting = listOfNotNull(alert.type.label.takeIf { alert.type != LeaveType.OTHER }, Dates.range(alert.startDate, alert.endDate)).joinToString(" \u00B7 "),
                leading = { Avatar(alert.user.name, api.absoluteUrl(model.person(alert.user.id).avatarUrl)) },
            )
        }
        model.alerts.isNotEmpty()
    }
}

/** "United Kingdom" for "GB". */
internal fun countryName(code: String): String = Locale.forLanguageTag("und-$code").getDisplayCountry(Locale.UK).ifEmpty { code }

/** What each person has left of their year, for whoever approves leave, and HR. */
@Composable
fun AllowancesScreen() {
    val api = LocalApp.current.api
    BackstageListPage<LeaveStatus>("Holiday allowances", load = { it.loadBalances() }, isEmpty = { it.balances.size < 2 }, empty = "Nobody to show", searches = true) { model, _, search, open ->
        val people = model.team.filter { it.id in model.balances && (search.isEmpty() || TextRules.contains(it.name, search)) }
        group(people, { it.id }) { member, position ->
            val allowance = model.balances.getValue(member.id)
            GroupRow(
                if (member.id == model.userId) "${member.name} (you)" else member.name, Modifier.animateItem(), position,
                supporting = "${allowance.used.daysText} of ${allowance.allocated.daysText} booked" + if (allowance.pending > 0) " \u00B7 ${allowance.pending.daysText} waiting" else "",
                leading = { Avatar(member.name, api.absoluteUrl(member.avatarUrl)) },
                trailing = {
                    Text("${allowance.remaining.daysText} left", style = MaterialTheme.typography.bodyMedium, color = if (allowance.remaining < 0) FoundryTheme.severity.danger else MaterialTheme.colorScheme.onSurface)
                },
            ) { open(BackstageSheet.Balance(member)) }
        }
        people.isNotEmpty()
    }
}
