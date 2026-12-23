package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.*
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class ClientDraftTests {
    private fun json(text: String): JsonElement = FoundryJson.parseToJsonElement(text)
    private fun body(endpoint: Endpoint<*>): JsonElement = json(endpoint.body!!.decodeToString())
    private fun sent(changes: ClientChanges) = body(ClientsApi.edit("a b", changes))

    @Test fun `only what changed is sent`() {
        val before = ClientDraft(name = "Acme", city = "Leeds", engagementType = "PHASED")
        assertEquals(json("""{"website":"acme.com","city":""}"""), sent(before.copy(website = " acme.com ", city = "").changes(before)))
        assertEquals(json("""{"engagementType":null}"""), sent(before.copy(engagementType = null).changes(before)))
        assertEquals(json("{}"), sent(before.changes(before)))
    }

    @Test fun `a new client`() {
        val changes = ClientDraft(name = "Acme").changes(null)
        assertEquals(json("""{"name":"Acme"}"""), sent(changes))
        assertEquals("api/clients", ClientsApi.add(changes).path)
        assertEquals("api/clients/a%20b", ClientsApi.edit("a b", changes).path)
    }

    @Test fun `pausing and wrong facts`() {
        assertEquals(json("""{"status":"INACTIVE","pauseNote":"Phase 1 done"}"""), body(ClientsApi.pause("a", "Phase 1 done")))
        assertEquals(json("""{"status":"ACTIVE"}"""), body(ClientsApi.activate("a")))
        assertEquals(json("""{"id":"f","hidden":true}"""), body(ClientDetailApi.hideFact("a", "f", true)))
    }

    @Test fun `a project's dates`() {
        fun sent(draft: ProjectDraft) = body(ProjectsApi.edit("a", "p", draft))
        val none = FieldChange.clear
        assertEquals(json("""{"name":"MVP","status":"ACTIVE"}"""), sent(ProjectDraft("MVP", "ACTIVE", null)))
        assertEquals(
            json("""{"name":"MVP","status":"DONE","startDate":"2026-12-01","endDate":null}"""),
            sent(ProjectDraft("MVP", "DONE", "2026-12-01", none)),
        )
        // A document sets the budget, so a typed one never goes with it.
        assertEquals(
            json("""{"name":"MVP","status":"DONE","documentId":"d1"}"""),
            sent(ProjectDraft("MVP", "DONE", null, documentId = FieldChange("d1"), budget = ProjectDraft.Budget.Amount(5.0, "GBP"))),
        )
        assertEquals(
            json("""{"name":"MVP","status":"DONE","documentId":null,"budgetAmount":4800.5,"budgetCurrency":"EUR"}"""),
            sent(ProjectDraft("MVP", "DONE", null, documentId = none, budget = ProjectDraft.Budget.Amount(4800.5, "EUR"))),
        )
        assertEquals(
            json("""{"name":"MVP","status":"DONE","budgetAmount":null,"budgetCurrency":null}"""),
            sent(ProjectDraft("MVP", "DONE", null, budget = ProjectDraft.Budget.None)),
        )
        assertEquals("2026-07-01", ProjectDraft.day(Instant.ofEpochSecond(1_782_860_400), ZoneId.of("Europe/London")))
    }

    @Test fun `an amount typed by hand`() {
        assertEquals(48_000.5, MoneyEntry.amount("48,000.50", most = 1_000_000.0, Locale.UK))
        assertEquals(48_000.5, MoneyEntry.amount("48.000,50", most = 1_000_000.0, Locale.GERMANY))
        assertNull(MoneyEntry.amount("0", most = 10.0, Locale.UK))
        assertNull(MoneyEntry.amount("11", most = 10.0, Locale.UK))
    }

    @Test fun `placing a developer`() {
        val place = PlacementsApi.place("d 1", clientId = "c", clientName = "Acme", from = Instant.EPOCH)
        assertEquals("api/codeclear/candidates/d%201/placements", place.path)
        val sent = body(place).jsonObject
        assertEquals("c", sent["clientId"]?.jsonPrimitive?.content)
        assertTrue(sent["startDate"]!!.jsonPrimitive.content.startsWith("1970-01-01T00:00:00"))
        assertEquals("api/codeclear/candidates/d/placements/p", PlacementsApi.end("p", developerId = "d", on = Instant.now()).path)
        val list = """{"items":[{"id":"d","name":"Mina","primaryStack":"","photoUrl":null,"currentClients":[{"id":null,"name":"Old","slug":null}]}]}"""
        assertEquals("Old", FoundryJson.decodeFromString<DeveloperList>(list).items.first().currentClients.first().name)
    }

    @Test fun `pages on the web`() {
        val base = "https://foundry.example/".toHttpUrl()
        assertEquals("https://foundry.example/app/portal/acme", base.portalUrl("acme").toString())
        assertEquals("https://foundry.example/app/portal/acme/tasks", base.boardUrl("acme").toString())
        assertEquals("https://foundry.example/wiki/acme", base.wikiUrl("acme").toString())
        val page = base.wikiUrl("acme", section = "pages", page = "p 1")
        assertEquals("https://foundry.example/wiki/acme?section=pages&page=p%201", page.toString())
        assertEquals(json("""{"path":"/wiki/acme?section=pages&page=p%201"}"""), body(WikiApi.webSession(page)))
    }
}
