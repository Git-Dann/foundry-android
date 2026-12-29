package uk.co.gitwork.foundry.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.*

/** Client records decode as the server sends them. */
class ClientTests {
    private inline fun <reified T> decode(json: String): T = FoundryJson.decodeFromString(json)

    @Test fun `a list item without money access - money fields null, the rest present`() {
        val c = decode<ClientList>("""
        {"clients":[{"id":"c1","name":"Northwind","slug":"northwind","createdAt":"2026-01-02T10:00:00.000Z",
        "updatedAt":"2026-12-20T09:30:00.000Z","source":"MANUAL","status":"ACTIVE","proposalCount":2,
        "googleDriveFolderUrl":null,"clickupUrl":null,"hasCareClient":false,"repoUrls":[],"devCount":3,
        "people":[{"id":"u1","name":"Sam Hill","avatarUrl":null}],"brandColour":"#0E7490",
        "monthlyCost":null,"workingDays":null,"retainerDays":null,"retainerDaysUsed":null,
        "pulseHealthScore":82,"pulseScanId":"s1","launchpad":{"percent":60,"needed":5,"outstanding":["Logo"]},
        "health":{"level":"amber","reasons":["2 tasks overdue"]},"engagementType":"RETAINER","endDate":null}]}
        """).clients.first()
        assertEquals("northwind", c.slug)
        assertEquals(3, c.devCount)
        assertEquals("Sam Hill", c.people?.first()?.name)
        assertEquals("amber", c.health?.level)
        assertEquals(60, c.launchpad?.percent)
        assertEquals("Retainer", c.engagementLabel)
        assertNull(c.monthlyCost)
        assertNull(c.retainerDays)
    }

    @Test fun `a client derived from proposals has no manual-only fields, and still decodes`() {
        val c = decode<ClientList>("""
        {"clients":[{"id":"client_acme","name":"Acme","slug":"acme","createdAt":"2026-01-02T10:00:00.000Z",
        "updatedAt":"2026-01-02T10:00:00.000Z","source":"SUGGESTED","status":"ACTIVE","proposalCount":1,
        "devCount":0,"people":[],"brandColour":null,"pulseHealthScore":null,"launchpad":null,"health":null}]}
        """).clients.first()
        assertNull(c.engagementType)
        assertNull(c.engagementLabel)
    }

    @Test fun `the detail record, with placements and lifecycle`() {
        val d = decode<ClientDetail>("""
        {"client":{"id":"c1","slug":"northwind","name":"Northwind","status":"ACTIVE","website":"https://northwind.example",
        "city":"Leeds","country":"UK","primaryContactName":"Ana","primaryContactEmail":"ana@northwind.example",
        "primaryContactPhone":null,"googleDriveFolderUrl":null,"slackInternalChannelName":"northwind-team",
        "engagementType":"PHASED","endDate":"2027-03-31","createdAt":"2026-01-02T10:00:00.000Z",
        "retainerDays":10,"retainerDaysUsed":4,"bank":{"onFile":true,"currency":"GBP","accountNumberLast4":"1234"}},
        "lifecycle":[{"id":"l1","label":"Contract signed","detail":"SOW v2","at":"2026-02-01T00:00:00.000Z","status":"done"}],
        "placements":[{"id":"p1","candidateId":"x","candidateName":"Priya","candidateJobTitle":"iOS developer",
        "candidateStack":["Swift"],"candidateAvatarUrl":null,"candidateUserId":null,"clientName":"Northwind",
        "projectName":"App","startDate":"2026-03-01T00:00:00.000Z","endDate":null,"allocationPercent":100,
        "notes":null,"updatedAt":"2026-03-01T00:00:00.000Z"},
        {"id":"p2","candidateId":"y","candidateName":"Old","candidateJobTitle":null,"candidateStack":[],
        "candidateAvatarUrl":null,"candidateUserId":null,"clientName":"Northwind","projectName":"App",
        "startDate":"2025-01-01T00:00:00.000Z","endDate":"2025-06-01T00:00:00.000Z","allocationPercent":50,
        "notes":null,"updatedAt":"2025-06-01T00:00:00.000Z"}],
        "platforms":[],"designs":[],"documentLinks":[],"proposals":[],"proofDocuments":[],"pulseScans":[],
        "supportClient":null,"studies":[],"touchpoints":[]}
        """)
        assertEquals("Leeds", d.client.city)
        assertNotNull(d.client.endDate)
        assertEquals("done", d.lifecycle.first().status)
        assertEquals(listOf("Priya"), d.currentPlacements.map { it.candidateName })
    }

    @Test fun `projects, with money hidden`() {
        val p = decode<ClientProjects>("""
        {"projects":[{"id":"pr1","clientId":"c1","name":"Checkout rebuild","status":"ACTIVE",
        "startDate":"2026-10-01T00:00:00.000Z","endDate":"2027-01-31T00:00:00.000Z",
        "document":{"id":"d1","title":"SOW"},"progress":{"tasks":20,"done":12,"share":0.6,
        "estimate":null},"timeShare":0.7,"releases":[{"id":"r1","label":"2.4"}],"categories":[],
        "sharedWith":[],"money":null,"createdAt":"2026-10-01T00:00:00.000Z","updatedAt":"2026-12-01T00:00:00.000Z"}],
        "documents":null,"canSeeMoney":false}
        """)
        val first = p.projects.first()
        assertEquals(0.6, first.progress.share)
        assertEquals("Active", first.statusLabel)
        assertNull(first.money)
        assertFalse(p.canSeeMoney)
    }

    @Test fun `facts - hidden and superseded ones are left out of what's shown`() {
        val f = decode<ClientFacts>("""
        {"facts":[
         {"id":"f1","kind":"decision","text":"Launch on 6 Jan","sourceType":"meeting","sourceId":"m1","sourceTitle":"Weekly","sourceDate":"2026-12-18T10:00:00.000Z","price":false,"supersededById":null,"supersededAt":null,"hiddenAt":null},
         {"id":"f2","kind":"fact","text":"Old date","sourceType":"meeting","sourceId":"m0","sourceTitle":"Kickoff","sourceDate":"2026-11-01T10:00:00.000Z","price":false,"supersededById":"f1","supersededAt":"2026-12-18T10:00:00.000Z","hiddenAt":null},
         {"id":"f3","kind":"fact","text":"Hidden","sourceType":"request","sourceId":"q1","sourceTitle":"Bug","sourceDate":"2026-10-01T10:00:00.000Z","price":false,"supersededById":null,"supersededAt":null,"hiddenAt":"2026-10-02T10:00:00.000Z"}
        ],"pricedHidden":2,"canHide":true}
        """)
        assertEquals(listOf("f1"), f.current.map { it.id })
        assertTrue(f.current.first().isDecision)
        assertEquals(2, f.pricedHidden)
    }

    @Test fun `the delivery timeline, newest first across weeks`() {
        val t = decode<DeliveryTimeline>("""
        {"clientName":"Northwind","contacts":[],"weeks":[
          {"start":"2026-12-14","label":"Last week","items":[{"id":"a","kind":"done","at":"2026-12-15T10:00:00.000Z","title":"Login","detail":null,"href":null,"people":["Sam"],"group":"2.4"}],"counts":{"done":1}},
          {"start":"2026-12-21","label":"This week","items":[{"id":"b","kind":"shipped","at":"2026-12-21T10:00:00.000Z","title":"2.3","detail":null,"href":"/app/x","people":[],"group":null}],"counts":{"shipped":1}}],
         "state":{"inProgress":[{"id":"t1","title":"Checkout","group":null,"people":["Sam"],"dueDate":"2026-12-23"}],"upNext":[],
          "waitingOnClient":[{"id":"w1","title":"Keys","need":"Sandbox keys","since":"2026-12-10T00:00:00.000Z","href":null}],
          "nextRelease":{"label":"2.4","endDate":"2027-01-06T00:00:00.000Z","done":5,"total":8}},
         "from":"2026-11-30T00:00:00.000Z","readAt":"2026-12-22T10:00:00.000Z","failed":[]}
        """)
        assertEquals(listOf("b", "a"), t.recent.map { it.id })
        assertEquals("Released", t.recent.first().kindLabel)
        assertEquals(8, t.state.nextRelease?.total)
        assertEquals("Sandbox keys", t.state.waitingOnClient.first().need)
    }

    /** The server answers with active clients unless it's asked for others. */
    @Test fun `leads and paused clients are asked for by status`() {
        assertEquals(emptyList<Any>(), ClientsApi.list().query)
        assertEquals(listOf("status" to "LEAD"), ClientsApi.list(status = "LEAD").query)
        assertEquals(listOf("status" to "INACTIVE"), ClientsApi.list(status = "INACTIVE").query)
    }

    @Test fun `client endpoints build the right paths`() {
        assertEquals("api/clients/northwind", ClientDetailApi.client("northwind").path)
        assertEquals("api/clients/a%20b/facts", ClientDetailApi.facts("a b").path)
        assertEquals("6", ClientDetailApi.deliveryTimeline("n", weeks = 6).query.first().second)
    }
}
