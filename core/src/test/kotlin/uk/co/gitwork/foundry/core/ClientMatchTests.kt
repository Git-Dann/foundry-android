package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.co.gitwork.foundry.core.model.ClientMatch
import uk.co.gitwork.foundry.core.model.ClientSummary

class ClientMatchTests {
    private val clients = listOf("Harbour Health", "Harbour Bikes", "Northwind Outdoors", "Caf\u00E9 Lumi\u00E8re", "O\u2019Dell & Sons", "Tidewater")
        .map { ClientSummary(it, it.lowercase().replace(Regex("[^a-z]+"), "-"), it, "ACTIVE") }

    private fun find(said: String) = when (val match = ClientMatch.find(said, clients)) {
        is ClientMatch.One -> listOf(match.client.name)
        is ClientMatch.Several -> listOf("which?") + match.clients.map { it.name }
        is ClientMatch.None -> listOf("none") + match.near.map { it.name }
    }

    @Test fun `a name as people say it`() {
        assertEquals(listOf("Harbour Health"), find("harbour health"))
        assertEquals(listOf("Northwind Outdoors"), find("Northwind"))
        assertEquals(listOf("Northwind Outdoors"), find("the Northwind Outdoors project"))
        assertEquals(listOf("Caf\u00E9 Lumi\u00E8re"), find("cafe lumiere"))
        assertEquals(listOf("O\u2019Dell & Sons"), find("ODell and Sons"))
        assertEquals(listOf("Tidewater"), find("Tide water"))
    }

    @Test fun `two that fit are both offered, never guessed between`() =
        assertEquals(listOf("which?", "Harbour Health", "Harbour Bikes"), find("Harbour"))

    @Test fun `one that's nearly right is offered, not used`() {
        assertEquals(listOf("none", "Northwind Outdoors"), find("Northwynd"))
        assertEquals(listOf("none"), find("Zephyr"))
        assertEquals(listOf("none"), find("  "))
    }
}
