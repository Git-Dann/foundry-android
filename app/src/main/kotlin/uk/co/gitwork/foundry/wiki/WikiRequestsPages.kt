package uk.co.gitwork.foundry.wiki

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.TaskMentions
import uk.co.gitwork.foundry.core.model.TaskPriority
import uk.co.gitwork.foundry.core.model.WikiFiles
import uk.co.gitwork.foundry.core.model.WikiMentionable
import uk.co.gitwork.foundry.core.model.WikiRequestDraft
import uk.co.gitwork.foundry.core.model.WikiRequestStatus
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.model.chosenStatus
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.core.text.Markdown
import uk.co.gitwork.foundry.core.text.preview
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.Fact
import uk.co.gitwork.foundry.ui.Facts
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.MarkdownText
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.PictureMenu
import uk.co.gitwork.foundry.ui.PictureViewer
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SwipeAction
import uk.co.gitwork.foundry.ui.SwipeRow
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group
import uk.co.gitwork.foundry.ui.header
import uk.co.gitwork.foundry.ui.shareText

/** What's waiting on the client, then the open requests, then the finished ones folded away. */
@Composable
fun RequestsPage(model: WikiModel, wiki: ClientWiki) {
    val navigator = LocalNavigator.current
    var adding by rememberSaveable { mutableStateOf(false) }
    var showsFinished by rememberSaveable { mutableStateOf(false) }
    val (answered, waiting) = wiki.blockers.partition { it.isAnswered }
    val (open, finished) = wiki.requests.sortedByDescending { it.updatedAt ?: it.createdAt ?: Instant.MIN }.partition { it.isOpen }
    fun open(request: ClientWiki.Request) = navigator.open(WikiPageRoute(model.slug, WikiSectionId.INTAKE, request.id))
    DetailPage("Requests", navigator::back, floatingActionButton = { AddButton("New request") { adding = true } }) { padding ->
        WikiList(
            padding, { model.load() }, button = true,
            empty = if (wiki.requests.isEmpty() && wiki.blockers.isEmpty()) "No requests" to "Bugs, feedback and requests raised in the wiki appear here." else null,
        ) {
            if (open.isNotEmpty()) item("open") {
                TextCard(Modifier.semantics(mergeDescendants = true) {}) {
                    Text("${open.size} open", style = MaterialTheme.typography.titleLargeEmphasized)
                    val stages = open.groupBy { it.stageTitle }.entries.sortedBy { stageOrder.indexOf(it.key) }.map { (title, like) -> Share(title.lowercase(), like.size, stageColour(like.first().stage)) }
                    if (stages.size > 1) Shares(stages, Modifier.padding(top = 16.dp))
                }
            }
            if (waiting.isNotEmpty()) {
                header("Waiting on ${wiki.clientName}")
                group(waiting, { "waiting:${it.id}" }) { blocker, position -> BlockerRow(blocker, position) }
                item("waiting-note") { GroupNote("Questions the developers need answered before they can carry on.") }
            }
            if (open.isNotEmpty()) header("Open")
            items(open, { it.id }) { request ->
                val deal = SwipeAction("Dealt with", Icons.Rounded.Check) { model.now { setRequest(request, WikiRequestStatus.DEALT_WITH) } }
                Box(Modifier.animateItem().padding(bottom = 8.dp)) {
                    SwipeRow(RowPosition.Only, end = deal) { RequestCard(request, MenuAction(deal.label, deal.icon, run = deal.run)) { open(request) } }
                }
            }
            val done = finished.size + answered.size
            if (done > 0) {
                header("Finished")
                item("fold") { FoldRow("$done done and answered", showsFinished, RowPosition(0, if (showsFinished) done + 1 else 1)) { showsFinished = !showsFinished } }
            }
            if (showsFinished) {
                group(answered, { "answered:${it.id}" }) { blocker, position -> BlockerRow(blocker, RowPosition(position.index + 1, done + 1), Modifier.animateItem()) }
                group(finished, { it.id }) { request, position ->
                    RequestRow(request, RowPosition(position.index + 1 + answered.size, done + 1), Modifier.animateItem()) { open(request) }
                }
            }
        }
    }
    if (adding) RequestForm(model, wiki) { adding = false }
}

private val stageOrder = listOf("New", "Reviewing", "Scheduled", "In progress", "In review")

/** What was asked, the start of why, where it has got to, and whether anyone has replied. */
@Composable
private fun RequestCard(request: ClientWiki.Request, deal: MenuAction, onClick: () -> Unit) = WikiCard(Modifier.acrossPage(), onClick, listOf(deal)) {
    val about = Markdown.preview(request.description.orEmpty())
    Text(request.title, style = MaterialTheme.typography.titleMedium)
    if (about.isNotEmpty()) Text(about, Modifier.padding(top = 2.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Status(listOfNotNull(request.stageTitle, request.typeTitle).joinToString(" \u00B7 "), stageColour(request.stage), Modifier.weight(1f, fill = false))
        if (request.thread.isNotEmpty()) Replies(request.thread.size)
    }
}

@Composable
private fun Replies(count: Int) = Row(Modifier.semantics(mergeDescendants = true) { contentDescription = if (count == 1) "1 reply" else "$count replies" }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
    Icon(Icons.AutoMirrored.Rounded.Chat, null, Modifier.size(16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    Text("$count", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

/** A finished one, in the list folded away: what it was and how it ended. */
@Composable
private fun RequestRow(request: ClientWiki.Request, position: RowPosition, modifier: Modifier = Modifier, onClick: () -> Unit) = GroupRow(
    modifier, position, supporting = { StatusLine(request.stageTitle, stageColour(request.stage), request.typeTitle) },
    trailing = if (request.thread.isEmpty()) null else { { Replies(request.thread.size) } }, onClick = onClick,
) { Text(request.title) }

@Composable
private fun stageColour(stage: String?): Color = when (stage?.uppercase()) {
    null, "NEW" -> MaterialTheme.colorScheme.secondary
    "IN_PROGRESS", "IN_REVIEW" -> MaterialTheme.colorScheme.primary
    "SCHEDULED" -> MaterialTheme.colorScheme.tertiary
    "REVIEWING" -> FoundryTheme.severity.warning
    "DONE" -> FoundryTheme.severity.success
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** A developer's question to the client and, once given, the answer. */
@Composable
private fun BlockerRow(blocker: ClientWiki.Blocker, position: RowPosition, modifier: Modifier = Modifier) = GroupRow(
    modifier, position,
    supporting = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!blocker.blockedReason.isNullOrBlank()) Text(blocker.blockedReason.orEmpty())
            if (blocker.isAnswered) StatusLine("Answered", FoundryTheme.severity.success, blocker.blockedResponse, lines = 8)
            else blocker.blockedAt?.let { StatusLine("Waiting since ${day(it)}", FoundryTheme.severity.warning) }
        }
    },
) { Text(blocker.title) }

/** What was asked, what's to be done with it, its details, then the conversation, oldest first. */
@Composable
fun RequestPage(model: WikiModel, wiki: ClientWiki, id: String) {
    val request = wiki.requests.firstOrNull { it.id == id } ?: return GonePage("Request")
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var promoting by remember { mutableStateOf(false) }
    var asksToPromote by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    DetailPage(
        "Request", navigator::back,
        actions = {
            OverflowMenu(buildList {
                add(MenuAction("Share", Icons.Rounded.Share) { shareText(context, model.webUrl(WikiSectionId.INTAKE.id), request.title) })
                if (model.rights.writes) add(MenuAction("Delete request", Icons.Rounded.Delete, destructive = true) { deleting = true })
            })
        },
        bottomBar = { ReplyBar(model, id) { scope.launch { list.animateScrollToItem(Int.MAX_VALUE / 2) } } },
    ) { padding ->
        WikiList(padding, { model.load() }, state = list) {
            item("request") {
                TextCard {
                    Text(request.title, style = MaterialTheme.typography.titleLarge)
                    // How far the task has got. Before it's one, Status below says it.
                    if (request.isTask) Text(request.stageTitle, Modifier.padding(top = 4.dp), color = stageColour(request.stage))
                    if (!request.description.isNullOrBlank()) MarkdownText(request.description.orEmpty(), Modifier.padding(top = 12.dp))
                    if (request.hasImage == true) Attached(WikiFiles.requestImage(model.slug, id), Modifier.padding(top = 12.dp)) { viewing = it }
                }
            }
            header("What next")
            item("status") {
                val canPromote = !request.isTask && model.rights.promotes
                // Once it's a task its progress says whether it's new; only "dealt with" is left to set.
                val options = if (request.isTask) listOf(WikiRequestStatus.REVIEWING, WikiRequestStatus.DEALT_WITH) else WikiRequestStatus.entries
                Column {
                    ChoiceRow(
                        "Status", request.chosenStatus, options,
                        { if (request.isTask && it == WikiRequestStatus.REVIEWING) "On the board" else it.title }, RowPosition(0, if (canPromote) 2 else 1),
                    ) { if (it != request.chosenStatus) model.now { setRequest(request, it) } }
                    if (canPromote) GroupRow(
                        "Make it a task", position = RowPosition(1, 2), enabled = !promoting,
                        trailing = if (promoting) { { LoadingIndicator(Modifier.size(24.dp)) } } else null,
                    ) { asksToPromote = true }
                }
            }
            header("Details")
            item("facts") {
                val links = listOf("Their tracker" to request.externalUrl) + request.attachmentUrls.orEmpty().mapIndexed { index, link -> "Attachment ${index + 1}" to link }
                Column {
                    Facts(
                        listOf(
                            Fact("Type", request.typeTitle), Fact("Category", request.categoryLabel),
                            Fact("Priority", request.priority?.lowercase()?.replaceFirstChar(Char::uppercase)), Fact("Raised by", request.requestedBy),
                            Fact("Raised", request.createdAt?.let { Dates.full(localDate(it)) }),
                            Fact("Device", request.device?.ifBlank { null }?.let { listOfNotNull(it, request.osVersion).joinToString(", ") }),
                            Fact("Reference", request.externalRef),
                        ) + links.mapNotNull { (label, link) -> webAddress(link)?.let { Fact(label, hostOf(it)) { openWeb(context, it) } } },
                    )
                }
            }
            header(if (request.thread.isEmpty()) "No replies yet" else "Conversation")
            group(request.thread, { it.id }) { comment, position ->
                val photo = if (comment.isTeam) (wiki.productTeam + wiki.team).firstOrNull { it.name == comment.authorName }?.avatarUrl else null
                CommentRow(comment, app.api.absoluteUrl(photo), position, Modifier.animateItem()) {
                    if (comment.hasImage == true) Attached(WikiFiles.commentImage(model.slug, id, comment.id), Modifier.padding(top = 8.dp)) { viewing = it }
                }
            }
        }
    }

    viewing?.let { path -> PictureViewer(app.api.absoluteUrl(path).orEmpty(), "Picture", path) { viewing = null } }
    if (deleting) ConfirmDialog("Delete this request?", "It goes from ${model.name}\u2019s wiki with its conversation. This can\u2019t be undone.", "Delete", onDismiss = { deleting = false }) {
        deleting = false
        // Not this page's to wait for: leaving would stop it. If it's refused, the list puts it back and says why.
        model.now { deleteRequest(id) }
        navigator.back()
    }
    if (asksToPromote) ConfirmDialog(
        "Make this a task?", "It goes on ${model.name}\u2019s board, and the client sees its progress here.", "Make it a task", destructive = false, onDismiss = { asksToPromote = false },
    ) {
        asksToPromote = false
        promoting = true
        scope.launch {
            failure = model.promote(id)
            promoting = false
            if (failure == null) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        }
    }
    failure?.let { MessageDialog("That didn\u2019t save", it) { failure = null } }
}

@Composable
private fun CommentRow(comment: ClientWiki.Comment, photo: String?, position: RowPosition, modifier: Modifier, picture: @Composable () -> Unit) = GroupRow(
    modifier, position, leading = { Avatar(comment.authorName ?: "?", photo) },
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Text(comment.authorName ?: "Someone", style = MaterialTheme.typography.titleSmall)
        Text(
            listOfNotNull(if (comment.isTeam) "Gitwork" else "Client", comment.createdAt?.let(Dates::ago), if (comment.editedAt != null && comment.deleted != true) "Edited" else null).joinToString(" \u00B7 "),
            style = MaterialTheme.typography.bodySmall, color = quiet,
        )
        if (comment.deleted == true) Text("Reply deleted", Modifier.padding(top = 4.dp), color = quiet, fontStyle = FontStyle.Italic)
        else {
            if (!comment.body.isNullOrBlank()) MarkdownText(comment.body.orEmpty(), Modifier.padding(top = 4.dp))
            picture()
        }
    }
}

/** A screenshot on a request or a reply. Tapping it opens it full screen. */
@Composable
private fun Attached(path: String, modifier: Modifier, open: (String) -> Unit) = AsyncImage(
    LocalApp.current.api.absoluteUrl(path), "Attached picture",
    modifier.heightIn(min = 48.dp, max = 320.dp).clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Open full screen") { open(path) },
    contentScale = ContentScale.Fit,
)

/** The reply box, with a screenshot if there's one to show. What was typed stays until Foundry has it. */
@Composable
internal fun ReplyBar(model: WikiModel, id: String, onSent: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val text = rememberTextFieldState()
    var picked by rememberSaveable(stateSaver = savedForm()) { mutableStateOf<List<WikiMentionable>>(emptyList()) }
    var picture by rememberPicture(model)
    val sending = id in model.sendingTo
    var failure by remember { mutableStateOf<String?>(null) }
    val pick = rememberPicturePicker({ failure = it }) { picture = it }
    val typed = text.text.toString()
    val suggestions = TaskMentions.query(typed)?.let { WikiMentionable.matching(it, model.mentionables) }.orEmpty()
    LaunchedEffect(model) { model.loadMentionables() }
    val sent = model.sentReply?.takeIf { it.to == id }
    LaunchedEffect(sent) {
        if (sent == null) return@LaunchedEffect
        val now = text.text.toString()
        // The page was left while it was on its way, and this is a fresh box.
        if (now.isEmpty() && picture == null) { model.sentReply = null; return@LaunchedEffect }
        // Only what was sent goes: the box may have more in it by now.
        if (sent.text.isNotEmpty() && now.startsWith(sent.text)) text.setTextAndPlaceCursorAtEnd(now.removePrefix(sent.text))
        if (text.text.isEmpty()) picked = emptyList()
        if (picture === sent.picture) picture = null
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        onSent()
        model.sentReply = null
    }

    Surface(
        Modifier.background(FoundryTheme.page).navigationBarsPadding().imePadding().fillMaxWidth().padding(horizontal = PageMargin, vertical = 8.dp),
        MaterialTheme.shapes.extraLarge, FoundryTheme.card,
    ) {
        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())) {
            suggestions.forEach { person ->
                DropdownMenuItem(
                    { Text(person.name) }, trailingIcon = if (person.isClient) { { Text("Client", Modifier.padding(end = 8.dp)) } } else null,
                    onClick = {
                        text.setTextAndPlaceCursorAtEnd(TaskMentions.completing(typed, person.name))
                        if (person !in picked) picked = picked + person
                    },
                )
            }
            picture?.let { jpeg ->
                Row(Modifier.padding(start = 16.dp, top = 16.dp)) {
                    AsyncImage(jpeg, "Picture to send", Modifier.heightIn(max = 96.dp).clip(MaterialTheme.shapes.medium))
                    IconButton({ picture = null }) { Icon(Icons.Rounded.Close, "Remove picture") }
                }
            }
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(pick::open) { Icon(Icons.Rounded.AddPhotoAlternate, "Add a picture") }
                    PictureMenu(pick)
                }
                TextField(
                    text, Modifier.weight(1f), placeholder = { Text("Reply, @ to mention") },
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                FilledIconButton(
                    { model.send(WikiReply(id, typed, picked, picture)) },
                    IconButtonDefaults.shapes(), enabled = !sending && (typed.isNotBlank() || picture != null),
                ) { if (sending) LoadingIndicator(Modifier.size(24.dp)) else Icon(Icons.Rounded.ArrowUpward, "Send") }
            }
        }
    }
    failure?.let { MessageDialog("Couldn\u2019t add it", it) { failure = null } }
}

/**
 * A picture picked for a form. It's too big to save with the screen, so the model holds it while the
 * phone is turned, and lets go once the form has really gone.
 */
@Composable
private fun rememberPicture(model: WikiModel): MutableState<ByteArray?> {
    val activity = LocalActivity.current
    val key = rememberSaveable { UUID.randomUUID().toString() }
    DisposableEffect(model, key) { onDispose { if (activity?.isChangingConfigurations != true) model.pictures -= key } }
    return remember(model, key) { model.pictures.getOrPut(key) { mutableStateOf(null) } }
}

private val requestTypes = mapOf("FEEDBACK" to "Feedback", "BUG" to "Bug", "TASK" to "Task", "DESIGN" to "Design")

/** A request raised by the team, on the client's behalf or their own. */
@Composable
private fun RequestForm(model: WikiModel, wiki: ClientWiki, onDismiss: () -> Unit) {
    val categories = wiki.requestCategories
    var title by rememberSaveable { mutableStateOf("") }
    var details by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf(categories.firstOrNull()?.id) }
    var kind by rememberSaveable { mutableStateOf("FEEDBACK") }
    var priority by rememberSaveable { mutableStateOf(TaskPriority.MEDIUM) }
    var device by rememberSaveable { mutableStateOf("") }
    var picture by rememberPicture(model)
    var problem by remember { mutableStateOf<String?>(null) }
    val pick = rememberPicturePicker({ problem = it }) { picture = it }
    val category = categories.firstOrNull { it.id == categoryId }
    val type = category?.mapsTo ?: kind
    val tooLong = title.length > WikiRequestDraft.MAX_TITLE
    FormScreen(
        "New request", "Add", onDismiss, edited = title.isNotBlank() || details.isNotBlank() || picture != null, canSave = title.isNotBlank() && !tooLong,
        onSave = {
            val draft = WikiRequestDraft(
                type, title.trim(), details.trim().ifEmpty { null }, priority.name, category?.id, device.trim().ifEmpty { null }.takeIf { type == "BUG" },
            )
            model.addRequest(draft, picture) { lost -> model.now { lost } }
        },
    ) {
        TextFieldRow("Title", title, { title = it }, singleLine = false, isError = tooLong, supporting = if (tooLong) "Keep the title under ${WikiRequestDraft.MAX_TITLE} characters." else null)
        TextFieldRow("Details", details, { details = it }, singleLine = false, minLines = 3)
        if (category == null) ChoiceRow("Type", kind, requestTypes.keys.toList(), { requestTypes.getValue(it) }, RowPosition(0, 2)) { kind = it }
        else ChoiceRow("Category", category, categories, { it.label }, RowPosition(0, 2)) { categoryId = it.id }
        ChoiceRow("Priority", priority, listOf(TaskPriority.LOW, TaskPriority.MEDIUM, TaskPriority.HIGH), { it.label }, RowPosition(1, 2)) { priority = it }
        if (type == "BUG") TextFieldRow("Device", device, { device = it }, placeholder = "Such as Pixel 10")
        val chosen = picture
        if (chosen == null) Box {
            GroupRow("Add a picture", Modifier.padding(top = 16.dp), leading = { Icon(Icons.Rounded.AddPhotoAlternate, null) }, onClick = pick::open)
            PictureMenu(pick)
        }
        else {
            AsyncImage(chosen, "Picture", Modifier.padding(horizontal = PageMargin, vertical = 16.dp).heightIn(max = 240.dp).clip(MaterialTheme.shapes.large))
            GroupRow("Remove picture", leading = { Icon(Icons.Rounded.Close, null) }) { picture = null }
        }
        GroupNote("${wiki.clientName} sees this in their wiki.")
    }
    problem?.let { MessageDialog("Couldn\u2019t add it", it) { problem = null } }
}
