package uk.co.gitwork.foundry.pulse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.PulsePlatform
import uk.co.gitwork.foundry.core.model.PulseScanDraft
import uk.co.gitwork.foundry.core.model.PulseScanInput
import uk.co.gitwork.foundry.core.model.PulseTarget
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ClientPickerSheet
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.TextFieldRow

/**
 * A site or a repository to scan, or a description of something that has neither. The rest has the
 * web's defaults. [onDone] gets the scan that started, or null when it was closed.
 */
@Composable
internal fun NewScanForm(desk: PulseDesk, onDone: (String?) -> Unit) {
    val app = LocalApp.current
    var described by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var details by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var platform by rememberSaveable { mutableStateOf(PulsePlatform.WEB_APP) }
    var client by remember { mutableStateOf<ClientSummary?>(null) }
    var picking by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf<String?>(null) }

    val target = PulseTarget.of(address)
    val words = details.trim()
    val tooLong = words.length > PulseScanDraft.LONGEST_DESCRIPTION
    val suggested = if (described) PulseScanDraft.nameFrom(words).ifEmpty { null } else target?.name
    val draft = when {
        !described -> target?.let { PulseScanDraft.of(it, name, platform, client?.id) }
        words.isEmpty() || tooLong -> null
        else -> PulseScanDraft.describing(words, name, platform, client?.id)
    }
    val canPickClient = app.can("clients") && app.clientBook.menu.isNotEmpty()
    LaunchedEffect(Unit) { if (app.can("clients") && app.clientBook.clients == null) app.clientBook.refresh() }

    FormScreen(
        "New scan", "Start", { onDone(started) }, edited = address.isNotEmpty() || words.isNotEmpty(), canSave = draft != null,
        onSave = {
            try {
                started = desk.start(draft!!)
                null
            } catch (error: ApiError) {
                error.message
            }
        },
    ) {
        Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = PageMargin), Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                Kind("Address", !described, true, Modifier.weight(1f)) { described = false }
                Kind("Description", described, false, Modifier.weight(1f)) { described = true }
            }
            if (described) {
                TextFieldRow(
                    "What it does and where it\u2019s up to", details, { details = it }, singleLine = false, minLines = 5, isError = tooLong,
                    supporting = if (tooLong) "Keep it under %,d characters.".format(PulseScanDraft.LONGEST_DESCRIPTION)
                    else "For an app that isn\u2019t out yet, or a tool with no public address. Pulse works from what you write.",
                )
            } else {
                TextFieldRow(
                    "Website or GitHub repository", address, { address = it },
                    supporting = when (target?.inputType) {
                        null -> "An address such as example.com, an app\u2019s store page, or a repository as owner/name."
                        PulseScanInput.REPO -> "Pulse reads the code in ${target.value}."
                        else -> "Pulse checks ${target.value} from outside."
                    },
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                )
            }
            TextFieldRow("Name", name, { name = it }, placeholder = suggested, supporting = suggested?.takeIf { name.isBlank() }?.let { "Left empty, it\u2019s called $it." })
            Column {
                val rows = if (canPickClient) 2 else 1
                val fixed = target?.platform.takeUnless { described }
                if (fixed != null) GroupRow("Platform", position = RowPosition(0, rows), supporting = fixed.label)
                else ChoiceRow("Platform", platform, PulsePlatform.entries, { it.label }, RowPosition(0, rows)) { platform = it }
                if (canPickClient) GroupRow("Client", position = RowPosition(1, rows), supporting = client?.name ?: "None") { picking = true }
                GroupNote("A scan uses AI and can take a few minutes. It carries on if you leave.")
            }
        }
    }
    if (picking) ClientPickerSheet("Client", client?.slug, { picking = false }, first = "None", onFirst = { client = null }) { client = it }
}

@Composable
private fun Kind(label: String, selected: Boolean, isFirst: Boolean, modifier: Modifier, onSelect: () -> Unit) = ToggleButton(
    selected, { onSelect() }, modifier.semantics { role = Role.RadioButton },
    shapes = if (isFirst) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes(),
    colors = ToggleButtonDefaults.colors(containerColor = FoundryTheme.card),
) { Text(label, maxLines = 1) }
