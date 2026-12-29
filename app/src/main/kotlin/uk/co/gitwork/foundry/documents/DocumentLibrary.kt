package uk.co.gitwork.foundry.documents

import android.app.Application
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.model.DocumentsApi
import uk.co.gitwork.foundry.core.model.FoundryDocument
import uk.co.gitwork.foundry.core.model.FoundryDocument.Kind
import uk.co.gitwork.foundry.core.model.FoundryDocument.Status
import uk.co.gitwork.foundry.core.model.Me
import uk.co.gitwork.foundry.core.text.Dates
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.Loadable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class Grouping(val label: String) { UPDATED("Last updated"), CLIENT("Client"), KIND("Type") }

class DocumentGroup(val title: String, val documents: List<FoundryDocument>)

/**
 * The document library: everything this person may see, filtered and grouped on the phone. One for
 * the list and every document's page, so a change made on either shows on both.
 */
class DocumentLibrary(app: Application) : ViewModel() {
    private val api = app.foundry.api
    var documents by mutableStateOf<Loadable<List<FoundryDocument>>>(Loadable.Loading)
        private set
    var search by mutableStateOf("")
    var grouping by mutableStateOf(Grouping.UPDATED)
    /** Null shows everything but the archive, which is where finished things go. */
    var status by mutableStateOf<Status?>(null)
    var kind by mutableStateOf<Kind?>(null)
    var message by mutableStateOf<String?>(null)

    private val pages = mutableMapOf<String, DocumentPage>()

    fun page(id: String): DocumentPage = pages.getOrPut(id) { DocumentPage(id, api, viewModelScope, this) }
    fun find(id: String): FoundryDocument? = documents.valueOrNull?.firstOrNull { it.id == id }

    /** [asked] is a pull to refresh, so a failure is said even with the list on show. */
    suspend fun refresh(asked: Boolean = false) {
        if (documents !is Loadable.Ready) api.cached(DocumentsApi.documents())?.let { documents = Loadable.Ready(it.proposals) }
        try {
            documents = Loadable.Ready(api.send(DocumentsApi.documents()).proposals)
        } catch (error: ApiError) {
            if (documents !is Loadable.Ready) documents = Loadable.Failed(error) else if (asked) message = error.message
        }
    }

    val isFiltered: Boolean get() = status != null || kind != null
    fun clearFilters() { status = null; kind = null }

    /** Only what's there to pick. */
    val kinds: List<Kind> get() = Kind.entries.filter { kind -> kind == this.kind || documents.valueOrNull.orEmpty().any { it.documentType == kind } }
    val statuses: List<Status> get() = Status.entries.filter { status -> status == this.status || documents.valueOrNull.orEmpty().any { it.status == status } }

    fun groups(): List<DocumentGroup> = groupDocuments(
        documents.valueOrNull.orEmpty().filter { document ->
            (if (status == null) document.status != Status.ARCHIVED else document.status == status) &&
                (kind == null || document.documentType == kind) && document.matches(search)
        },
        grouping,
    )

    fun setFavourite(document: FoundryDocument, on: Boolean) = attempt(document, { it.copy(isFavorite = on) }) { api.send(DocumentsApi.setFavorite(document.id, on)) }

    fun archive(document: FoundryDocument) = attempt(document, { it.copy(status = Status.ARCHIVED) }) { api.send(DocumentsApi.archive(document.id)) }

    /** Back as a draft, which is how the server returns it. */
    fun unarchive(document: FoundryDocument) = attempt(document, { it.copy(status = Status.DRAFT) }) {
        api.send(DocumentsApi.unarchive(document.id)).refusal?.let { throw ApiError.Transport(it) }
    }

    fun setPaid(document: FoundryDocument, paid: Boolean) =
        attempt(document, { it.copy(payment = it.payment?.copy(paidAt = if (paid) Instant.now().toString() else null)) }) {
            val saved = api.send(DocumentsApi.setInvoicePaid(document.id, paid)).payment
            change(document.id) { it.copy(payment = saved) }
        }

    /** Gone once the server has done it, not before: it refuses a signed document, and there's no way back. */
    suspend fun delete(document: FoundryDocument): String? = try {
        api.send(DocumentsApi.delete(document.id))
        documents = Loadable.Ready(documents.valueOrNull.orEmpty().filter { it.id != document.id })
        pages -= document.id
        null
    } catch (error: ApiError) {
        error.message
    }

    /** Where a document has got to, as its own page has just read it. */
    internal fun setStatus(id: String, status: Status) = change(id) { it.copy(status = status) }

    /** Shows a change at once, and puts the document back as it was if the server says no. */
    private fun attempt(document: FoundryDocument, edit: (FoundryDocument) -> FoundryDocument, send: suspend () -> Unit) {
        change(document.id, edit)
        viewModelScope.launch {
            try {
                send()
            } catch (error: ApiError) {
                change(document.id) { document }
                message = error.message
            }
        }
    }

    private fun change(id: String, edit: (FoundryDocument) -> FoundryDocument) {
        val all = documents.valueOrNull ?: return
        documents = Loadable.Ready(all.map { if (it.id == id) edit(it) else it })
    }
}

/** Kept with the activity rather than a page, and by person, so signing in as someone else starts afresh. */
@Composable
internal fun documentLibrary(): DocumentLibrary {
    val app = LocalApp.current
    return viewModel(LocalActivity.current as ViewModelStoreOwner, key = "documents ${app.user?.id}") { DocumentLibrary(app.getApplication()) }
}

internal fun Me?.canManageDocuments() = this?.can("docs.manage") == true
/** Its owner or an Admin, with `docs.manage`: the server's own rule, for archiving, undoing it and deleting. */
internal fun Me?.canArchive(document: FoundryDocument) = this != null && can("docs.manage") && (isAdmin || document.isMine)
/** Only an invoice made from the business templates has a payment to mark, and only an Admin may. */
internal fun Me?.canMarkPaid(document: FoundryDocument) = this?.isAdmin == true && document.payment != null

/** Starred ones first, then by when they changed, or by client or type. Newest first inside each. */
internal fun groupDocuments(documents: List<FoundryDocument>, by: Grouping, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<DocumentGroup> {
    val none = "No client"
    val (starred, rest) = documents.sortedByDescending { it.updatedAt }.partition { it.isFavorite == true }
    val groups = rest.groupBy {
        when (by) {
            Grouping.UPDATED -> age(it.updatedAt.atZone(zone).toLocalDate(), today)
            Grouping.CLIENT -> it.client ?: none
            Grouping.KIND -> it.documentType.label
        }
    }.map { (title, documents) -> DocumentGroup(title, documents) }
    // By time, they're already in order.
    val ordered = if (by == Grouping.UPDATED) groups else groups.sortedWith(compareBy<DocumentGroup> { it.title == none }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    return (if (starred.isEmpty()) emptyList() else listOf(DocumentGroup("Favourites", starred))) + ordered
}

private fun age(day: LocalDate, today: LocalDate): String {
    val days = ChronoUnit.DAYS.between(day, today)
    return when {
        days <= 0 -> "Today"
        days == 1L -> "Yesterday"
        days <= 7 -> "Previous 7 days"
        days <= 30 -> "Previous 30 days"
        else -> Dates.month(day)
    }
}
