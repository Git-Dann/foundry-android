package uk.co.gitwork.foundry.documents

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.DocumentSigning
import uk.co.gitwork.foundry.core.model.DocumentViews
import uk.co.gitwork.foundry.core.model.FoundryDocument
import uk.co.gitwork.foundry.core.model.FoundryDocument.Kind
import uk.co.gitwork.foundry.core.model.FoundryDocument.Status
import uk.co.gitwork.foundry.core.model.FoundryDocumentDetail
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.dispatch.put
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.openWeb
import uk.co.gitwork.foundry.ui.ConfirmDialog
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.Fact
import uk.co.gitwork.foundry.ui.Facts
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.LoadingState
import uk.co.gitwork.foundry.ui.MenuAction
import uk.co.gitwork.foundry.ui.MessageDialog
import uk.co.gitwork.foundry.ui.OverflowMenu
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.SnackbarMessage
import uk.co.gitwork.foundry.ui.SwitchRow
import uk.co.gitwork.foundry.ui.shareText
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToLong

/** One document: open it, see where it's got to, and share it. */
@Composable
internal fun DocumentScreen(id: String, title: String) {
    val library = documentLibrary()
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(library, id) { if (library.find(id) == null) library.refresh() }
    val document = library.find(id)
    when {
        document != null -> DocumentScreen(library, document)
        else -> DetailPage(title.ifEmpty { "Document" }, navigator::back) { padding ->
            LoadableContent(library.documents, { scope.launch { library.refresh() } }, Modifier.padding(padding)) {
                EmptyState("Couldn\u2019t find that document", "It may have been deleted, or it isn\u2019t shared with you.", Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun DocumentScreen(library: DocumentLibrary, document: FoundryDocument) {
    val navigator = LocalNavigator.current
    val page = remember(document.id) { library.page(document.id) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(page) { page.load() }
    SnackbarMessage(page.message ?: library.message) { page.message = null; library.message = null }

    DetailPage(
        document.title, navigator::back,
        subtitle = listOfNotNull(document.client, document.documentNumber).joinToString(" \u00B7 ").ifEmpty { document.documentType.label },
        actions = { Actions(library, page, document) },
    ) { padding ->
        Refreshable({ page.load(asked = true) }, Modifier.padding(top = padding.calculateTopPadding())) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp)) {
                item("open") { OpenButton(page, document) }
                when (val state = page.detail) {
                    Loadable.Loading -> item("loading") { LoadingState(Modifier.fillParentMaxHeight(0.5f)) }
                    is Loadable.Failed -> item("failed") {
                        EmptyState("Couldn\u2019t load this", state.error.message, Modifier.fillParentMaxHeight(0.5f), action = "Try again") { scope.launch { page.load() } }
                    }
                    is Loadable.Ready -> {
                        item("about") { About(library, page, document, state.value) }
                        if (document.documentType.canBeShared) item("sharing") { Sharing(page, document, state.value) }
                        page.views?.takeIf { state.value.isShared || it.totalViews > 0 }?.let { item("views") { Views(it, document.id) } }
                        page.signing?.let { item("signing") { Signatures(it) } }
                        item("comments") {
                            Column(Modifier.padding(top = 16.dp)) {
                                Facts(listOf(Fact("Comments", if (page.openComments > 0) "${page.openComments} open" else null) { navigator.open(DocumentCommentsRoute(document.id)) }))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Actions(library: DocumentLibrary, page: DocumentPage, document: FoundryDocument) {
    val app = LocalApp.current
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var archiving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<String?>(null) }
    val hasPdf = app.me.canManageDocuments() && document.documentType.isBlocks && page.detail.valueOrNull?.isShared == true && document.status != Status.ARCHIVED

    OverflowMenu(listOfNotNull(
        starAction(library, document, app.me),
        MenuAction("Open as PDF", Icons.Rounded.PictureAsPdf) { page.openPdf(context, document.title) }.takeIf { hasPdf },
        webAction(document, context),
        archiveAction(library, document, app.me) { archiving = true },
        MenuAction("Delete", Icons.Rounded.Delete, destructive = true, group = 1) { deleting = true }.takeIf { app.me.canArchive(document) },
    ))
    if (archiving) ArchiveDialog(document, { archiving = false }) {
        // If it's refused, the list puts it back and says why.
        library.archive(document)
        navigator.back()
    }
    if (deleting) {
        ConfirmDialog(
            "Delete this document?", "Its versions and comments go too. This can\u2019t be undone. Archiving keeps it.", "Delete",
            onDismiss = { deleting = false },
        ) {
            deleting = false
            scope.launch {
                refused = library.delete(document)
                if (refused == null) navigator.back()
            }
        }
    }
    refused?.let { MessageDialog("Couldn\u2019t delete it", it) { refused = null } }
}

/** A Word file opens on the phone and a shared Blocks document as its page. The rest is on the web. */
@Composable
private fun OpenButton(page: DocumentPage, document: FoundryDocument) {
    val context = LocalContext.current
    val isPage = document.documentType.isBlocks && document.status != Status.ARCHIVED
    val readPath = page.detail.valueOrNull?.readPath.takeIf { isPage }
    val label = if (document.documentType == Kind.PRESS || readPath != null || (isPage && page.detail is Loadable.Loading)) "Open document" else "Open on the web"
    Button(
        {
            if (document.documentType == Kind.PRESS) page.openFile(context, document.title) else openWeb(context, readPath ?: document.webPath)
        },
        Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(top = 8.dp, bottom = 16.dp).heightIn(min = ButtonDefaults.MediumContainerHeight),
        enabled = !page.isOpening && !(isPage && page.detail is Loadable.Loading),
    ) {
        if (page.isOpening) LoadingIndicator(Modifier.size(32.dp).semantics { contentDescription = "Opening" })
        else Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun About(library: DocumentLibrary, page: DocumentPage, document: FoundryDocument, detail: FoundryDocumentDetail) {
    val app = LocalApp.current
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
    // A change made here shows at once; until then the server's own answer is the newest.
    val payment = document.payment
    Facts(listOf(
        Fact("Status", document.status.label, document.status.colour),
        page.views?.acceptedAt?.let { Fact("Accepted", date(it)) },
        page.views?.declinedAt?.let { Fact("Declined", date(it)) },
        payment?.label?.let { label -> Fact("Payment", payment.paid?.let { "Paid ${date(it)}" } ?: label, payment.colour ?: Color.Unspecified) },
        Fact("Type", document.documentType.label),
        Fact("Version", detail.version, onClick = { navigator.open(DocumentVersionsRoute(document.id)) }.takeIf { document.documentType.isBlocks }),
        Fact("Created", listOfNotNull(date(detail.createdAt), document.ownerName?.ifEmpty { null }?.let { "by $it" }).joinToString(" ")),
        Fact("Updated", Dates.ago(detail.updatedAt)),
    ))
    if (app.me.canMarkPaid(document) && payment != null) {
        Column(Modifier.padding(top = 16.dp)) {
            SwitchRow("Paid", payment.isPaid) { paid ->
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                library.setPaid(document, paid)
            }
        }
    }
}

@Composable
private fun Sharing(page: DocumentPage, document: FoundryDocument, detail: FoundryDocumentDetail) {
    val app = LocalApp.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var changing by remember { mutableStateOf<Boolean?>(null) }
    val isArchived = document.status == Status.ARCHIVED
    val mayShare = app.can("docs.share") && !isArchived
    val link = app.api.absoluteUrl(page.shareLink).takeIf { !isArchived && !page.isChangingShare }

    SectionHeader("Sharing")
    val rows = if (link == null) 1 else 3
    if (mayShare) {
        SwitchRow("Share with a link", detail.isShared, RowPosition(0, rows), enabled = !page.isChangingShare) { changing = it }
    } else {
        GroupRow("Shared with a link", position = RowPosition(0, rows), supporting = if (detail.isShared && !isArchived) "Yes" else "No")
    }
    if (link != null) {
        GroupRow("Send link", position = RowPosition(1, rows)) { shareText(context, link, document.title) }
        GroupRow("Copy link", position = RowPosition(2, rows)) {
            scope.launch { clipboard.put(link) }
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        }
    }
    val note = when {
        isArchived -> "Archived documents can\u2019t be shared."
        detail.isShared -> "Anyone with the link can read it."
        !document.documentType.isBlocks -> null
        mayShare -> "Share it to read it here, or open it on the web."
        else -> "It isn\u2019t shared, so it opens on the web."
    }
    if (note != null) GroupNote(note)

    when (changing) {
        true -> ConfirmDialog("Share this document?", "Anyone with the link will be able to read it without signing in.", "Share", destructive = false, onDismiss = { changing = null }) {
            changing = null
            page.setShared(true)
        }
        false -> ConfirmDialog(
            "Stop sharing this document?", "The link stops working for everyone who has it. Sharing again brings back the same link.", "Stop sharing",
            onDismiss = { changing = null },
        ) {
            changing = null
            page.setShared(false)
        }
        null -> {}
    }
}

@Composable
private fun Views(views: DocumentViews, id: String) {
    val navigator = LocalNavigator.current
    SectionHeader("Views")
    if (views.totalViews == 0) {
        GroupRow("Nobody has opened it yet")
        return
    }
    val times = if (views.totalViews == 1) "Once" else "${views.totalViews} times"
    val people = if (views.uniqueVisitors == 1) "1 person" else "${views.uniqueVisitors} people"
    Facts(listOf(
        Fact("Opened", "$times by $people"),
        views.lastViewedAt?.let { Fact("Last opened", Dates.ago(it)) },
        views.avgDurationMs?.let { Fact("Average time", duration(it)) },
        Fact("Recent visits", "${views.recentVisits.size}") { navigator.open(DocumentVisitsRoute(id)) }.takeIf { views.recentVisits.isNotEmpty() },
    ))
}

@Composable
private fun Signatures(signing: DocumentSigning) {
    SectionHeader("Signatures")
    signing.signers.forEachIndexed { index, signer ->
        GroupRow(
            signer.name, position = RowPosition(index, signing.signers.size),
            supporting = "${signer.role} \u00B7 ${signer.signedAt?.let { "Signed ${date(it)}" } ?: signer.statusLabel}",
        )
    }
    GroupNote(signing.statusLabel + ".")
}

internal fun date(at: Instant): String = Dates.short(at.atZone(ZoneId.systemDefault()).toLocalDate())

/** "4 min 12 sec", with the two largest parts. */
internal fun duration(milliseconds: Double): String {
    val seconds = (milliseconds / 1000).roundToLong()
    return listOf(seconds / 3600 to "hr", seconds / 60 % 60 to "min", seconds % 60 to "sec")
        .dropWhile { it.first == 0L }.take(2).filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }.ifEmpty { "0 sec" }
}
