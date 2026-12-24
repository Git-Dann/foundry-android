package uk.co.gitwork.foundry.documents

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.DocumentRemark
import uk.co.gitwork.foundry.core.model.DocumentSigning
import uk.co.gitwork.foundry.core.model.DocumentVersion
import uk.co.gitwork.foundry.core.model.DocumentViews
import uk.co.gitwork.foundry.core.model.DocumentsApi
import uk.co.gitwork.foundry.core.model.FoundryDocumentDetail
import uk.co.gitwork.foundry.core.model.documentSigning
import uk.co.gitwork.foundry.core.model.pressFile
import uk.co.gitwork.foundry.ui.Files
import uk.co.gitwork.foundry.ui.Loadable

/** One document's page: what state it's in, who's opened it, and what's been said about it. */
class DocumentPage(private val id: String, private val api: ApiClient, private val scope: CoroutineScope) {
    var detail by mutableStateOf<Loadable<FoundryDocumentDetail>>(Loadable.Loading)
        private set
    var views by mutableStateOf<DocumentViews?>(null)
        private set
    var signing by mutableStateOf<DocumentSigning?>(null)
        private set
    var threads by mutableStateOf<Loadable<List<DocumentRemark>>>(Loadable.Loading)
        private set
    var versions by mutableStateOf<Loadable<List<DocumentVersion>>>(Loadable.Loading)
        private set
    var isChangingShare by mutableStateOf(false)
        private set
    var isOpening by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    /** The link the server gave when it was shared from here, which may be on the business's own domain. */
    private var givenLink by mutableStateOf<String?>(null)

    /** What a client is sent. */
    val shareLink: String? get() = detail.valueOrNull?.sharePath?.let { givenLink ?: it }
    val openComments: Int get() = threads.valueOrNull.orEmpty().count { !it.isResolved }

    // Views and signatures are extras: without them the page still says everything else.
    suspend fun load() = coroutineScope {
        launch { loadDetail() }
        launch { try { views = api.send(DocumentsApi.views(id)).analytics } catch (_: ApiError) { } }
        launch { try { signing = api.documentSigning(id) } catch (_: ApiError) { } }
        launch { loadComments() }
        Unit
    }

    private suspend fun loadDetail() {
        if (detail !is Loadable.Ready) api.cached(DocumentsApi.document(id))?.let { detail = Loadable.Ready(it.proposal) }
        try {
            detail = Loadable.Ready(api.send(DocumentsApi.document(id)).proposal)
        } catch (error: ApiError) {
            if (detail !is Loadable.Ready) detail = Loadable.Failed(error)
        }
    }

    suspend fun loadComments() {
        try {
            threads = Loadable.Ready(api.send(DocumentsApi.comments(id)).threads)
        } catch (error: ApiError) {
            if (threads !is Loadable.Ready) threads = Loadable.Failed(error)
        }
    }

    suspend fun loadVersions() {
        try {
            versions = Loadable.Ready(api.send(DocumentsApi.versions(id)).versions)
        } catch (error: ApiError) {
            if (versions !is Loadable.Ready) versions = Loadable.Failed(error)
        }
    }

    /** The Word file, in whatever the phone opens one with. */
    fun openFile(context: Context, title: String) = opening { Files.open(context, Files.save(context, api.pressFile(id), title, "docx"), Files.WORD) }

    /** The server draws a PDF from the shared page, so only a shared document has one. */
    fun openPdf(context: Context, title: String) =
        opening { Files.open(context, Files.save(context, api.download("api/proposals/$id/pdf").data, title, "pdf"), Files.PDF) }

    private fun opening(open: suspend () -> Unit) {
        if (isOpening) return
        isOpening = true
        scope.launch {
            try { open() } catch (error: ApiError) { message = error.message } finally { isOpening = false }
        }
    }

    fun setShared(on: Boolean) {
        val before = detail.valueOrNull ?: return
        if (before.isShared == on || isChangingShare) return
        isChangingShare = true
        detail = Loadable.Ready(before.copy(isShared = on))
        scope.launch {
            try {
                val reply = api.send(DocumentsApi.share(id, on))
                givenLink = reply.url
                detail = Loadable.Ready(before.copy(isShared = reply.isShared, shareToken = reply.shareToken ?: before.shareToken))
            } catch (error: ApiError) {
                detail = Loadable.Ready(before)
                message = error.message
            } finally {
                isChangingShare = false
            }
        }
    }

    /** Returns null when it was added, or what went wrong. */
    suspend fun comment(text: String, replyingTo: DocumentRemark?): String? = try {
        val added = api.send(DocumentsApi.addComment(id, text, replyingTo?.id)).comment
        val all = threads.valueOrNull.orEmpty()
        threads = Loadable.Ready(if (replyingTo == null) all + added else all.map { if (it.id == replyingTo.id) it.copy(replies = it.replies + added) else it })
        null
    } catch (error: ApiError) {
        error.message
    }

    fun setResolved(remark: DocumentRemark, resolved: Boolean) {
        mark(remark.id, if (resolved) "RESOLVED" else "OPEN")
        scope.launch {
            try {
                api.send(DocumentsApi.setComment(id, remark.id, resolved))
            } catch (error: ApiError) {
                mark(remark.id, remark.status)
                message = error.message
            }
        }
    }

    private fun mark(id: String, status: String) {
        val all = threads.valueOrNull ?: return
        threads = Loadable.Ready(all.map { if (it.id == id) it.copy(status = status) else it })
    }
}
