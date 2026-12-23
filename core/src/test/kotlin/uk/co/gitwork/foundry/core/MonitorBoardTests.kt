package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.MonitorBoard
import uk.co.gitwork.foundry.core.model.MonitorBoard.State
import java.time.Instant

/** The monitor board, by the web page's own rules. */
class MonitorBoardTests {
    private fun monitor(id: String, status: String = "UP", stale: Boolean = false, alert: String? = null, env: String = "production") =
        MonitorBoard.Monitor(id = id, name = id, target = "", environment = env, status = status, stale = stale, alertKind = alert)

    private fun board(vararg clients: Pair<String, List<MonitorBoard.Monitor>>) =
        MonitorBoard(clients.map { (slug, monitors) -> MonitorBoard.Client(slug, slug, slug, monitors) }, incidents = emptyList(), readAt = Instant.now())

    @Test fun `as the server sends it`() {
        val board = FoundryJson.decodeFromString<MonitorBoard>("""
        {"readAt":"2026-12-23T17:00:00.000Z","openableClientIds":["c1"],
         "incidents":[{"id":"i1","monitorId":"m1","monitorName":"API","kind":"down","title":"API is down","startedAt":"2026-12-23T16:50:00.000Z",
           "resolvedAt":null,"acknowledgedAt":null,"acknowledgedByName":null,"status":"investigating","updates":[],"clientSlug":"northwind","clientName":"Northwind"}],
         "clients":[{"clientId":"c1","slug":"northwind","name":"Northwind","monitors":[{"id":"m1","name":"API","target":"https://x.test","environment":"production",
           "status":"DOWN","stale":false,"alertKind":"down","latencyMs":null,"statusCode":502,"error":"Bad gateway","checkedAt":"2026-12-23T16:59:00.000Z",
           "downSince":"2026-12-23T16:50:00.000Z","uptime24h":98.6}]},{"clientId":"c2","slug":"fieldnote","name":"Fieldnote","monitors":[]}]}
        """)
        assertEquals(listOf("northwind"), board.monitored.map { it.slug })
        assertEquals(listOf("fieldnote"), board.unmonitored.map { it.slug })
        assertEquals("1 service down", board.headline.text)
        assertTrue(board.canOpen("northwind"))
        assertFalse(board.canOpen("fieldnote"))
    }

    @Test fun `one that isn't being checked is never shown as its last result`() {
        assertEquals(State.STALE, monitor("a", "UP", stale = true).state)
        assertEquals(State.STALE, monitor("a", "DOWN", stale = true).state)
        assertEquals(State.FLAKY, monitor("a", "UP", alert = "flaky").state)
        assertEquals(State.PENDING, monitor("a", "UNKNOWN").state)
    }

    @Test fun `all systems operational only when every one was checked and answered`() {
        assertEquals(State.UP, board("a" to listOf(monitor("1"))).headline.state)
        assertEquals("1 service not being checked", board("a" to listOf(monitor("1"), monitor("2", stale = true))).headline.text)
        assertEquals("1 service degraded", board("a" to listOf(monitor("1", "DEGRADED"), monitor("2", stale = true))).headline.text)
        assertNull(board("a" to emptyList()).headline.state)
    }

    @Test fun `Gitwork first, then the worst, then by name`() {
        val all = board("zeta" to listOf(monitor("1", "DOWN")), "beta" to listOf(monitor("2")), "alpha" to listOf(monitor("3")), "gitwork" to listOf(monitor("4")))
        assertEquals(listOf("gitwork", "zeta", "alpha", "beta"), all.monitored.map { it.slug })
    }

    @Test fun `an environment keeps only the clients that have it`() {
        val all = board("a" to listOf(monitor("1"), monitor("2", env = "staging")), "b" to listOf(monitor("3")))
        assertEquals(listOf("production", "staging"), all.environments)
        assertEquals(listOf("a"), all.filtered("staging").clients.map { it.slug })
        assertEquals(all, all.filtered(null))
    }
}
