package uk.co.gitwork.foundry.messages

import uk.co.gitwork.foundry.work.kept
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.TeamAccounts
import uk.co.gitwork.foundry.core.model.TeamMessagesApi
import uk.co.gitwork.foundry.core.model.TextRules
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.FormQuestion
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LocalSnackbar
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.TextFieldRow

/** Write to people on the team. It lands in Foundry, and they're notified. */
@Composable
fun MessageForm(model: MessagesModel, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var team by remember { mutableStateOf<Loadable<List<TeamAccounts.Account>>>(Loadable.Loading) }
    var to by rememberSaveable(stateSaver = kept<Set<String>>()) { mutableStateOf(emptySet()) }
    var subject by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        team = Loadable.Loading
        team = try {
            Loadable.Ready(app.api.send(TeamMessagesApi.accounts()).members.filter { it.userId != app.me?.id }.sortedBy { it.displayName.lowercase() })
        } catch (error: ApiError) { Loadable.Failed(error) }
    }
    val people = team.valueOrNull.orEmpty()
    val everyone = people.isNotEmpty() && to.size == people.size
    FormScreen(
        "New message", "Send", onDismiss,
        edited = subject.isNotBlank() || body.isNotBlank() || to.isNotEmpty(),
        canSave = subject.isNotBlank() && body.isNotBlank() && to.isNotEmpty(),
        question = if (to.size > 1) FormQuestion("Send to ${if (everyone) "everyone" else "${to.size} people"}?", "They\u2019ll each be notified.", "Send") else null,
        onSave = {
            try {
                model.send(subject.trim(), body.trim(), to.toList())
                scope.launch { snackbar.showSnackbar("Message sent.") }
                null
            } catch (error: ApiError) { error.message }
        },
    ) {
        TextFieldRow("Subject", subject, { subject = it })
        TextFieldRow("Message", body, { body = it }, singleLine = false, minLines = 5)
        SectionHeader("To")
        when (val state = team) {
            Loadable.Loading -> GroupNote("Finding your team\u2026")
            is Loadable.Failed -> {
                GroupNote("Couldn\u2019t load your team. ${state.error.message}")
                TextButton({ attempt++ }, Modifier.padding(horizontal = PageMargin)) { Text("Try again") }
            }
            is Loadable.Ready -> {
                if (people.size > 8) TextFieldRow("Find someone", filter, { filter = it })
                val shown = people.filter { TextRules.contains(it.displayName, filter.trim()) }
                val count = shown.size + if (filter.isBlank()) 1 else 0
                if (filter.isBlank()) {
                    val toggle = { to = if (everyone) emptySet() else people.map { it.userId }.toSet() }
                    GroupRow("Everyone", position = RowPosition(0, count), trailing = { Checkbox(everyone, { toggle() }) }, onClick = toggle)
                }
                shown.forEachIndexed { index, person ->
                    val toggle = { to = if (person.userId in to) to - person.userId else to + person.userId }
                    GroupRow(
                        person.displayName, position = RowPosition(index + count - shown.size, count),
                        leading = { Avatar(person.displayName, app.api.absoluteUrl(person.photoPath)) },
                        trailing = { Checkbox(person.userId in to, { toggle() }) }, onClick = toggle,
                    )
                }
            }
        }
    }
}
