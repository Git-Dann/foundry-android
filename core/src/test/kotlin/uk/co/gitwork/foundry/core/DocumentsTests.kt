package uk.co.gitwork.foundry.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.DownloadedFile
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.model.*

/** Documents, as Foundry sends them. */
class DocumentsTests {
    private inline fun <reified T> decode(json: String): T = FoundryJson.decodeFromString(json)
    private fun sent(endpoint: Endpoint<*>): JsonElement = json(endpoint.body!!.decodeToString())
    private fun json(text: String): JsonElement = FoundryJson.parseToJsonElement(text)

    @Test fun `the library, with a type and a status the app has never heard of`() {
        val list = decode<FoundryDocumentList>("""
        {"proposals":[
          {"id":"d1","title":"Winter invoice","clientName":"Northwind","productName":"Site","status":"SENT","updatedAt":"2026-12-22T09:00:00.000Z",
           "templateName":null,"ownerName":"Leo Grant","documentNumber":"DOC-2026-014","documentType":"PRESS","labels":[],"parentId":null,"isFavorite":false,
           "sectionCount":0,"visibility":"WORKSPACE","sharedWithCount":0,"payment":{"total":1200.5,"dueAt":"2027-01-10","paidAt":null},"access":"owner"},
          {"id":"d2","title":"New thing","clientName":null,"status":"PONDERING","updatedAt":"2026-12-21T09:00:00.000Z","documentType":"HOLOGRAM","payment":null,"access":"admin"}
        ]}
        """).proposals
        assertEquals(FoundryDocument.Kind.PRESS, list[0].documentType)
        assertEquals(FoundryDocument.Status.SENT, list[0].status)
        assertTrue(list[0].isMine)
        assertEquals(false, list[0].payment?.isPaid)
        assertNotNull(list[0].payment?.due)
        assertTrue(list[0].matches("northwind 014"))
        assertTrue(list[0].matches("wíntêr"))
        assertFalse(list[0].matches("harbour"))
        assertEquals(FoundryDocument.Kind.OTHER, list[1].documentType)
        assertEquals(FoundryDocument.Status.UNKNOWN, list[1].status)
        assertFalse(list[1].isMine)
    }

    @Test fun `a document's own page, its sections and costs ignored`() {
        val detail = decode<FoundryDocumentReply>("""
        {"proposal":{"id":"d1","workspaceId":"w","ownerId":"u","documentType":"SOW","status":"ACCEPTED","title":"Scope","summary":"","version":"v1.2",
          "shareToken":"abcdefghijklmnop1234","isShared":true,"createdAt":"2026-12-01T09:00:00.000Z","updatedAt":"2026-12-22T09:00:00.000Z",
          "sections":[{"key":"costing","data":{"rows":[]}}],"costLineItems":[],"links":[]}}
        """).proposal
        assertEquals("v1.2", detail.version)
        assertEquals(FoundryDocument.Status.ACCEPTED, detail.status)
        assertEquals("/docs/abcdefghijklmnop1234", detail.sharePath)
        // Reading it ourselves must not count as the client reading it.
        assertEquals("/docs/abcdefghijklmnop1234?print=1", detail.readPath)
        val off = detail.copy(isShared = false) // the token outlives the sharing
        assertNull(off.sharePath)
        assertNull(off.readPath)
    }

    @Test fun `who's opened it`() {
        val views = decode<DocumentViewsReply>("""
        {"analytics":{"documentId":"d1","totalViews":5,"uniqueVisitors":2,"returningVisitors":1,"firstViewedAt":"2026-12-20T09:00:00.000Z",
          "lastViewedAt":"2026-12-22T09:00:00.000Z","avgDurationMs":64000,"totalDwellMs":320000,"status":"SENT","isShared":true,"sharedAt":"2026-12-19T09:00:00.000Z",
          "acceptedAt":null,"declinedAt":null,"timeToFirstOpenMs":100,"sections":[],"devices":[],"browsers":[],"locations":[],"pages":[],"links":[],
          "recentVisits":[{"id":"v1","createdAt":"2026-12-22T09:00:00.000Z","durationMs":null,"visitorLabel":"Leeds, GB","device":"mobile","browser":"Safari","os":"iOS","country":"GB","city":"Leeds","sectionsViewed":3}]}}
        """).analytics
        assertEquals(5, views.totalViews)
        assertEquals(2, views.uniqueVisitors)
        assertNull(views.acceptedAt)
        assertEquals("Leeds, GB", views.recentVisits[0].visitorLabel)
        assertNull(views.recentVisits[0].durationMs)
    }

    @Test fun `comments, with a reply listed once`() {
        val list = decode<DocumentRemarkList>("""
        {"comments":[
          {"id":"c1","documentId":"d1","sectionId":null,"parentId":null,"authorKind":"PUBLIC","authorName":"Mia Hart","authorEmail":"mia@example.com","authorUserId":null,
           "body":"Can we start later?","status":"OPEN","createdAt":"2026-12-22T09:00:00.000Z","resolvedAt":null,"resolvedBy":null,
           "replies":[{"id":"c2","documentId":"d1","sectionId":null,"parentId":"c1","authorKind":"WORKSPACE","authorName":"Leo Grant","authorEmail":null,"authorUserId":"u1",
             "body":"Yes","status":"OPEN","createdAt":"2026-12-22T10:00:00.000Z","resolvedAt":null,"resolvedBy":null}]},
          {"id":"c2","documentId":"d1","sectionId":null,"parentId":"c1","authorKind":"WORKSPACE","authorName":"Leo Grant","authorEmail":null,"authorUserId":"u1",
           "body":"Yes","status":"OPEN","createdAt":"2026-12-22T10:00:00.000Z","resolvedAt":null,"resolvedBy":null,"replies":[]}]}
        """)
        assertEquals(listOf("c1"), list.threads.map { it.id })
        assertTrue(list.threads[0].isFromReader)
        assertEquals(listOf("c2"), list.threads[0].replies.map { it.id })
        val posted = decode<DocumentRemarkReply>(
            """{"comment":{"id":"c3","authorKind":"WORKSPACE","authorName":"Leo Grant","body":"Hi","status":"RESOLVED","createdAt":"2026-12-22T10:00:00.000Z","replies":null}}""",
        ).comment
        assertTrue(posted.replies.isEmpty() && posted.isResolved)
    }

    @Test fun `signing, past a draft and one taken back, and a finished one wins`() {
        fun signing(first: String) = FoundryDocument.signing("""
        {"requests":[
          {"id":"r3","status":"$first","sentAt":null,"completedAt":null,"signers":[]},
          {"id":"r2","status":"REVOKED","sentAt":"2026-12-20T09:00:00.000Z","completedAt":null,"signers":[]},
          {"id":"r1","status":"COMPLETED","sentAt":"2026-12-19T09:00:00.000Z","completedAt":"2026-12-21T09:00:00.000Z","documentSnapshot":{"a":1},
           "signers":[{"id":"s1","name":"Mia Hart","email":"mia@example.com","role":"Client","accessToken":"never-read","status":"SIGNED","signedAt":"2026-12-21T09:00:00.000Z"}]}]}
        """.toByteArray())
        assertEquals("r1", signing("DRAFT")?.id)
        assertEquals("Signed", signing("SENT")?.signers?.first()?.statusLabel)
        assertNull(FoundryDocument.signing("""{"requests":[]}""".toByteArray()))
        assertThrows(SerializationException::class.java) { FoundryDocument.signing("{}".toByteArray()) }
    }

    @Test fun `an empty Word document answers with JSON, which is not a file`() {
        assertNull(FoundryDocument.pressBytes(DownloadedFile("{}".toByteArray(), "application/json", null)))
        assertNotNull(FoundryDocument.pressBytes(DownloadedFile(byteArrayOf(0x50, 0x4B), "application/zip", null)))
    }

    @Test fun `unarchiving goes through the bulk route, which refuses inside a 200`() {
        val endpoint = DocumentsApi.unarchive("d1")
        assertEquals(HttpMethod.POST, endpoint.method)
        assertEquals("api/proposals/bulk", endpoint.path)
        assertEquals(json("""{"ids":["d1"],"action":"unarchive"}"""), sent(endpoint))
        val refused = decode<DocumentBulkReply>(
            """{"results":[{"id":"d1","ok":false,"error":"Only the document's owner or an admin can archive it."}],"summary":{"ok":0,"failed":1}}""",
        )
        assertEquals("Only the document's owner or an admin can archive it.", refused.refusal)
        assertNull(decode<DocumentBulkReply>("""{"results":[{"id":"d1","ok":true}],"summary":{"ok":1,"failed":0}}""").refusal)
    }

    @Test fun `only what the web can share`() {
        assertEquals(listOf(FoundryDocument.Kind.DECK, FoundryDocument.Kind.GRID), FoundryDocument.Kind.entries.filter { !it.canBeShared })
    }

    @Test fun `what each change sends`() {
        val share = DocumentsApi.share("d1", on = true)
        assertEquals(HttpMethod.POST, share.method)
        assertEquals("api/documents/d1/share", share.path)
        assertEquals(HttpMethod.DELETE, DocumentsApi.share("d1", on = false).method)
        assertEquals(HttpMethod.POST, DocumentsApi.archive("d1").method)
        assertEquals("api/proposals/d1/archive", DocumentsApi.archive("d1").path)
        assertEquals(json("""{"body":"Hello"}"""), sent(DocumentsApi.addComment("d1", "Hello")))
        assertEquals(json("""{"body":"Yes","parentId":"c1"}"""), sent(DocumentsApi.addComment("d1", "Yes", replyingTo = "c1")))
        val resolve = DocumentsApi.setComment("d1", "c1", resolved = true)
        assertEquals(HttpMethod.PATCH, resolve.method)
        assertEquals("api/documents/d1/comments/c1", resolve.path)
        assertEquals(json("""{"resolved":true}"""), sent(resolve))
        assertEquals("/docs/t", decode<DocumentShareReply>("""{"shareToken":"t","url":"/docs/t","isShared":true}""").url)
        assertNull(decode<DocumentShareReply>("""{"isShared":false}""").url)
    }
}
