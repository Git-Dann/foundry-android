package uk.co.gitwork.foundry.portal

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.TaskPriority
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.WikiCardEdit
import uk.co.gitwork.foundry.core.model.WikiCardFeedback
import uk.co.gitwork.foundry.core.model.WikiCardsApi
import uk.co.gitwork.foundry.core.model.WikiPlan
import uk.co.gitwork.foundry.core.model.WikiSignOff
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.ActionMenu
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ChoiceMenu
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DateRow
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.Fact
import uk.co.gitwork.foundry.ui.Facts
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.PictureMenu
import uk.co.gitwork.foundry.ui.PictureViewer
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.wiki.GonePage
import uk.co.gitwork.foundry.wiki.TextCard
import uk.co.gitwork.foundry.wiki.WikiList
import uk.co.gitwork.foundry.wiki.WikiModel
import uk.co.gitwork.foundry.wiki.rememberPicturePicker
import java.time.LocalDate

private const val MOST_PICTURES = 10
private const val MAX_TITLE = 200
private const val MAX_DETAILS = 10_000

internal val WikiPlan.Card.kindTitle: String get() = when (itemType) { "bug" -> "Bug"; "feedback" -> "Feedback"; "subitem" -> "Sub-item"; "feature" -> "Feature"; else -> "Card" }

/** Where it is, and what the client last said about it if that still stands. */
internal fun WikiPlan.Card.standing(lane: String?): String {
    if (waitsOnClient) return "Ready for you to check"
    val said = when (signedOff) {
        WikiSignOff.APPROVED -> "You approved it"
        WikiSignOff.GO_AHEAD -> "You said go ahead".takeIf { status != TaskStatus.DONE && status != TaskStatus.IN_REVIEW }
        WikiSignOff.CHANGES -> "You asked for changes".takeIf { status != TaskStatus.DONE }
        else -> null
    }
    return listOfNotNull(lane, said).joinToString(" \u00B7 ")
}

/** One of the client's cards: what it is and how it stands, the conversation, and their yes or not yet at the foot. */
@Composable
fun PortalCardPage(model: WikiModel, id: String) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val plan = model.plan.valueOrNull
    val card = plan?.card(id)
    var editing by rememberSaveable { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var pictureFor by remember { mutableStateOf<String?>(null) }
    val pick = rememberPicturePicker({ failure = it }) { jpeg -> model.now { addCardPicture(id, jpeg) } }
    LaunchedEffect(model, id) {
        if (model.plan.valueOrNull == null) model.loadPlan()
        if (model.plan.valueOrNull?.card(id)?.isClients == true) { model.readCard(id); model.loadThread(id) }
    }
    if (plan != null && (card == null || !card.isClients)) return GonePage("Card")

    DetailPage(
        card?.kindTitle ?: "Card", navigator::back,
        actions = {
            if (card != null) Box {
                val isDone = card.status == TaskStatus.DONE
                OverflowMenu(listOfNotNull(
                    MenuAction(card.yes.title, Icons.Rounded.ThumbUp) { model.now { say(id, card.yes, "") } }.takeIf { card.signedOff != card.yes && !card.waitsOnClient },
                    MenuAction(WikiSignOff.COMPLETED.title, Icons.Rounded.TaskAlt) { model.now { say(id, WikiSignOff.COMPLETED, "") } }.takeIf { !isDone },
                    MenuAction("Move to\u2026", Icons.Rounded.SwapHoriz, group = 1) { moving = true },
                    if (card.hidden == true) MenuAction("Show on the Timeline", Icons.Rounded.Visibility, group = 1) { model.now { hideCard(id, false) } }
                    else MenuAction("Hide from the Timeline", Icons.Rounded.VisibilityOff, group = 1) { model.now { hideCard(id, true) } },
                    MenuAction("Edit", Icons.Rounded.Edit, group = 1) { editing = true },
                    MenuAction("Add a picture", Icons.Rounded.AddPhotoAlternate, group = 1) { pick.open() }.takeIf { card.images.size < MOST_PICTURES },
                    MenuAction("Delete", Icons.Rounded.Delete, destructive = true, group = 2) { deleting = true },
                ))
                PictureMenu(pick)
                val now = plan.laneOf(id)
                ChoiceMenu(moving, { moving = false }, now, plan.lanes, { it.label }) { if (it.key != now?.key) model.now { moveCard(id, it.key) } }
            }
        },
        bottomBar = { if (card != null) SayBar(model, card) { scope.launch { list.animateScrollToItem(Int.MAX_VALUE / 2) } } },
    ) { padding ->
        LoadableContent(model.plan, { scope.launch { model.loadPlan() } }, Modifier.padding(padding)) {
            if (card == null) return@LoadableContent
            WikiList(padding, { model.loadPlan(); model.readCard(id); model.loadThread(id) }, state = list) {
                item("card") {
                    TextCard {
                        Text(card.title, style = MaterialTheme.typography.titleLarge)
                        Text(
                            card.standing(plan?.laneOf(id)?.label), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge,
                            color = if (card.waitsOnClient) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        card.description?.ifBlank { null }?.let { MarkdownText(it, Modifier.padding(top = 12.dp)) }
                        card.progress?.takeIf { it.linked > 0 }?.let { Text("${it.done} of ${it.linked} ${if (it.linked == 1) "task" else "tasks"} done", Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (card.images.isNotEmpty()) item("pictures") {
                    // Off the edge of the page, so it's plain there are more.
                    Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = PageMargin), Arrangement.spacedBy(8.dp)) {
                        card.images.forEachIndexed { index, image ->
                            Box {
                                var removing by remember { mutableStateOf<String?>(null) }
                                val path = WikiCardsApi.image(model.door, id, image)
                                AsyncImage(
                                    app.api.absoluteUrl(path), "Picture ${index + 1} of ${card.images.size}",
                                    Modifier.height(180.dp).widthIn(min = 96.dp, max = 320.dp).clip(MaterialTheme.shapes.large)
                                        .combinedClickable(onLongClickLabel = "Picture options", onLongClick = { pictureFor = image }, onClickLabel = "Open full screen") { viewing = path },
                                    contentScale = ContentScale.Crop,
                                )
                                ActionMenu(pictureFor == image, { pictureFor = null }, listOf(MenuAction("Remove picture", Icons.Rounded.Delete, destructive = true) { removing = image }))
                                if (removing == image) ConfirmDialog("Remove this picture?", "It goes for everyone.", "Remove", onDismiss = { removing = null }) { removing = null; model.now { deleteCardPicture(id, image) } }
                            }
                        }
                    }
                }
                header("Details")
                item("facts") {
                    val due = card.dueDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    Column {
                        Facts(listOf(
                            Fact("Release", card.release?.let { ref -> plan?.releases?.firstOrNull { it.id == ref.id }?.label ?: ref.label } ?: "None"), Fact("Due", due?.let(Dates::full)),
                            Fact("Priority", card.priority?.let(::capital)), Fact("Working on it", card.people?.joinToString(", ")?.ifEmpty { null }),
                        ))
                    }
                }
                card.acceptanceCriteria?.ifBlank { null }?.let { words ->
                    header("Done when")
                    item("criteria") { TextCard { MarkdownText(words) } }
                }
                if (card.subtasks.isNotEmpty()) {
                    header("Checklist, ${card.subtasks.count { it.done }} of ${card.subtasks.size}", "checklist")
                    group(card.subtasks.withIndex().toList(), { "step:${it.index}" }) { (_, step), position ->
                        GroupRow(step.title, position = position, leading = {
                            Icon(
                                if (step.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (step.done) "Done" else "Not done",
                                tint = if (step.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        })
                    }
                }
                val thread = model.threads[id].orEmpty()
                header(if (thread.isEmpty()) "Nothing said yet" else "Conversation", "conversation")
                group(thread, { it.id }) { entry, position -> EntryRow(entry, position, Modifier.animateItem()) }
            }
        }
    }

    viewing?.let { path -> PictureViewer(app.api.absoluteUrl(path).orEmpty(), "Picture", path) { viewing = null } }
    if (editing && card != null) CardEditForm(model, plan, card) { editing = false }
    if (deleting) ConfirmDialog("Delete this card?", "It comes off the Plan for you and the team.", "Delete", onDismiss = { deleting = false }) {
        deleting = false
        model.now { deleteCard(id) }
        navigator.back()
    }
    failure?.let { MessageDialog("That didn\u2019t work", it) { failure = null } }
}

private fun capital(text: String) = text.lowercase().replaceFirstChar(Char::uppercase)

/** Words, a decision with or without them, or a quiet line for something the board wrote down itself. */
@Composable
private fun EntryRow(entry: WikiCardFeedback, position: RowPosition, modifier: Modifier) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val at = entry.createdAt?.let(Dates::ago)
    if (entry.kind == "change") return GroupRow(modifier, position) {
        Text(listOfNotNull(entry.body?.ifBlank { null } ?: "Changed", entry.authorName, at).joinToString(" \u00B7 "), style = MaterialTheme.typography.bodySmall, color = quiet)
    }
    val decision = when (entry.kind) { "approved" -> "Approved" to FoundryTheme.severity.success; "go_ahead" -> "Said go ahead" to FoundryTheme.severity.success; "changes_requested" -> "Asked for changes" to FoundryTheme.severity.warning; else -> null }
    GroupRow(modifier, position, leading = { Avatar(entry.authorName, null) }) {
        Column {
            Text(entry.authorName, style = MaterialTheme.typography.titleSmall)
            Text(listOfNotNull(if (entry.isClient) null else "Gitwork", at).joinToString(" \u00B7 "), style = MaterialTheme.typography.bodySmall, color = quiet)
            decision?.let { (words, colour) -> Text(words, Modifier.padding(top = 4.dp), color = colour, style = MaterialTheme.typography.labelLarge) }
            entry.body?.ifBlank { null }?.let { MarkdownText(it, Modifier.padding(top = 4.dp)) }
        }
    }
}

/** The client's decision when one is wanted, over a box for words. Asking for changes takes the words with it. */
@Composable
private fun SayBar(model: WikiModel, card: WikiPlan.Card, onSaid: () -> Unit) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val focus = remember { FocusRequester() }
    var words by rememberSaveable { mutableStateOf("") }
    var changing by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf<WikiSignOff?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    fun say(kind: WikiSignOff) {
        if (sending != null) return
        sending = kind
        scope.launch {
            failure = model.say(card.id, kind, words)
            sending = null
            if (failure == null) { words = ""; changing = false; haptics.performHapticFeedback(HapticFeedbackType.Confirm); onSaid() }
        }
    }
    val idle = sending == null
    Surface(
        Modifier.background(FoundryTheme.page).navigationBarsPadding().imePadding().fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp),
        MaterialTheme.shapes.extraLarge, FoundryTheme.card,
    ) {
        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())) {
            val asksToStart = card.yes == WikiSignOff.GO_AHEAD && card.signedOff == null && (card.status == TaskStatus.BACKLOG || card.status == TaskStatus.TODO) && words.isEmpty()
            if (!changing && (card.waitsOnClient || asksToStart)) Row(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                val yes = if (card.waitsOnClient) WikiSignOff.APPROVED else WikiSignOff.GO_AHEAD
                Button({ say(yes) }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp), enabled = idle) { if (sending == yes) LoadingIndicator(Modifier.size(24.dp)) else Text(yes.title) }
                if (card.waitsOnClient) FilledTonalButton(
                    { if (words.isBlank()) changing = true else say(WikiSignOff.CHANGES) }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp), enabled = idle, colors = ButtonDefaults.filledTonalButtonColors(),
                ) { Text(WikiSignOff.CHANGES.title) }
            }
            LaunchedEffect(changing) { if (changing) focus.requestFocus() }
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (changing) IconButton({ changing = false }) { Icon(Icons.Rounded.Close, "Cancel") }
                TextField(
                    words, { words = it }, Modifier.weight(1f).focusRequester(focus), placeholder = { Text(if (changing) "What needs changing?" else "Add a comment") }, maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), isError = words.length > WikiSignOff.MAX_WORDS,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, errorContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                val kind = if (changing) WikiSignOff.CHANGES else WikiSignOff.COMMENT
                FilledIconButton({ say(kind) }, IconButtonDefaults.shapes(), enabled = idle && words.isNotBlank() && words.length <= WikiSignOff.MAX_WORDS) {
                    if (sending == kind) LoadingIndicator(Modifier.size(24.dp)) else Icon(Icons.Rounded.ArrowUpward, "Send")
                }
            }
        }
    }
    failure?.let { MessageDialog("That didn\u2019t send", it) { failure = null } }
}

/** Only what's changed is sent, so it can't undo what the team changed meanwhile. */
@Composable
private fun CardEditForm(model: WikiModel, plan: WikiPlan, card: WikiPlan.Card, onDismiss: () -> Unit) {
    val wasDue = remember { card.dueDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() } }
    var title by rememberSaveable { mutableStateOf(card.title) }
    var details by rememberSaveable { mutableStateOf(card.description.orEmpty()) }
    var release by rememberSaveable { mutableStateOf(card.release?.id) }
    var priority by rememberSaveable { mutableStateOf(card.priority) }
    var due by rememberSaveable { mutableStateOf(wasDue) }
    fun <T : Any> changed(now: T?, was: T?): FieldChange<T>? = if (now == was) null else if (now == null) FieldChange.clear else FieldChange(now)
    val edit = WikiCardEdit(
        title = title.trim().takeIf { it != card.title }, priority = priority.takeIf { it != card.priority },
        description = changed(details.trim().ifEmpty { null }, card.description?.ifEmpty { null }),
        release = changed(release, card.release?.id), due = changed(due?.toString(), wasDue?.toString()),
    )
    FormScreen(
        "Edit card", "Save", onDismiss, edited = !edit.isEmpty, canSave = title.isNotBlank() && title.length <= MAX_TITLE && details.length <= MAX_DETAILS,
        onSave = { model.editCard(card.id, edit) ?: model.readCard(card.id) },
    ) {
        TextFieldRow("Title", title, { title = it }, singleLine = false, isError = title.length > MAX_TITLE, supporting = if (title.length > MAX_TITLE) "Keep it under $MAX_TITLE characters." else null)
        TextFieldRow("Details", details, { details = it }, singleLine = false, minLines = 3, isError = details.length > MAX_DETAILS, supporting = if (details.length > MAX_DETAILS) "Keep it under 10,000 characters." else null)
        ChoiceRow("Release", release, listOf(null) + plan.releases.map { it.id }, { id -> plan.releases.firstOrNull { it.id == id }?.label ?: "None" }, RowPosition(0, 3)) { release = it }
        ChoiceRow("Priority", priority, TaskPriority.entries.map { it.name }, { it?.let(::capital) ?: "None" }, RowPosition(1, 3)) { priority = it }
        DateRow("Due", due, RowPosition(2, 3), onClear = { due = null }) { due = it }
        GroupNote("The team is told what you changed.")
    }
}
