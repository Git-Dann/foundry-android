package uk.co.gitwork.foundry.clients

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.ClientProjects
import uk.co.gitwork.foundry.core.model.MoneyEntry
import uk.co.gitwork.foundry.core.model.Project
import uk.co.gitwork.foundry.core.model.ProjectDraft
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DateRow
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.TextFieldRow
import java.time.LocalDate

private val statuses = linkedMapOf("PLANNED" to "Planned", "ACTIVE" to "Active", "ON_HOLD" to "On hold", "DONE" to "Done")

/**
 * A new project for a client, or changes to one: its name, where it's up to, its dates, and its
 * budget, from the document it was agreed in or typed by someone who can see money.
 */
@Composable
internal fun ProjectForm(model: ClientModel, editing: Project?, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val typedBefore = editing?.money?.manualBudget
    val startBefore = editing?.startDate?.serverDay()
    val endBefore = editing?.endDate?.serverDay()
    val textBefore = typedBefore?.let { MoneyEntry.text(it.amount).removeSuffix(".00") }.orEmpty()

    var name by rememberSaveable { mutableStateOf(editing?.name.orEmpty()) }
    var status by rememberSaveable { mutableStateOf(editing?.status ?: "PLANNED") }
    var start by rememberSaveable { mutableStateOf(startBefore ?: LocalDate.now()) }
    var end by rememberSaveable { mutableStateOf(if (editing == null) LocalDate.now().plusWeeks(4) else endBefore) }
    var documentId by rememberSaveable { mutableStateOf(editing?.document?.id) }
    var budgetText by rememberSaveable { mutableStateOf(textBefore) }
    var currency by rememberSaveable { mutableStateOf(typedBefore?.currency ?: "GBP") }
    var budgets by remember { mutableStateOf<ClientProjects?>(null) }
    var budgetsProblem by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var archiving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(attempt) {
        budgetsProblem = null
        val answer = model.projectBudgets()
        budgets = answer.valueOrNull
        budgetsProblem = (answer as? Loadable.Failed)?.error?.message
    }

    // The person's own right to see prices, and the business's switch that shows them at all.
    val seesMoney = budgets?.canSeeMoney == true && app.showMoney
    val amount = MoneyEntry.amount(budgetText, 1_000_000_000.0)
    val budgetFits = documentId != null || !seesMoney || budgetText.isBlank() || amount != null
    val datesFit = end?.let { it >= start } ?: true
    // The accepted documents, with the one it's linked to now even if it's since been archived.
    val documents = budgets?.documents.orEmpty().map { it.id to it.title }.let { all ->
        val linked = editing?.document
        if (linked == null || all.any { it.first == linked.id }) all else all + (linked.id to linked.title)
    }
    val edited = name != editing?.name.orEmpty() || status != (editing?.status ?: "PLANNED") || documentId != editing?.document?.id || budgetText != textBefore ||
        currency != (typedBefore?.currency ?: "GBP") || editing != null && (start != startBefore || end != endBefore)

    suspend fun save(): String? {
        // What wasn't changed isn't sent, so someone who can't see the budget never clears it.
        val budget = when {
            !seesMoney || documentId != null || amount == typedBefore?.amount && (amount == null || currency == typedBefore?.currency) -> null
            amount == null -> ProjectDraft.Budget.None
            else -> ProjectDraft.Budget.Amount(amount, currency)
        }
        return model.saveProject(editing?.id, ProjectDraft(
            name.trim(), status,
            startDate = start.takeIf { it != startBefore }?.toString(),
            endDate = if (end == endBefore) null else FieldChange(end?.toString()),
            documentId = if (documentId == editing?.document?.id) null else FieldChange(documentId),
            budget = budget,
        ))
    }

    FormScreen(
        if (editing == null) "New project" else "Edit project", if (editing == null) "Add" else "Save", onDismiss, edited,
        canSave = name.isNotBlank() && name.length <= 120 && datesFit && budgetFits, onSave = ::save,
    ) {
        TextFieldRow("Name", name, { name = it }, isError = name.length > 120, supporting = if (name.length > 120) "Up to 120 characters." else null)
        val statusOptions = if (status in statuses) statuses.keys.toList() else statuses.keys + status
        Spacer(Modifier.height(8.dp))
        ChoiceRow("Status", status, statusOptions.toList(), { statuses[it] ?: it }) { status = it }
        SectionHeader("Dates")
        DateRow("Starts", start, RowPosition(0, 2)) { start = it }
        DateRow("Ends", end, RowPosition(1, 2), placeholder = "No end date", onClear = { end = null }) { end = it }
        if (!datesFit) Text(
            "It has to end on or after the day it starts.", Modifier.padding(horizontal = PageMargin + 4.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
        val problem = budgetsProblem
        if (problem != null) {
            SectionHeader("Budget")
            GroupRow("The budget choices didn\u2019t load", supporting = "$problem Tap to try again.", titleLines = 4) { attempt += 1 }
        } else if (documents.isNotEmpty() || seesMoney) {
            SectionHeader("Budget")
            if (documents.isNotEmpty()) {
                val document = budgets?.documents?.firstOrNull { it.id == documentId }
                val total = document?.total?.takeIf { seesMoney }
                val code = document?.currency
                val hasTotal = total != null && code != null
                ChoiceRow(
                    "From", documentId, listOf(null) + documents.map { it.first },
                    label = { id -> documents.firstOrNull { it.first == id }?.second ?: if (seesMoney) "An amount" else "No document" },
                    position = RowPosition(0, if (hasTotal) 2 else 1),
                ) { documentId = it }
                if (hasTotal) GroupRow("Total", position = RowPosition(1, 2), trailing = { Text(money(total, code, pence = true)) })
            }
            if (documentId == null && seesMoney) {
                TextFieldRow(
                    "Amount", budgetText, { budgetText = it }, Modifier.padding(top = 8.dp), prefix = MoneyEntry.symbol(currency),
                    isError = !budgetFits, supporting = if (budgetFits) null else "Type an amount, like 12500.", keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Spacer(Modifier.height(8.dp))
                ChoiceRow("Currency", currency, MoneyEntry.currencies(currency), { "${MoneyEntry.name(it)} ($it)" }) { currency = it }
            }
        }
        if (editing != null) TextButton({ archiving = true }, Modifier.padding(start = 4.dp, top = 24.dp)) { Text("Archive project", color = MaterialTheme.colorScheme.error) }
    }
    if (archiving && editing != null) ConfirmDialog("Archive ${editing.name}?", "Its tasks and releases stay where they are.", confirm = "Archive", onDismiss = { archiving = false }) {
        archiving = false
        scope.launch { failure = model.archiveProject(editing.id); if (failure == null) onDismiss() }
    }
    failure?.let { MessageDialog("Couldn\u2019t archive it", it) { failure = null } }
}
