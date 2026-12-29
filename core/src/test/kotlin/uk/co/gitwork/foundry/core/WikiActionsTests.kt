package uk.co.gitwork.foundry.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.model.*
import java.time.Instant

private inline fun <reified T> decode(json: String): T = FoundryJson.decodeFromString(json)
private fun json(text: String): JsonElement = FoundryJson.parseToJsonElement(text)
private fun sent(endpoint: Endpoint<*>): JsonElement = json(endpoint.body!!.decodeToString())

/** Wiki changes, as the routes take them. */
class WikiRequestBodyTests {
    @Test fun `a request leaves out what wasn't filled in`() {
        val endpoint = WikiRequestsApi.add(WikiDoor.Team("north wind"), WikiRequestDraft(type = "BUG", title = "Blank map", categoryId = "ios"))
        assertEquals("api/clients/north%20wind/wiki/intake-items", endpoint.path)
        assertEquals(json("""{"type":"BUG","title":"Blank map","priority":"MEDIUM","categoryId":"ios"}"""), sent(endpoint))
    }

    @Test fun `status, reply, share and course request`() {
        assertEquals(json("""{"status":"CLOSED"}"""), sent(WikiRequestsApi.setStatus(WikiDoor.Team("n"), "r1", "CLOSED")))
        assertEquals(json("""{"body":"On it"}"""), sent(WikiRequestsApi.reply(WikiDoor.Team("n"), "r1", "On it")))
        assertEquals(json("""{"meetingId":"m1","shared":false}"""), sent(WikiMeetingsApi.share(WikiDoor.Team("n"), "m1", false)))
        assertEquals(json("""{"status":"SENT"}"""), sent(CourseRequestsApi.setStatus(WikiDoor.Team("n"), "c1", "SENT")))
    }

    @Test fun `a reply with a screenshot carries both in one form`() {
        val endpoint = WikiRequestsApi.reply(WikiDoor.Team("n"), "r1", "Like this", jpeg = "JPEG".toByteArray())
        val boundary = endpoint.contentType.substringAfter("boundary=")
        val text = endpoint.body!!.decodeToString()
        assertTrue(endpoint.contentType.startsWith("multipart/form-data"))
        assertTrue("name=\"body\"\r\n\r\nLike this\r\n--$boundary" in text)
        assertTrue("name=\"file\"; filename=\"Screenshot.jpg\"\r\nContent-Type: image/jpeg\r\n\r\nJPEG\r\n" in text)
        assertTrue(text.endsWith("--$boundary--\r\n"))
    }

    @Test fun `ending maintenance sends null, not nothing`() {
        assertEquals(
            json("""{"maintenanceUntil":null,"maintenanceNote":null}"""),
            sent(WikiMonitorsApi.setMaintenance(WikiDoor.Team("n"), "m", until = null, note = "x")),
        )
        val until = Instant.ofEpochSecond(1_800_000_000)
        assertEquals(
            "2027-01-15T08:00:00.000Z",
            sent(WikiMonitorsApi.setMaintenance(WikiDoor.Team("n"), "m", until, note = null)).jsonObject["maintenanceUntil"]?.jsonPrimitive?.content,
        )
    }

    @Test fun `incidents, changelog and updates`() {
        assertEquals(json("""{"action":"acknowledge"}"""), sent(WikiMonitorsApi.acknowledgeIncident(WikiDoor.Team("n"), "i")))
        assertEquals(
            json("""{"action":"update","status":"monitoring","message":"Watching","isPublic":false}"""),
            sent(WikiMonitorsApi.updateIncident(WikiDoor.Team("n"), "i", WikiIncidentStatus.MONITORING, "Watching", isPublic = false)),
        )
        assertEquals(json("""{"status":"APPROVED"}"""), sent(WikiChangelogApi.setApproved(WikiDoor.Team("n"), "c", true)))
        assertEquals(
            json("""{"platform":"WEB","version":"2.0","title":"New","status":"PENDING"}"""),
            sent(WikiChangelogApi.add(WikiDoor.Team("n"), WikiChangeDraft(platform = "WEB", version = "2.0", title = "New"))),
        )
        assertEquals(
            json("""{"weekStart":"2026-12-21","subject":"S","body":"B"}"""),
            sent(WikiUpdatesApi.publish(WikiDoor.Team("n"), WikiUpdateDraft("2026-12-21", "S", "B"))),
        )
    }

    @Test fun `a week is named by its Monday, in UTC`() {
        val sunday = Instant.parse("2026-12-27T23:30:00Z")
        assertEquals("2026-12-21", WikiUpdateDraft.week(sunday))
        assertEquals("2026-12-14", WikiUpdateDraft.week(sunday, weeksAgo = 1))
        assertNotNull(WikiUpdateDraft("2026-12-21", " ", "x").problem)
        assertNull(WikiUpdateDraft("2026-12-21", "Hi", "x").problem)
    }

    @Test fun `the Launchpad's writes send only what changed`() {
        assertEquals(json("""{"link":""}"""), sent(WikiLaunchpadApi.patchItem(WikiDoor.Team("n"), "l1", WikiLaunchpadPatch(link = ""))))
        assertEquals(
            json("""{"status":"NA"}"""),
            sent(WikiLaunchpadApi.patchItem(WikiDoor.Team("n"), "l1", WikiLaunchpadPatch(status = WikiLaunchpad.Status.NOT_NEEDED))),
        )
        assertEquals(json("""{"answers":{"f":["a","b"]}}"""), sent(WikiLaunchpadApi.answer(WikiDoor.Team("n"), "f", WikiAnswer.Choices(listOf("a", "b")))))
        assertEquals(json("""{"answers":{"f":true}}"""), sent(WikiLaunchpadApi.answer(WikiDoor.Team("n"), "f", WikiAnswer.Flag(true))))
    }
}

/** Wiki records, as the server sends them. */
class WikiDecodingTests {
    private fun request(status: String, stage: String, task: String?): ClientWiki.Request = decode(
        """
        {"id":"r1","type":"BUG","title":"Blank map","description":null,"priority":"HIGH","status":"$status","stage":"$stage",
        "taskId":${task?.let { "\"$it\"" }},"categoryId":"ios","categoryLabel":"iOS app","comments":[],
        "createdAt":"2026-12-20T10:00:00.000Z","updatedAt":"2026-12-20T10:00:00.000Z"}
        """,
    )

    @Test fun `a request's status, and what reopening sends`() {
        val new = request("NEW", "NEW", null)
        assertEquals(WikiRequestStatus.NEW, new.chosenStatus)
        assertEquals("TRIAGED", new.wireStatus(WikiRequestStatus.REVIEWING))
        val onBoard = request("PROMOTED", "IN_PROGRESS", "t1")
        assertTrue(onBoard.isTask)
        assertEquals(WikiRequestStatus.REVIEWING, onBoard.chosenStatus)
        assertEquals("PROMOTED", onBoard.wireStatus(WikiRequestStatus.REVIEWING))
        assertEquals("CLOSED", onBoard.wireStatus(WikiRequestStatus.DEALT_WITH))
        assertEquals(WikiRequestStatus.DEALT_WITH, request("CLOSED", "CLOSED", "t1").chosenStatus)
    }

    private val kit = """
    {"enabled":true,"assigned":true,"templateName":"App","enabledModules":["b"],
    "structure":{"modules":[
      {"id":"a","title":"Stores","alwaysOn":true,"fields":[
        {"id":"q","type":"select","label":"Selling?","options":[{"id":"yes","label":"Yes please"},{"id":"no","label":"No"}]},
        {"id":"i1","type":"checklist_item","label":"Account"},
        {"id":"i2","type":"checklist_item","label":"Tax form","showIf":{"fieldId":"q","equals":"yes"}}]},
      {"id":"b","title":"Access","fields":[{"id":"i3","type":"checklist_item","label":"DNS","ownedByClient":false}]},
      {"id":"c","title":"Off","fields":[{"id":"i4","type":"checklist_item","label":"Hidden"}]}]},
    "answers":{"q":"no","n":3,"f":false,"l":["x"],"odd":{"a":1}},
    "items":[{"itemId":"i3","status":"NA","link":"https://dns.example","note":null,"ownedByClient":null,"updatedBy":null,"updatedAt":null}],
    "docs":[],"completeness":{"total":2,"provided":0,"na":1,"needed":1,"percent":50,"outstanding":["i1"]}}
    """

    @Test fun `the Launchpad shows what's switched on and called for`() {
        val kit = decode<WikiLaunchpad>(kit)
        assertEquals(WikiAnswer.Number(3.0), kit.answers["n"])
        assertEquals(WikiAnswer.Flag(false), kit.answers["f"])
        assertNull(kit.answers["odd"])
        assertEquals(listOf("a", "b"), kit.shownModules.map { it.module.id })
        assertEquals(listOf("q", "i1"), kit.shownModules[0].fields.map { it.id })
        assertEquals(WikiLaunchpad.Progress(1, 2), kit.progress)
        val selling = kit.copy(answers = kit.answers + ("q" to WikiAnswer.Text("yes")))
        assertEquals(listOf("q", "i1", "i2"), selling.shownModules[0].fields.map { it.id })
        assertEquals(WikiLaunchpad.Progress(1, 3), selling.progress)
        assertEquals("Yes please", selling.answers["q"]?.words(kit.modules[0].fields[0].options))
    }

    @Test fun `a link settles a requirement, and taking it away reopens it`() {
        var kit = decode<WikiLaunchpad>(kit)
        val account = kit.modules[0].fields[1]
        kit = kit.patched("i1", WikiLaunchpadPatch(link = "https://a.example"))
        assertEquals(WikiLaunchpad.Status.PROVIDED, kit.state(account).status)
        kit = kit.patched("i1", WikiLaunchpadPatch(link = ""))
        assertEquals(WikiLaunchpad.Status.NEEDED, kit.state(account).status)
        kit = kit.patched("i1", WikiLaunchpadPatch(status = WikiLaunchpad.Status.NEEDED, link = "https://a.example"))
        assertEquals(WikiLaunchpad.Status.NEEDED, kit.state(account).status)
        // Not needed stays so, with or without a link.
        kit = kit.patched("i3", WikiLaunchpadPatch(link = ""))
        assertEquals(WikiLaunchpad.Status.NOT_NEEDED, kit.items.first { it.itemId == "i3" }.status)
    }

    @Test fun `small answers`() {
        val choices = decode<WikiMeetingChoices>("""{"enabled":true,"meetings":[{"id":"m","title":"Call","startedAt":"2026-12-20T10:00:00.000Z","shared":true}]}""")
        assertEquals(true, choices.meetings.first().shared)
        assertEquals("t1", decode<WikiPromotion>("""{"item":null,"taskId":"t1"}""").taskId)
        val draft = decode<WikiWeeklyDraft>("""{"draft":{"subject":"S","body":"B"},"source":"ai","week":{"start":"2026-12-21","label":"This week"}}""")
        assertEquals("B", draft.draft.body)
    }

    @Test fun `money drops its pence only when there are none`() {
        fun shown(value: String) = decode<ClientWiki.Metric>("""{"key":"r","label":"Revenue","value":$value,"unit":"£","money":true}""").display
        assertFalse(".00" in shown("21730"))
        assertTrue(shown("28450.5").endsWith(".50"))
    }
}

/** Who sees a wiki control. */
class WikiRightsTests {
    private fun rights(role: String, vararg permissions: String) = WikiRights.of(
        Me.provisional(SignedInUser(id = "u1", email = "dev@example.com", role = role, permissions = permissions.toList())),
    )

    @Test fun `by role and permission`() {
        val developer = rights("DEVELOPER", "clients")
        assertTrue(developer.writes && developer.monitors && !developer.manages && !developer.promotes)
        val staff = rights("STAFF", "clients.manage")
        assertTrue(staff.manages && !staff.promotes)
        assertTrue(rights("ADMIN", "clients.manage").promotes)
        val guest = rights("GUEST", "clients.manage")
        assertTrue(!guest.writes && !guest.monitors && !guest.manages)
        assertFalse(WikiRights.of(null).writes)
    }
}

/** One bad field or row blanks itself, never the wiki. */
class ClientWikiForgivenessTests {
    @Test fun `an empty answer is still a wiki`() {
        val wiki = decode<ClientWiki>("{}")
        assertEquals("Client", wiki.clientName)
        assertEquals(listOf(WikiSectionId.TIMELINE), wiki.sections)
        assertTrue(wiki.deliverySummary().noTimeline)
    }

    @Test fun `a section that changed shape goes quiet, and the rest stay`() {
        val wiki = decode<ClientWiki>(
            """
            {"clientId":"c1","clientName":"Northwind","clientSlug":"northwind","updatedAt":"not a date","teamEnabled":"true","website":{"url":"x"},"intakeEnabled":[],
            "monitors":[1,2],"metrics":{"enabled":true,"metrics":[{"key":"a","label":"A","history":[1,null,3]},{"label":"No key"}]},
            "changelog":[{"id":"1","title":"1.0","status":"pending"},{"id":"2"},null],
            "meetings":{"enabled":true,"meetings":"none"},"platforms":{"enabled":true},"clientPlatforms":null,
            "updates":{"enabled":true,"published":2,"latest":{"subject":"S","weekStart":"2026-12-21"}},
            "launchpad":{"enabled":false},"designSystem":{"anything":1},"deliveryEnabled":true,"hiddenSections":["runbook"],
            "pages":[{"id":"p2","type":"RUNBOOK","title":"R","content":"x"},{"id":"p1","type":"API_DOCS","title":" ","sortOrder":2,
              "content":{"servers":[{"url":"https://api.example"}],"endpoints":[{"method":"GET","path":"/a","parameters":[{"name":"q","in":"query"}]}]}},
              {"id":"p3","type":"IA_GUIDE","title":"Map","sortOrder":1,"content":"# Map"},{"type":"IA_GUIDE"}],
            "courseRequestCounts":{"NEW":3,"SENT":"x","total":4}}
            """,
        )
        assertNull(wiki.updatedAt)
        assertNull(wiki.website)
        assertFalse(wiki.teamEnabled || wiki.intakeEnabled)
        assertFalse(wiki.monitors.enabled)
        assertEquals(listOf(1.0, null, 3.0), wiki.metrics.metrics.single().history)
        assertTrue(wiki.changelog.single().isPending)
        assertTrue(wiki.meetings.enabled && wiki.meetings.meetings.isEmpty())
        assertEquals(listOf("p3", "p1"), wiki.visibleDocPages.map { it.id })
        assertEquals("# Map", wiki.visibleDocPages[0].markdown)
        assertEquals("API docs", wiki.visibleDocPages[1].displayTitle)
        assertEquals("query", wiki.visibleDocPages[1].apiDocs?.endpoints?.single()?.parameters?.single()?.location)
        assertEquals(ClientWiki.CourseRequestCounts(new = 3, total = 4), wiki.courseRequestCounts)
        assertEquals(Instant.parse("2026-12-21T00:00:00Z"), wiki.updatesSummary?.latest?.weekStart)
        assertEquals(
            listOf(
                WikiSectionId.TIMELINE, WikiSectionId.DELIVERY, WikiSectionId.UPDATES, WikiSectionId.MEETINGS, WikiSectionId.METRICS,
                WikiSectionId.CHANGELOG, WikiSectionId.DESIGN_SYSTEM, WikiSectionId.DOCS,
            ),
            wiki.sections,
        )
    }

    @Test fun `delivery counts phases as the web does`() {
        val wiki = decode<ClientWiki>(
            """
            {"timeline":{"blocks":[{"id":"1","name":"Done","statusCounts":{"DONE":2}},{"id":"2","name":"Part","statusCounts":{"DONE":1,"DOING":2}},
              {"id":"3","name":"Untouched","tasks":[{"title":"A"},{"title":"B","done":false}]},{"id":"4","name":"Empty"}],
            "milestones":[{"id":"m1","name":"Beta","date":"2026-12-01"},{"id":"m3","name":"Later","date":"2027-03-01"},{"id":"m2","name":"Launch","date":"2027-01-06"}],
            "unassigned":[{"title":"C","done":true}]},
            "blockers":[{"taskId":"t","title":"Keys","blockedResponse":" "},{"taskId":"u","title":"Logo","blockedResponse":"Here"}]}
            """,
        )
        val summary = wiki.deliverySummary(Instant.parse("2026-12-22T00:00:00Z"))
        assertEquals(4 to 8, summary.done to summary.total)
        assertEquals(50, summary.percent)
        assertEquals(listOf(1, 1, 2), listOf(summary.phasesComplete, summary.phasesInFlight, summary.phasesNotStarted))
        assertEquals("m2", summary.nextMilestone?.id)
        assertEquals(1, summary.milestonesHit)
        assertEquals(1, summary.waitingOnClient)
        assertNull(wiki.timeline.blocks[3].percent)
    }

    @Test fun `course requests drop a bad row, and count a course by any spelling`() {
        val list = decode<WikiCourseRequests>(
            """
            [{"id":"1","courseName":"The Évian Golf Club","status":"new","country":"France","notes":"Via Big Wedge API\n\nPlease add\nthis"},
             {"id":"2","courseName":"Evian Golf Course","country":"0a1b2c3d-0000-4000-8000-0123456789ab"},{"courseName":"No id"},{"id":"3"},{"id":"4","courseName":"Golf"}]
            """,
        )
        assertEquals(listOf("1", "2", "3", "4"), list.requests.map { it.id })
        assertEquals("Please add", list.requests[0].notesPreview)
        assertEquals("The Évian Golf Club, France", list.requests[0].copyLine)
        assertEquals("Evian Golf Course", list.requests[1].copyLine)
        assertEquals(mapOf("1" to 2, "2" to 2, "3" to 1, "4" to 1), list.demand())
        assertTrue(decode<WikiCourseRequests>("{}").requests.isEmpty())
    }

    @Test fun `updates and invoices forgive the same way`() {
        val updates = decode<WikiUpdates>("""{"weeks":[{"start":"2026-12-21","items":[{"id":"a","kind":"done","title":"T"},{"id":"b"}]},{}],"state":null,"failed":["slack",null]}""")
        assertEquals(1, updates.weeks.single().items.size)
        assertTrue(updates.state.isEmpty)
        assertEquals(listOf("slack"), updates.failed)
        val invoices = decode<WikiInvoices>("""{"invoices":[{"id":"i","name":"INV-1","date":"2026-12-01","amount":{"minor":4800050,"currency":"GBP"}},{"id":"j"}]}""")
        assertEquals("error", invoices.state)
        assertEquals(48_000.5, invoices.invoices.single().amount?.value)
    }
}
