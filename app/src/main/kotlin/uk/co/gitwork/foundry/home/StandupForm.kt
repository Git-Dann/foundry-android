package uk.co.gitwork.foundry.home

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.MyDay
import uk.co.gitwork.foundry.core.model.StandupPhase
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.FormQuestion
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import java.time.LocalTime

/**
 * Your morning or evening update: what it will say, a note if you have one, and Send. It posts to the
 * clients' Slack channels, so it shows exactly what will go before it goes.
 */
@Composable
fun StandupForm(opened: MyDay, model: HomeModel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val day = model.myDay.valueOrNull ?: opened
    var phase by rememberSaveable { mutableStateOf(if (opened.update.amPushedAt == null && LocalTime.now().hour < 13) StandupPhase.MORNING else StandupPhase.EVENING) }
    val firstNote = rememberSaveable { opened.update.note.orEmpty() }
    val firstPlan = rememberSaveable { opened.update.weekPlan ?: opened.suggestedWeekPlan.orEmpty() }
    var note by rememberSaveable { mutableStateOf(firstNote) }
    var weekPlan by rememberSaveable { mutableStateOf(firstPlan) }
    var left by remember { mutableStateOf(emptySet<String>()) }
    var retracting by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    val clients = day.clients(phase)
    val chosen = clients.filter { it.id !in left }
    val showsWeek = day.isMonday && phase == StandupPhase.MORNING
    val sent = day.update.sentAt(phase)

    FormScreen(
        "Stand-up", if (sent == null) "Send" else "Send again", onDismiss,
        edited = note != firstNote || weekPlan != firstPlan,
        canSave = day.canSend(phase, left, weekPlan.takeIf { showsWeek }),
        question = FormQuestion(
            "Send your ${phase.title.lowercase()} update?",
            if (chosen.isEmpty()) "Your plan for the week is saved." else "It posts to Slack for ${chosen.joinToString(", ") { it.name }}.",
            if (sent == null) "Send" else "Send again",
        ),
        onSave = {
            try {
                val result = model.sendStandup(
                    phase, note.trim().ifEmpty { null }, weekPlan.takeIf { showsWeek },
                    if (chosen.size == clients.size) null else chosen.map { it.id },
                )
                scope.launch { snackbar.showSnackbar(result.summary) }
                null
            } catch (error: ApiError) { error.message }
        },
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = PageMargin)) {
            StandupPhase.entries.forEachIndexed { index, option ->
                SegmentedButton(option == phase, { phase = option }, SegmentedButtonDefaults.itemShape(index, StandupPhase.entries.size)) { Text(option.title) }
            }
        }
        if (sent != null) {
            SectionHeader("Sent at ${Dates.time(sent)}")
            GroupRow("Delete from Slack") { retracting = true }
        }
        val groups = day.groups(phase)
        groups.forEach { group ->
            val tasks = group.tasks.filter { it.client.id !in left }
            if (tasks.isNotEmpty()) SectionHeader(group.title)
            tasks.forEachIndexed { index, task -> GroupRow(task.title, position = RowPosition(index, tasks.size), supporting = task.client.name) }
        }
        if (groups.isEmpty()) {
            GroupNote(if (phase == StandupPhase.MORNING) "Nothing in progress to post yet. Start a task in Work first." else "Nothing done, in review or in progress to post.")
        }
        SectionHeader("Your words")
        if (showsWeek) TextFieldRow("The plan this week", weekPlan, { weekPlan = it }, supporting = "Started from the tasks due this week.", singleLine = false, minLines = 3)
        TextFieldRow("Anything to flag?", note, { note = it }, singleLine = false, minLines = 2)
        // One client left out of the other update still needs its switch, to be put back.
        if (clients.size > 1 || chosen.size < clients.size) {
            SectionHeader("Post to")
            clients.forEachIndexed { index, client ->
                SwitchRow(client.name, client.id !in left, RowPosition(index, clients.size)) { on -> left = if (on) left - client.id else left + client.id }
            }
            if (chosen.isEmpty()) GroupNote("Choose at least one client to send this to.")
        }
    }
    if (retracting) {
        ConfirmDialog("Delete your ${phase.title.lowercase()} update from Slack?", confirm = "Delete", onDismiss = { retracting = false }) {
            retracting = false
            scope.launch { try { model.retractStandup(phase) } catch (error: ApiError) { failure = error.message } }
        }
    }
    failure?.let { MessageDialog("Couldn\u2019t delete it", it) { failure = null } }
}
