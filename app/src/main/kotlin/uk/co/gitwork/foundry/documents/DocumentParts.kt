package uk.co.gitwork.foundry.documents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.model.DocumentRemark
import uk.co.gitwork.foundry.core.model.DocumentViews
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.ui.AddButton
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.DetailPage
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundryTheme
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.Loadable
import uk.co.gitwork.foundry.ui.LoadableContent
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.Refreshable
import uk.co.gitwork.foundry.ui.SnackbarMessage
import uk.co.gitwork.foundry.ui.TextFieldRow
import uk.co.gitwork.foundry.ui.group

/** The versions someone has saved, newest first. A document's own page is the current one. */
@Composable
internal fun DocumentVersionsScreen(id: String) {
    val page = documentLibrary().page(id)
    val scope = rememberCoroutineScope()
    LaunchedEffect(page) { page.loadVersions() }
    DetailPage("Versions", LocalNavigator.current::back) { padding ->
        LoadableContent(page.versions, { scope.launch { page.loadVersions() } }, Modifier.padding(padding)) { versions ->
            if (versions.isEmpty()) EmptyState("No saved versions", "Versions are saved from the editor on the web.", Modifier.padding(padding))
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                group(versions, key = { it.id }) { version, position ->
                    GroupRow(
                        version.version, position = position,
                        supporting = listOfNotNull(date(version.createdAt), version.changelog?.ifEmpty { null }).joinToString(" \u00B7 "),
                    )
                }
            }
        }
    }
}

/** The last people to open the shared page. Foundry knows roughly where they were, not who. */
@Composable
internal fun DocumentVisitsScreen(id: String) {
    val page = documentLibrary().page(id)
    LaunchedEffect(page) { if (page.views == null) page.load() }
    DetailPage("Recent visits", LocalNavigator.current::back) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            group(page.views?.recentVisits.orEmpty(), key = { it.id }) { visit, position ->
                GroupRow(visit.visitorLabel, position = position, supporting = detail(visit))
            }
            item { GroupNote("People reading a shared link don\u2019t sign in, so Foundry shows where they were rather than who they are.") }
        }
    }
}

private fun detail(visit: DocumentViews.Visit): String {
    val device = when (visit.device) {
        "mobile" -> "Phone"
        "tablet" -> "Tablet"
        "desktop" -> "Computer"
        else -> null
    }
    val day = Dates.short(visit.createdAt.atZone(ZoneId.systemDefault()).toLocalDate())
    return listOfNotNull("$day at ${Dates.time(visit.createdAt)}", device, visit.browser, visit.durationMs?.let(::duration)).joinToString(" \u00B7 ")
}

/** What's been said about a document, by the team and by people reading the shared page. */
@Composable
internal fun DocumentCommentsScreen(id: String) {
    val library = documentLibrary()
    val page = library.page(id)
    val scope = rememberCoroutineScope()
    // What the open form is for: a new comment, or the id of the one being replied to. One value, kept
    // with the form's text: a reply that came back as a new comment would show on the shared page.
    var writing by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(page) { page.loadComments(); if (library.find(id) == null) library.refresh() }
    SnackbarMessage(page.message) { page.message = null }

    DetailPage(
        "Comments", LocalNavigator.current::back,
        floatingActionButton = {
            if (page.threads.valueOrNull != null) AddButton("Comment") { writing = NEW_COMMENT }
        },
    ) { padding ->
        LoadableContent(page.threads, { scope.launch { page.loadComments() } }, Modifier.padding(padding)) { threads ->
            if (threads.isEmpty()) {
                EmptyState("No comments", "What your team and your client say about this document shows here.", Modifier.padding(padding))
                return@LoadableContent
            }
            Refreshable({ page.loadComments(asked = true) }, Modifier.padding(top = padding.calculateTopPadding())) {
                LazyColumn(
                    Modifier.fillMaxSize(), contentPadding = PaddingValues(PageMargin, 8.dp, PageMargin, padding.calculateBottomPadding() + 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(threads.size, key = { threads.sortedBy(DocumentRemark::isResolved)[it].id }) { index ->
                        val remark = threads.sortedBy(DocumentRemark::isResolved)[index]
                        Thread(remark, Modifier.animateItem(), { writing = remark.id }) { page.setResolved(remark, !remark.isResolved) }
                    }
                }
            }
        }
    }
    writing?.let {
        val target = CommentTarget.of(it, page.threads.valueOrNull)
        // The shared page lists every open comment, the team's included; replies stay inside.
        val isPublic = !target.isReply && library.find(id)?.documentType?.isBlocks == true
        CommentForm(page, target, isPublic) { writing = null }
    }
}

@Composable
private fun Thread(remark: DocumentRemark, modifier: Modifier, onReply: () -> Unit, onResolve: () -> Unit) =
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.large, FoundryTheme.card) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp), Arrangement.spacedBy(16.dp)) {
            if (remark.isResolved) Text("Resolved", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            (listOf(remark) + remark.replies).forEach { Remark(it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onReply) { Text("Reply") }
                TextButton(onResolve) { Text(if (remark.isResolved) "Reopen" else "Resolve") }
            }
        }
    }

@Composable
private fun Remark(remark: DocumentRemark) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    val app = LocalApp.current
    Avatar(remark.authorName, app.api.absoluteUrl(remark.authorUserId?.let { "/api/avatars/$it" }), size = 36.dp)
    Column {
        Text(remark.authorName, style = MaterialTheme.typography.titleSmall)
        Text(
            (if (remark.isFromReader) "From the shared page \u00B7 " else "") + Dates.ago(remark.createdAt),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
        )
        SelectionContainer { Text(remark.body, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge) }
    }
}

private const val LONGEST_COMMENT = 4000
/** No comment has an empty id. */
internal const val NEW_COMMENT = ""

/** Where a comment goes: on the document, or under [parentId]. [parent] is null while that one can't be found. */
internal data class CommentTarget(val parentId: String?, val parent: DocumentRemark?) {
    val isReply get() = parentId != null
    /** Never as a comment of its own when the one it answers is missing: a client could read that. */
    val canAdd get() = !isReply || parent != null

    companion object {
        fun of(writing: String, threads: List<DocumentRemark>?): CommentTarget =
            if (writing == NEW_COMMENT) CommentTarget(null, null) else CommentTarget(writing, threads?.firstOrNull { it.id == writing })
    }
}

@Composable
private fun CommentForm(page: DocumentPage, target: CommentTarget, isPublic: Boolean, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val trimmed = text.trim()
    FormScreen(
        if (target.isReply) "Reply" else "New comment", "Add", onDismiss, edited = trimmed.isNotEmpty(),
        canSave = target.canAdd && trimmed.isNotEmpty() && trimmed.length <= LONGEST_COMMENT, onSave = { page.comment(trimmed, target.parentId) },
    ) {
        TextFieldRow(
            if (!target.isReply) "Comment" else target.parent?.let { "Reply to ${it.authorName}" } ?: "Reply", text, { text = it }, singleLine = false, minLines = 5,
            isError = trimmed.length > LONGEST_COMMENT, supporting = "${trimmed.length} of $LONGEST_COMMENT".takeIf { trimmed.length > LONGEST_COMMENT },
        )
        if (!target.canAdd && page.threads !is Loadable.Loading) GroupNote("The comment you\u2019re replying to can\u2019t be found, so this can\u2019t be added. Copy anything you want to keep.")
        if (isPublic) {
            val isShared = page.detail.valueOrNull?.isShared == true
            GroupNote(if (isShared) "This document is shared, so anyone with the link can read your comment." else "If this document is shared, anyone with the link can read your comment.")
        }
    }
}
