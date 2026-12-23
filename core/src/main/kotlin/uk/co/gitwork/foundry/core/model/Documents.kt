package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.DownloadedFile
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.ForgivingEnumSerializer
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.NullAsEmptyListSerializer
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.TimestampSerializer
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.text.looselyContains
import java.time.Instant

/**
 * One row of the document library: `GET /api/proposals` (web `src/server/proposals.ts`), which
 * answers with only what this person may see. An invoice's total comes back too, with no currency
 * on it, so only its due and paid dates are read here.
 */
@Serializable
data class FoundryDocument(
    val id: String,
    val title: String,
    val clientName: String? = null,
    val status: Status,
    val updatedAt: Timestamp,
    val ownerName: String? = null,
    val documentNumber: String? = null,
    val documentType: Kind,
    /** `owner`, `workspace`, `shared` or `admin`: how this person comes to see it. */
    val access: String? = null,
    val payment: Payment? = null,
    /** This person's own star. */
    val isFavorite: Boolean? = null,
) {
    /** Named as the server names them. A type the app doesn't know yet reads as [OTHER]. */
    @Serializable(with = DocumentKindSerializer::class)
    enum class Kind(val label: String) {
        PRESS("Word document"),
        PROPOSAL("Proposal"),
        SOW("Statement of work"),
        SLA("Service level agreement"),
        MSA("Master service agreement"),
        NDA("Non-disclosure agreement"),
        /** A change order. */
        CO("Change order"),
        /** A data sharing agreement. */
        DSA("Data sharing agreement"),
        HANDOVER("Handover"),
        REPORT("Status report"),
        BRIEF("Brief"),
        DECK("Deck"),
        GRID("Spreadsheet"),
        OTHER("Document");

        /** Its content is a page Foundry draws from sections, so its shared page is how it's read. */
        val isBlocks: Boolean get() = this != PRESS && this != DECK && this != GRID

        /** The web shares these two kinds. A deck's or a spreadsheet's shared page would be blank. */
        val canBeShared: Boolean get() = isBlocks || this == PRESS
    }

    /** The web's words (`statusLabel`, src/lib/format.ts). One the app doesn't know yet reads as [UNKNOWN]. */
    @Serializable(with = DocumentStatusSerializer::class)
    enum class Status(val label: String) {
        DRAFT("Draft"),
        PRODUCT_SIGN_OFF("Product sign off"),
        TECH_SIGN_OFF("Tech sign off"),
        IN_REVIEW("Product + tech sign off"),
        APPROVED("Approved"),
        SENT("Sent"),
        ACCEPTED("Accepted"),
        DECLINED("Declined"),
        ARCHIVED("Archived"),
        UNKNOWN("Other"),
    }

    /** Whether an invoice is paid, and when it's due. */
    @Serializable
    data class Payment(val dueAt: String? = null, val paidAt: String? = null) {
        val isPaid: Boolean get() = paidAt != null
        /** Midnight UTC on the day it's due. */
        val due: Instant? get() = dueAt?.let(TimestampSerializer::parse)
        val paid: Instant? get() = paidAt?.let(TimestampSerializer::parse)
    }

    val isMine: Boolean get() = access == "owner"
    val client: String? get() = clientName?.trim()?.ifEmpty { null }

    fun matches(search: String): Boolean {
        val text = listOfNotNull(title, clientName, documentNumber, ownerName, documentType.label).joinToString(" ")
        return search.split(' ').filter { it.isNotEmpty() }.all { text.looselyContains(it) }
    }

    /** Where the web opens it for editing (`documentHref`). */
    val webPath: String
        get() = when (documentType) {
            Kind.PRESS -> "/app/docs/press/$id"
            Kind.DECK -> "/deck?doc=$id"
            else -> "/app/docs/$id"
        }

    companion object {
        /** Null for a Word document nobody has written in yet: it answers with JSON, not bytes. */
        internal fun pressBytes(file: DownloadedFile): ByteArray? =
            file.data.takeIf { file.mimeType != "application/json" && it.isNotEmpty() }

        internal fun signing(data: ByteArray): DocumentSigning? =
            DocumentSigning.current(FoundryJson.decodeFromString<DocumentSigningList>(data.decodeToString()).requests)
    }
}

internal object DocumentKindSerializer :
    ForgivingEnumSerializer<FoundryDocument.Kind>("DocumentKind", FoundryDocument.Kind.entries, FoundryDocument.Kind.OTHER)

internal object DocumentStatusSerializer :
    ForgivingEnumSerializer<FoundryDocument.Status>("DocumentStatus", FoundryDocument.Status.entries, FoundryDocument.Status.UNKNOWN)

@Serializable
data class FoundryDocumentList(val proposals: List<FoundryDocument>)

/** The parts of `GET /api/proposals/[id]` a reader needs; its sections and costs are left alone. */
@Serializable
data class FoundryDocumentDetail(
    val version: String,
    val summary: String? = null,
    val createdAt: Timestamp,
    val updatedAt: Timestamp,
    val status: FoundryDocument.Status,
    val isShared: Boolean,
    val shareToken: String? = null,
) {
    /** The link a client is sent, or null when it isn't shared. */
    val sharePath: String? get() = shareToken?.takeIf { isShared && it.isNotEmpty() }?.let { "/docs/$it" }

    /**
     * The same page without its view counter. The app's browser isn't signed in to Foundry, so
     * opening the plain link would count as the client reading it, and tell the team so.
     */
    val readPath: String? get() = sharePath?.let { "$it?print=1" }
}

@Serializable
data class FoundryDocumentReply(val proposal: FoundryDocumentDetail)

/** Who has opened the shared page: `GET /api/documents/[id]/analytics`. */
@Serializable
data class DocumentViews(
    val totalViews: Int,
    val uniqueVisitors: Int,
    val firstViewedAt: Timestamp? = null,
    val lastViewedAt: Timestamp? = null,
    val avgDurationMs: Double? = null,
    val sharedAt: Timestamp? = null,
    val acceptedAt: Timestamp? = null,
    val declinedAt: Timestamp? = null,
    val recentVisits: List<Visit>,
) {
    @Serializable
    data class Visit(
        val id: String,
        val createdAt: Timestamp,
        val durationMs: Double? = null,
        /** A place ("Leeds, GB") or "Anonymous": Foundry never learns a reader's name. */
        val visitorLabel: String,
        val device: String? = null,
        val browser: String? = null,
    )
}

@Serializable
data class DocumentViewsReply(val analytics: DocumentViews)

/** A comment on a document, from the team or from someone reading the shared page. */
@Serializable
data class DocumentRemark(
    val id: String,
    val parentId: String? = null,
    /** `WORKSPACE` or `PUBLIC`. */
    val authorKind: String,
    val authorName: String,
    val authorUserId: String? = null,
    val body: String,
    val status: String,
    val createdAt: Timestamp,
    /** A reply, and a comment just posted, come back without a list of their own. */
    @Serializable(with = DocumentRepliesSerializer::class)
    val replies: List<DocumentRemark> = emptyList(),
) {
    val isResolved: Boolean get() = status == "RESOLVED"
    val isFromReader: Boolean get() = authorKind == "PUBLIC"
}

internal object DocumentRepliesSerializer : NullAsEmptyListSerializer<DocumentRemark>(DocumentRemark.serializer())

@Serializable
data class DocumentRemarkList(val comments: List<DocumentRemark>) {
    /** The server lists a reply twice: under its comment and as a row of its own. */
    val threads: List<DocumentRemark> get() = comments.filter { it.parentId == null }
}

@Serializable
data class DocumentRemarkReply(val comment: DocumentRemark)

/**
 * A document sent out to be signed. Only who and where they've got to is read: the same answer
 * holds each signer's private signing link and signature.
 */
@Serializable
data class DocumentSigning(
    val id: String,
    val status: String,
    val sentAt: Timestamp? = null,
    val completedAt: Timestamp? = null,
    val signers: List<Signer>,
) {
    @Serializable
    data class Signer(
        val id: String,
        val name: String,
        val role: String,
        /** `PENDING`, `VIEWED`, `SIGNED` or `DECLINED`. */
        val status: String,
        val signedAt: Timestamp? = null,
    ) {
        val statusLabel: String
            get() = when (status) {
                "SIGNED" -> "Signed"
                "DECLINED" -> "Declined"
                "VIEWED" -> "Opened"
                else -> "Not opened"
            }
    }

    val statusLabel: String
        get() = when (status) {
            "COMPLETED" -> "Signed by everyone"
            "DECLINED" -> "Declined"
            "EXPIRED" -> "Expired"
            else -> "Waiting for signatures"
        }

    companion object {
        /** The one that counts: newest first from the server, past any draft or one taken back. */
        fun current(requests: List<DocumentSigning>): DocumentSigning? =
            requests.firstOrNull { it.status == "COMPLETED" } ?: requests.firstOrNull { it.status != "DRAFT" && it.status != "REVOKED" }
    }
}

@Serializable
internal data class DocumentSigningList(val requests: List<DocumentSigning>)

@Serializable
data class DocumentShareReply(
    val isShared: Boolean,
    val shareToken: String? = null,
    /** A path on Foundry, or a full address on the business's own domain. */
    val url: String? = null,
)

/** `POST /api/proposals/bulk` answers 200 even when a document was refused; the reason is per document. */
@Serializable
data class DocumentBulkReply(val results: List<Result>) {
    @Serializable
    data class Result(val id: String, val ok: Boolean, val error: String? = null)

    val refusal: String? get() = results.firstOrNull { !it.ok }?.let { it.error ?: "Foundry couldn’t do that." }
}

/** A version of a Blocks document, kept when someone saved one. */
@Serializable
data class DocumentVersion(val id: String, val version: String, val changelog: String? = null, val createdAt: Timestamp)

@Serializable
data class DocumentVersionList(val versions: List<DocumentVersion>)

@Serializable
data class DocumentPaymentReply(val payment: FoundryDocument.Payment)

object DocumentsApi {
    fun documents(): Endpoint<FoundryDocumentList> = get("api/proposals")
    fun document(id: String): Endpoint<FoundryDocumentReply> = get("api/proposals/$id")
    fun views(id: String): Endpoint<DocumentViewsReply> = get("api/documents/$id/analytics")
    fun comments(id: String): Endpoint<DocumentRemarkList> = get("api/documents/$id/comments")

    /** Newest first. */
    fun versions(id: String): Endpoint<DocumentVersionList> = get("api/documents/$id/versions")

    fun addComment(id: String, body: String, replyingTo: String? = null): Endpoint<DocumentRemarkReply> =
        send(HttpMethod.POST, "api/documents/$id/comments", CommentBody(body, replyingTo))

    fun setComment(id: String, commentId: String, resolved: Boolean): Endpoint<Empty> =
        send(HttpMethod.PATCH, "api/documents/$id/comments/$commentId", mapOf("resolved" to resolved))

    /** Needs `docs.share`. Sharing again hands back the same link. */
    fun share(id: String, on: Boolean): Endpoint<DocumentShareReply> =
        request(if (on) HttpMethod.POST else HttpMethod.DELETE, "api/documents/$id/share")

    /** Your own star. Needs `docs.manage`. */
    fun setFavorite(id: String, on: Boolean): Endpoint<Empty> =
        send(HttpMethod.POST, "api/proposals/$id/favorite", mapOf("isFavorite" to on))

    /** ⚠️ For good, with its versions, comments and signatures. The server refuses a signed one. */
    fun delete(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/proposals/$id/delete")

    /** Needs `docs.manage`, and to be its owner or an Admin. */
    fun archive(id: String): Endpoint<Empty> = request(HttpMethod.POST, "api/proposals/$id/archive")

    /** The only way back from the archive. The document returns as a draft. */
    fun unarchive(id: String): Endpoint<DocumentBulkReply> =
        send(HttpMethod.POST, "api/proposals/bulk", BulkBody(listOf(id), "unarchive"))

    /** A business-suite invoice, by an Admin. */
    fun setInvoicePaid(id: String, paid: Boolean): Endpoint<DocumentPaymentReply> =
        send(HttpMethod.PATCH, "api/documents/$id/suite-payment", mapOf("paid" to paid))

    @Serializable private data class CommentBody(val body: String, val parentId: String?)
    @Serializable private data class BulkBody(val ids: List<String>, val action: String)
}

/** The Word file itself. */
suspend fun ApiClient.pressFile(documentId: String): ByteArray =
    FoundryDocument.pressBytes(download("api/documents/$documentId/file")) ?: throw ApiError.Transport("This document has nothing in it yet.")

/** Read without `send`, which keeps answers on disk: this one carries private signing links. */
suspend fun ApiClient.documentSigning(id: String): DocumentSigning? {
    val file = download("api/documents/$id/signature-requests")
    return try {
        FoundryDocument.signing(file.data)
    } catch (_: IllegalArgumentException) {
        // The parser quotes what it was reading, which here can be a signing link.
        throw ApiError.Undecodable("GET signature-requests")
    }
}
