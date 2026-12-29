package uk.co.gitwork.foundry.wiki

import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.shell.PortalWebRoute
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.material3.TextButton
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiAnswer
import uk.co.gitwork.foundry.core.model.WikiFiles
import uk.co.gitwork.foundry.core.model.WikiLaunchpad
import uk.co.gitwork.foundry.core.model.WikiLaunchpad.Status
import uk.co.gitwork.foundry.core.model.WikiLaunchpadNewItem
import uk.co.gitwork.foundry.core.model.WikiLaunchpadPatch
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.rememberFileOpener

/** Whether anything is still to come. Bank details and plain text stay on the web, so nothing here waits on them. */
private fun WikiLaunchpad.isSettled(field: WikiLaunchpad.Field): Boolean = when {
    field.isRequirement -> state(field).status != Status.NEEDED
    field.isQuestion -> answers[field.id]?.isBlank == false
    field.isDoc -> docs.firstOrNull { it.docKey == field.docKey }?.isApproved == true
    else -> true
}

/** What Gitwork needs from the client: each part of the kit, with what's settled put away. */
@Composable
fun LaunchpadPage(model: WikiModel, wiki: ClientWiki) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
    val kit = wiki.launchpad?.takeIf { it.assigned }
    // The team decides what's asked for; anyone who can answer ticks, answers and sends files.
    val adds = model.rights.manages
    val edits = model.rights.answers
    var showsSettled by rememberSaveable { mutableStateOf(false) }
    var item by rememberSaveable { mutableStateOf<String?>(null) }
    var question by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val fields = kit?.shownModules.orEmpty().flatMap { it.fields }
    val asks = fields.filter { it.isRequirement || it.isQuestion || it.isDoc }
    val anySettled = kit != null && asks.any(kit::isSettled)

    DetailPage(
        "Launchpad", navigator::back,
        actions = {
            if (anySettled) OverflowMenu(listOf(
                MenuAction(if (showsSettled) "Hide completed" else "Show completed", if (showsSettled) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility) { showsSettled = !showsSettled },
            ))
        },
        floatingActionButton = { if (adds && kit != null) AddButton("Add item") { adding = true } },
    ) { padding ->
        WikiList(
            padding, { model.load() }, adds && kit != null,
            empty = if (model.isClient) {
                if (kit == null) "Nothing here yet" to "What the team needs from you will appear here."
                else if (asks.isEmpty()) "Nothing needed" to "The team has everything it needs." else null
            } else if (kit == null) "Nothing set up yet" to "Choose a Launchpad template for ${wiki.clientName} on the web."
            else if (asks.isEmpty()) "Nothing needed" to "Add what you need from ${wiki.clientName}." else null,
        ) {
            if (kit == null) return@WikiList
            val (settled, total) = kit.progress
            if (total > 0) item("progress") {
                TextCard(Modifier.semantics(mergeDescendants = true) {}) {
                    RingRow(settled.toFloat() / total, size = 96.dp) {
                        Text(if (settled == total) "Everything\u2019s in" else "${total - settled} still needed", style = MaterialTheme.typography.titleLargeEmphasized)
                        Text("$settled of $total in", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            kit.shownModules.forEach { (module, fields) ->
                val shown = fields.filter { field ->
                    (showsSettled || !kit.isSettled(field)) && (field.isRequirement || field.isQuestion || field.type == "bank_details" || kit.docs.any { field.isDoc && it.docKey == field.docKey })
                }
                if (shown.isEmpty()) return@forEach
                header(module.title, "module:${module.id}")
                group(shown, { it.id }) { field, position ->
                    val row = Modifier.animateItem()
                    val doc = kit.docs.firstOrNull { field.isDoc && it.docKey == field.docKey }
                    if (field.isRequirement) RequirementRow(kit, field, position, row, onToggle = if (!edits) null else ({ provided ->
                        haptics.performHapticFeedback(if (provided) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                        model.now { setItem(field.id, WikiLaunchpadPatch(status = if (provided) Status.PROVIDED else Status.NEEDED)) }
                    })) { item = field.id }
                    else if (field.isQuestion) {
                        val answer = kit.answers[field.id]?.takeIf { !it.isBlank }?.words(field.options)
                        GroupRow(
                            row, position, onClick = if (edits) ({ question = field.id }) else null,
                            supporting = { Text(answer ?: if (edits) "Add an answer" else "Not answered", color = if (answer == null && edits) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) },
                        ) { Text(field.label) }
                    } else if (doc != null) GroupRow(
                        doc.title, row, position, trailing = { RowValue(if (doc.isApproved) "Approved" else if (doc.status == "EDITED") "Edited" else "Draft") },
                    ) { navigator.open(WikiPageRoute(model.slug, WikiSectionId.LAUNCHPAD, doc.docKey)) }
                    else GroupRow(field.label, row, position, supporting = "Filled in on the web", trailing = { WebArrow() }) {
                        if (model.isClient) navigator.open(PortalWebRoute(WikiSectionId.LAUNCHPAD)) else openWeb(context, model.webUrl(WikiSectionId.LAUNCHPAD.id))
                    }
                }
            }
        }
    }
    fields.firstOrNull { it.id == item }?.let { ItemForm(model, wiki, it) { item = null } }
    fields.firstOrNull { it.id == question }?.let { AnswerForm(model, wiki, it) { question = null } }
    if (adding && kit != null) NewItemForm(model, kit) { adding = false }
}

/** A legal draft from the kit, to read. */
@Composable
fun LaunchpadDocPage(model: WikiModel, wiki: ClientWiki, key: String) {
    val doc = wiki.launchpad?.docs?.firstOrNull { it.docKey == key } ?: return GonePage("Document")
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) DocForm(model, doc) { editing = false }
    val note = if (model.isClient) "A starting point. Have your own lawyer read it before you use it." else "A starting point for the client\u2019s own lawyer."
    ReaderPage(doc.title, doc.body.orEmpty(), note, if (model.isClient) null else model.webUrl(WikiSectionId.LAUNCHPAD.id)) {
        if (!model.rights.answers) return@ReaderPage
        IconButton({ editing = true }) { Icon(Icons.Rounded.Edit, "Edit") }
        if (doc.isApproved) {
            Text("Approved", Modifier.padding(horizontal = 8.dp), FoundryTheme.severity.success, style = MaterialTheme.typography.labelLarge)
            OverflowMenu(listOf(MenuAction("Take approval back") { model.now { approveDoc(key, false) } }))
        }
        else Button({ model.now { approveDoc(key, true) } }, Modifier.padding(end = 12.dp)) { Text("Approve") }
    }
}

/** The document in their own words. Its title is the kit's. */
@Composable
private fun DocForm(model: WikiModel, doc: WikiLaunchpad.Doc, onDismiss: () -> Unit) {
    val was = rememberSaveable { doc.body.orEmpty() }
    var words by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(was)) }
    FormScreen(doc.title, "Save", onDismiss, edited = words.text != was, canSave = words.text != was, onSave = { model.editDoc(doc.docKey, words.text) }) {
        MarkdownEditor(words) { words = it }
    }
}

/** A circle to tick, what's needed, and what has come in for it. */
@Composable
private fun RequirementRow(
    kit: WikiLaunchpad, field: WikiLaunchpad.Field, position: RowPosition, modifier: Modifier, onToggle: ((Boolean) -> Unit)?, onClick: () -> Unit,
) {
    val state = kit.state(field)
    val files = state.files.orEmpty()
    val detail = when {
        state.status == Status.NOT_NEEDED -> "Not needed"
        files.size == 1 -> files[0].filename
        files.isNotEmpty() -> "${files.size} files"
        !state.link.isNullOrBlank() -> hostOf(state.link.orEmpty())
        else -> if (kit.fromClient(field)) null else "The team is on this"
    }
    val (icon, colour) = when (state.status) {
        Status.NEEDED -> Icons.Rounded.RadioButtonUnchecked to MaterialTheme.colorScheme.onSurfaceVariant
        Status.PROVIDED -> Icons.Rounded.CheckCircle to MaterialTheme.colorScheme.primary
        Status.NOT_NEEDED -> Icons.Rounded.RemoveCircleOutline to MaterialTheme.colorScheme.onSurfaceVariant
    }
    GroupRow(
        field.label, modifier.semantics { stateDescription = state.status.title }, position, supporting = detail, titleLines = 4,
        leading = {
            if (onToggle == null) Icon(icon, null, tint = colour)
            else IconToggleButton(state.status != Status.NEEDED, onToggle) { Icon(icon, if (state.status == Status.NEEDED) "Mark provided" else "Mark needed", tint = colour) }
        },
        onClick = onClick,
    )
}

@Composable
private fun Asked(field: WikiLaunchpad.Field) = SectionHeader(field.label).also {
    (field.helper ?: field.hint)?.ifBlank { null }?.let { GroupNote(it) }
}

/** Where a requirement stands, the link or files that came in for it, and a note. */
@Composable
private fun ItemForm(model: WikiModel, wiki: ClientWiki, field: WikiLaunchpad.Field, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val opener = rememberFileOpener()
    val edits = model.rights.answers
    val state = wiki.launchpad?.state(field) ?: WikiLaunchpad.ItemState.untouched(field.id)
    var status by rememberSaveable { mutableStateOf(state.status) }
    var link by rememberSaveable { mutableStateOf(state.link.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(state.note.orEmpty()) }
    var uploading by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val address = webAddress(link)
    // Only what changed: a link on its own ticks the item off, as on the web.
    val patch = WikiLaunchpadPatch(
        status.takeIf { it != state.status }, address.orEmpty().takeIf { it != state.link.orEmpty() }, note.trim().takeIf { it != state.note.orEmpty() },
    )
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            uploading = true
            val chosen = chosenFile(context, uri)
            failure = if (chosen == null) "That file couldn\u2019t be read, or it\u2019s bigger than 10 MB." else model.uploadFile(field.id, chosen.data, chosen.name, chosen.type)
            if (failure == null) model.wiki?.launchpad?.state(field)?.let { status = it.status }
            uploading = false
        }
    }
    FormScreen(
        if (model.isClient) "Needed from you" else "Requirement", "Save", onDismiss, edited = edits && patch != WikiLaunchpadPatch(), canSave = edits && (link.isBlank() || address != null),
        onSave = { if (patch == WikiLaunchpadPatch()) null else model.setItem(field.id, patch) },
    ) {
        Asked(field)
        ChoiceRow("Status", status, Status.entries, { it.title }, enabled = edits) { status = it }
        TextFieldRow(
            "Link", link, { link = it }, enabled = edits, isError = link.isNotBlank() && address == null,
            keyboard = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        )
        if (address != null) GroupRow("Open link", trailing = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }) { openWeb(context, address) }
        TextFieldRow("Note", note, { note = it }, enabled = edits, singleLine = false, minLines = 2)
        val files = state.files.orEmpty()
        val rows = files.size + if (edits) 1 else 0
        if (rows > 0) SectionHeader("Files")
        files.forEachIndexed { index, file ->
            val path = WikiFiles.launchpadFile(model.door, field.id, file.id)
            GroupRow(
                file.filename, position = RowPosition(index, rows), supporting = file.uploadedByName?.let { "From $it" },
                trailing = if (opener.busy == path) { { LoadingIndicator(Modifier.size(24.dp)) } } else null,
            ) { opener.open(path, file.filename) }
        }
        if (edits) {
            GroupRow(
                "Add a file", position = RowPosition(rows - 1, rows), enabled = !uploading,
                leading = { if (uploading) LoadingIndicator(Modifier.size(24.dp)) else Icon(Icons.Rounded.UploadFile, null) },
            ) { picker.launch(arrayOf("*/*")) }
            GroupNote("Up to 10 MB each. Files are saved as soon as they\u2019re added.")
            if (field.custom == true && model.rights.manages) GroupRow(
                leading = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) }, onClick = { removing = true },
            ) { Text("Remove item", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (removing) ConfirmDialog("Remove this item?", "It goes from ${model.name}\u2019s Launchpad too, with anything added to it.", "Remove", onDismiss = { removing = false }) {
        removing = false
        scope.launch { failure = model.deleteItem(field.id); if (failure == null) onDismiss() }
    }
    failure?.let { MessageDialog("That didn\u2019t save", it) { failure = null } }
}

private class ChosenFile(val data: ByteArray, val name: String, val type: String)

/** A file from the phone's own picker, read once, or null when it's over 10 MB or can't be read. */
private suspend fun chosenFile(context: Context, uri: Uri): ChosenFile? = withContext(Dispatchers.IO) {
    val files = context.contentResolver
    try {
        val (name, size) = files.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) to it.getLong(1) else null
        } ?: (null to 0L)
        if (size > MAX_FILE) return@withContext null
        // Some providers don't say how big a file is, so never read past the limit either.
        val data = files.openInputStream(uri)?.use { it.readUpTo(MAX_FILE + 1) } ?: return@withContext null
        if (data.size > MAX_FILE) null else ChosenFile(data, name ?: "File", files.getType(uri) ?: "application/octet-stream")
    } catch (_: IOException) { null } catch (_: SecurityException) { null }
}

private const val MAX_FILE = 10_000_000

/** `readNBytes`, which Android 12 doesn't have. */
internal fun InputStream.readUpTo(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val piece = ByteArray(DEFAULT_BUFFER_SIZE)
    while (out.size() < limit) {
        val n = read(piece, 0, minOf(piece.size, limit - out.size()))
        if (n < 0) break
        out.write(piece, 0, n)
    }
    return out.toByteArray()
}

/** One question from the kit, asked the way its answer needs. */
@Composable
private fun AnswerForm(model: WikiModel, wiki: ClientWiki, field: WikiLaunchpad.Field, onDismiss: () -> Unit) {
    val before = remember { wiki.launchpad?.answers?.get(field.id) }
    val options = field.options.orEmpty()
    var text by rememberSaveable { mutableStateOf(when (before) { is WikiAnswer.Text -> before.value; is WikiAnswer.Number -> before.words(null).replace(",", ""); else -> "" }) }
    var chosen by rememberSaveable { mutableStateOf((before as? WikiAnswer.Choices)?.values.orEmpty()) }
    var flag by rememberSaveable { mutableStateOf((before as? WikiAnswer.Flag)?.value == true) }
    val answer = when (field.type) {
        "checkbox" -> WikiAnswer.Flag(flag)
        // In the order they're offered, not the order they were tapped.
        "multiselect" -> WikiAnswer.Choices(options.map { it.id }.filter { it in chosen })
        "link" -> WikiAnswer.Text(webAddress(text).orEmpty())
        else -> WikiAnswer.Text(text.trim())
    }
    val badLink = field.type == "link" && text.isNotBlank() && webAddress(text) == null
    FormScreen("Answer", "Save", onDismiss, edited = answer != before && !(before == null && answer.isBlank), canSave = !badLink, onSave = { model.answer(field.id, answer) }) {
        Asked(field)
        when (field.type) {
            "select" -> options.forEachIndexed { index, option ->
                GroupRow(option.label, position = RowPosition(index, options.size), leading = { RadioButton(text == option.id, { text = option.id }) }) { text = option.id }
            }
            "multiselect" -> options.forEachIndexed { index, option ->
                val on = option.id in chosen
                val toggle = { chosen = if (on) chosen - option.id else chosen + option.id }
                GroupRow(option.label, position = RowPosition(index, options.size), leading = { Checkbox(on, { toggle() }) }, onClick = toggle)
            }
            "checkbox" -> SwitchRow("Yes", flag) { flag = it }
            else -> {
                val keyboard = when (field.type) {
                    "email" -> KeyboardType.Email
                    "phone" -> KeyboardType.Phone
                    "url", "link" -> KeyboardType.Uri
                    "number" -> KeyboardType.Decimal
                    else -> KeyboardType.Text
                }
                val prose = keyboard == KeyboardType.Text
                TextFieldRow(
                    "Answer", text, { text = it }, placeholder = field.placeholder, isError = badLink, singleLine = field.type != "long_text", minLines = if (field.type == "long_text") 4 else 1,
                    keyboard = KeyboardOptions(if (prose) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, autoCorrectEnabled = prose, keyboardType = keyboard),
                )
            }
        }
    }
}

/** A requirement only this client has. */
@Composable
private fun NewItemForm(model: WikiModel, kit: WikiLaunchpad, onDismiss: () -> Unit) {
    val modules = kit.modules.filter { it.alwaysOn == true || it.id in kit.enabledModules }
    var label by rememberSaveable { mutableStateOf("") }
    var helper by rememberSaveable { mutableStateOf("") }
    var moduleId by rememberSaveable { mutableStateOf(modules.firstOrNull()?.id) }
    var fromClient by rememberSaveable { mutableStateOf(true) }
    val module = modules.firstOrNull { it.id == moduleId }
    FormScreen(
        "New item", "Add", onDismiss, edited = label.isNotBlank() || helper.isNotBlank(), canSave = label.isNotBlank() && label.length <= 200 && module != null,
        onSave = { model.addItem(WikiLaunchpadNewItem(moduleId.orEmpty(), label.trim(), helper.trim().ifEmpty { null }, fromClient)) },
    ) {
        TextFieldRow("What you need", label, { label = it }, singleLine = false, isError = label.length > 200, supporting = if (label.length > 200) "Keep it under 200 characters." else null)
        TextFieldRow("Why, or how to find it", helper, { helper = it }, singleLine = false, minLines = 2)
        Column(Modifier.padding(top = 8.dp)) {
            if (module != null) ChoiceRow("Section", module, modules, { it.title }, RowPosition(0, 2)) { moduleId = it.id }
            SwitchRow("From the client", fromClient, RowPosition(1, 2)) { fromClient = it }
        }
        GroupNote("Only ${model.name} gets this item.")
    }
}
