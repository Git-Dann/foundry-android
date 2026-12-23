package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.model.*

class DocumentActionsTests {
    private fun sent(endpoint: Endpoint<*>): JsonElement = json(endpoint.body!!.decodeToString())
    private fun json(text: String): JsonElement = FoundryJson.parseToJsonElement(text)

    @Test fun `the routes and what they are sent`() {
        val star = DocumentsApi.setFavorite("d", true)
        assertEquals(HttpMethod.POST, star.method)
        assertEquals("api/proposals/d/favorite", star.path)
        assertEquals(json("""{"isFavorite":true}"""), sent(star))
        val paid = DocumentsApi.setInvoicePaid("d", false)
        assertEquals(HttpMethod.PATCH, paid.method)
        assertEquals("api/documents/d/suite-payment", paid.path)
        assertEquals(json("""{"paid":false}"""), sent(paid))
        assertEquals(HttpMethod.DELETE, DocumentsApi.delete("d").method)
        assertEquals("api/proposals/d/delete", DocumentsApi.delete("d").path)
        assertEquals(json("""{"projectName":"New"}"""), sent(PulseApi.rename("s", "New")))
        assertEquals(HttpMethod.DELETE, PulseApi.delete("s").method)
        assertEquals("api/pulse/scans/s", PulseApi.delete("s").path)
    }

    @Test fun `a payment reply reads without its total`() {
        val reply = FoundryJson.decodeFromString<DocumentPaymentReply>(
            """{"payment":{"total":1200,"dueAt":"2027-01-10","paidAt":"2026-12-23T18:00:00.000Z"}}""",
        )
        assertTrue(reply.payment.isPaid)
        assertNotNull(reply.payment.due)
    }

    @Test fun `scanning again sends the same thing`() {
        val scan = FoundryJson.decodeFromString<PulseScan>(
            """{"id":"s","projectName":"Site","clientId":"c1","inputType":"URL","inputUrl":"https://a.com","platform":"SAAS","status":"COMPLETED","startedAt":"2026-12-23T18:00:00.000Z","isShared":false,"checks":[]}""",
        )
        val again = PulseApi.rescan(PulseRescan(scan))
        assertEquals("api/pulse/scans", again.path)
        assertEquals(json("""{"projectName":"Site","inputType":"URL","inputUrl":"https://a.com","platform":"SAAS","clientId":"c1"}"""), sent(again))
        assertEquals("api/pulse/scans/s/retry", PulseApi.retry("s").path)
    }
}
