package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.model.*

private fun sent(endpoint: Endpoint<*>): JsonObject = FoundryJson.parseToJsonElement(endpoint.body!!.decodeToString()).jsonObject

class WikiMonitorDraftTests {
    @Test fun `a website gets its scheme and is trimmed`() {
        val ready = WikiMonitorDraft(name = " Site ", target = " example.com/health ").ready!!
        assertEquals("Site", ready.name)
        assertEquals("https://example.com/health", ready.target)
        assertEquals("http://example.com", WikiMonitorDraft(name = "Site", target = "http://example.com").ready?.target)
    }

    @Test fun `an address that cannot be checked is not ready`() {
        for (target in listOf("", "   ", "localhost", "ftp://example.com", "two words.com")) {
            assertNull(target, WikiMonitorDraft(name = "Site", target = target).ready)
        }
    }

    @Test fun `a port needs a host and a number`() {
        fun ready(target: String) = WikiMonitorDraft(name = "DB", type = WikiMonitorDraft.Kind.TCP, target = target).ready != null
        assertTrue(ready("db.example.com:5432"))
        assertFalse(ready("db.example.com"))
        assertFalse(ready(":5432"))
        assertFalse(ready("db.example.com:0"))
        assertFalse(ready("db.example.com:70000"))
    }

    @Test fun `a heartbeat keeps its type and address`() {
        val ready = WikiMonitorDraft(name = "Nightly", type = null, target = null).ready!!
        val sent = sent(WikiMonitorsApi.edit(WikiDoor.Team("a"), "m", ready))
        assertNull(sent["type"])
        assertNull(sent["target"])
        assertEquals("Nightly", sent.text("name"))
    }

    @Test fun `the routes`() {
        val add = WikiMonitorsApi.add(WikiDoor.Team("a"), WikiMonitorDraft(name = "Site", target = "https://a.com"))
        assertEquals(HttpMethod.POST, add.method)
        assertEquals("api/clients/a/wiki/monitors", add.path)
        assertEquals("production", sent(add).text("environment"))
        assertEquals("api/clients/a/wiki/monitors/m", WikiMonitorsApi.delete(WikiDoor.Team("a"), "m").path)
        assertEquals(HttpMethod.DELETE, WikiMonitorsApi.delete(WikiDoor.Team("a"), "m").method)
        assertEquals("api/clients/a/wiki/intake-items/r", WikiRequestsApi.delete(WikiDoor.Team("a"), "r").path)
        assertEquals("api/clients/a/wiki/changelog/c", WikiChangelogApi.delete(WikiDoor.Team("a"), "c").path)
    }

    @Test fun `an unchanged date is left out of a changelog edit`() {
        val sent = sent(WikiChangelogApi.edit(WikiDoor.Team("a"), "c", WikiChangeEdit(version = "1.0", title = "T", body = "", releasedAt = null)))
        assertNull(sent["releasedAt"])
        assertEquals("", sent.text("body"))
    }

    /** A site that's down takes up to 40 seconds to answer, past the usual limit. */
    @Test fun `adding and checking wait for the check`() {
        assertEquals(60L, WikiMonitorsApi.add(WikiDoor.Team("a"), WikiMonitorDraft()).timeoutSeconds)
        assertEquals(60L, WikiMonitorsApi.run(WikiDoor.Team("a"), "m").timeoutSeconds)
    }

    @Test fun `a monitor's own settings fill the form`() {
        val monitor = ClientWiki.Monitor(id = "m", name = "DB", type = "tcp", target = "db.example:1", environment = "STAGING", intervalMinutes = 15)
        assertEquals(
            WikiMonitorDraft("DB", WikiMonitorDraft.Kind.TCP, "db.example:1", WikiMonitorEnvironment.STAGING, 15),
            WikiMonitorDraft.of(monitor),
        )
        val heartbeat = WikiMonitorDraft.of(ClientWiki.Monitor(id = "h", name = "Nightly", type = "HEARTBEAT", target = "x"))
        assertEquals(WikiMonitorDraft("Nightly", type = null, target = null), heartbeat)
    }
}

class WikiMentionTests {
    private val people = listOf(WikiMentionable("team:1", "Priya Shah", "TEAM"), WikiMentionable("client:2", "Shane Poole", "CLIENT"))

    @Test fun `names are found by any word`() {
        assertEquals(listOf("client:2", "team:1"), WikiMentionable.matching("sha", people).map { it.id })
        assertEquals(listOf("team:1"), WikiMentionable.matching("pri", people).map { it.id })
        assertTrue(WikiMentionable.matching("zz", people).isEmpty())
    }

    /** Someone whose name was deleted again from the reply isn't told. */
    @Test fun `only names still in the reply are sent`() {
        val words = WikiRequestsApi.reply(WikiDoor.Team("a"), "r", "Thanks @Priya Shah", mentions = people)
        assertEquals(FoundryJson.parseToJsonElement("""{"body":"Thanks @Priya Shah","mentionIds":["team:1"]}"""), sent(words))
        val form = WikiRequestsApi.reply(WikiDoor.Team("a"), "r", "@Shane Poole", mentions = people, jpeg = byteArrayOf(1)).body!!
        assertTrue("name=\"mentionIds\"\r\n\r\n[\"client:2\"]\r\n" in form.decodeToString())
    }
}
