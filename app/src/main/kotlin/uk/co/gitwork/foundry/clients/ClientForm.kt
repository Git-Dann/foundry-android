package uk.co.gitwork.foundry.clients

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.ClientDetail
import uk.co.gitwork.foundry.core.model.ClientDraft
import uk.co.gitwork.foundry.core.model.ClientSummary
import uk.co.gitwork.foundry.core.model.ClientsApi
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ClientMark
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.clientShape

/** Kept through a turn of the phone. The logo is read again from the picture that was chosen. */
private val DraftSaver = listSaver<ClientDraft, String?>(
    save = { listOf(it.name, it.website, it.contactName, it.contactEmail, it.contactPhone, it.city, it.country, it.engagementType) },
    restore = { ClientDraft(it[0]!!, it[1]!!, it[2]!!, it[3]!!, it[4]!!, it[5]!!, it[6]!!, it[7]) },
)

private val engagements = listOf(null, "FIXED_SCOPE", "PHASED", "ROLLING", "RETAINER")
private fun engagementName(type: String?) = when (type) {
    "FIXED_SCOPE" -> "Fixed scope"
    "PHASED" -> "Phased"
    "ROLLING" -> "Rolling"
    "RETAINER" -> "Retainer"
    else -> "Not set"
}

/** A new client. [onMade] opens it. */
@Composable
internal fun NewClientForm(onDismiss: () -> Unit, onMade: (ClientSummary) -> Unit) {
    val app = LocalApp.current
    ClientForm("New client", "Add", null, ClientDraft(), onDismiss) { draft ->
        attempt {
            val made = app.api.send(ClientsApi.add(draft.changes(null))).client
            app.clientBook.refresh()
            onMade(made)
        }
    }
}

/** Changes to one. Only what was changed is sent, so anything set on the web and not shown here stays as it is. */
@Composable
internal fun EditClientForm(record: ClientDetail.Record, onDismiss: () -> Unit, onSave: suspend (ClientDraft, ClientDraft) -> String?) {
    val before = remember(record.id) { ClientDraft(record) }
    ClientForm("Edit client", "Save", record.logoUrl, before, onDismiss) { onSave(it, before) }
}

@Composable
private fun ClientForm(title: String, saveLabel: String, logoUrl: String?, before: ClientDraft, onDismiss: () -> Unit, onSave: suspend (ClientDraft) -> String?) {
    val context = LocalContext.current
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(before) }
    var picked by rememberSaveable { mutableStateOf<Uri?>(null) }
    var logo by remember { mutableStateOf<ClientLogo?>(null) }
    var unreadable by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { if (it != null) picked = it }
    LaunchedEffect(picked) {
        val made = ClientLogo.load(context, picked ?: return@LaunchedEffect)
        if (made == null) { unreadable = true; picked = null } else logo = made
    }

    FormScreen(
        title, saveLabel, onDismiss, edited = draft != before || logo != null, canSave = draft.name.isNotBlank(),
        onSave = { onSave(draft.copy(logo = logo?.dataUrl)) },
    ) {
        Column(
            Modifier.align(Alignment.CenterHorizontally).clip(MaterialTheme.shapes.large)
                .clickable(role = Role.Button) { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }.padding(12.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
        ) {
            val chosen = logo
            when {
                chosen != null -> Image(chosen.image, null, Modifier.size(96.dp).clip(clientShape), contentScale = ContentScale.Crop)
                draft.name.isBlank() && logoUrl == null -> Box(Modifier.size(96.dp).clip(clientShape).background(FoundryTheme.card), Alignment.Center) {
                    Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> ClientMark(draft.name, LocalApp.current.api.absoluteUrl(logoUrl), null, size = 96.dp)
            }
            Text(if (chosen == null && logoUrl == null) "Add logo" else "Change logo", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        val names = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
        TextFieldRow("Name", draft.name, { draft = draft.copy(name = it) }, keyboard = names)
        TextFieldRow("Website", draft.website, { draft = draft.copy(website = it) }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        Spacer(Modifier.height(8.dp))
        ChoiceRow("Engagement", draft.engagementType, engagements, ::engagementName) { draft = draft.copy(engagementType = it) }
        SectionHeader("Main contact")
        TextFieldRow("Name", draft.contactName, { draft = draft.copy(contactName = it) }, keyboard = names)
        TextFieldRow("Email", draft.contactEmail, { draft = draft.copy(contactEmail = it) }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false))
        TextFieldRow("Phone", draft.contactPhone, { draft = draft.copy(contactPhone = it) }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone))
        SectionHeader("Where they are")
        TextFieldRow("City", draft.city, { draft = draft.copy(city = it) }, keyboard = names)
        TextFieldRow("Country", draft.country, { draft = draft.copy(country = it) }, keyboard = names)
        if (saveLabel == "Add") GroupNote("Slack channels and billing details are set on the web.", Modifier.fillMaxWidth())
    }
    if (unreadable) MessageDialog("That picture couldn\u2019t be read", "Try another one.") { unreadable = false }
}
