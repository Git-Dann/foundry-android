package uk.co.gitwork.foundry.core

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.ServerSentEvent
import uk.co.gitwork.foundry.core.model.*

/** Pulse scans, as Foundry sends them. */
class PulseScansTests {
    private inline fun <reified T> decode(json: String): T = FoundryJson.decodeFromString(json)

    @Test fun `the list, a finished site, a running repository, and searching them`() {
        val scans = decode<PulseScanList>("""
        {"scans":[
          {"id":"s1","workspaceId":"w","clientId":"c1","clientName":"Northwind","projectName":"Northwind site","inputType":"URL","inputUrl":"https://www.northwind.example/",
           "inputGithubRepo":null,"status":"COMPLETED","healthScore":82,"generatedProposalId":null,"isShared":true,"shareToken":"abc",
           "createdAt":"2026-12-20T09:30:00.000Z","updatedAt":"2026-12-20T09:34:00.000Z"},
          {"id":"s2","workspaceId":"w","clientId":null,"clientName":null,"projectName":"api","inputType":"GITHUB_REPO","inputUrl":null,
           "inputGithubRepo":"https://github.com/acme/api","status":"RUNNING","healthScore":null,"generatedProposalId":null,"isShared":false,"shareToken":null,
           "createdAt":"2026-12-23T09:30:00.000Z","updatedAt":"2026-12-23T09:30:00.000Z"}]}
        """).scans
        assertEquals("northwind.example", scans[0].target)
        assertEquals(82, scans[0].healthScore)
        assertEquals("acme/api", scans[1].target)
        assertEquals(PulseScanState.RUNNING, scans[1].status)
        assertNull(scans[1].healthScore)
        assertTrue(scans[0].matches("NORTH"))
        assertFalse(scans[1].matches("north"))
        assertTrue(scans[1].matches(" "))
        assertTrue(scans[1].matches("acme"))
    }

    private fun check(key: String, category: String, status: String, severity: String? = null, detail: String? = null): String {
        fun quoted(text: String?) = text?.let { "\"$it\"" } ?: "null"
        return """
        {"id":"$key","scanId":"s1","category":"$category","checkKey":"$key","label":"$key","status":"$status","detail":${quoted(detail)},
         "evidence":null,"sortOrder":0,"createdAt":"2026-12-20T09:30:00.000Z","confidence":"HIGH","confidenceReason":null,"trustBucket":"CONFIRMED",
         "severity":${quoted(severity)},"evidenceStrength":null,"scoreEligible":true,"completenessEligible":true,"controlId":null,"detectorStatus":null,"detectorDetail":null}
        """
    }

    private val detail = """
    {"scan":{"id":"s1","workspaceId":"w","clientId":null,"clientName":null,"projectName":"Acme","inputType":"URL","inputUrl":"https://acme.example",
      "inputGithubRepo":null,"inputDescription":null,"platform":"WEB_APP","status":"COMPLETED","scanVersion":"3","startedAt":"2026-12-20T09:30:00.000Z",
      "completedAt":"2026-12-20T09:34:00.000Z","checksCompletedAt":null,"healthScore":64,"previousHealthScore":60,"techStack":["Next.js"],
      "llmAnalysis":{"executiveSummary":"  Nearly there. ","strengths":[]},"codeHealth":null,"aiError":null,"competitorData":null,
      "scoreBreakdown":{"rawScore":64.2,"finalScore":64,"byCategory":[
         {"category":"Security","weight":2,"pass":3,"warn":1,"fail":2,"skipped":0,"unknown":1,"earned":5.5,"possible":11},
         {"category":"Payments","weight":1,"pass":0,"warn":0,"fail":0,"skipped":2,"unknown":0,"earned":0,"possible":0}],
         "capsApplied":[{"cap":70,"reason":"The page couldn't be read."}],"scoreVersion":"pulse-score-v3","completeness":81.4,
         "collectors":{"completed":4,"failed":1,"notApplicable":2,"failedNames":["browser"],
            "unavailable":[{"name":"code","reason":"No repository."},{"name":"deploy","reason":"No repository."}]},
         "gate":{"decision":"BLOCKED","policy":{"id":"p","version":"1","label":"Default"},"blocking":[{"code":"x","summary":"Blocked by x.","checkKeys":["a"]}],
            "conditional":[],"unverified":[{"code":"y","summary":"Couldn't see y.","checkKeys":[]}],"metrics":{"health":64,"coverage":81}}},
      "shareToken":null,"isShared":false,"errorCode":null,"errorMessage":null,
      "checks":[
        ${check("a", "Security", "FAIL", severity = "CRITICAL", detail = "Open to all. Remediation: Close it.")},
        ${check("b", "Security", "WARN", severity = "LOW")},
        ${check("c", "SEO", "PASS")},
        ${check("d", "SEO", "INCONCLUSIVE")},
        ${check("e", "SEO", "EVIDENCE_REQUIRED")},
        ${check("f", "SEO", "ERROR")},
        ${check("g", "SEO", "NOT_TESTED")},
        ${check("h", "SEO", "SKIPPED")},
        ${check("i", "SEO", "NOT_APPLICABLE")},
        ${check("j", "SEO", "A_STATUS_FROM_THE_FUTURE")},
        ${check("standards_security_core_01", "Standards Verification", "FAIL")}
      ],"createdAt":"2026-12-20T09:30:00.000Z","updatedAt":"2026-12-20T09:34:00.000Z"}}
    """

    @Test fun `a report, with the score, the areas and the release decision`() {
        val scan = decode<PulseScanReply>(detail).scan
        val breakdown = scan.scoreBreakdown!!
        assertEquals(64, scan.healthScore)
        assertEquals(60, scan.previousHealthScore)
        assertEquals("Nearly there.", scan.summary)
        assertEquals(listOf(50, null), breakdown.byCategory.map { it.score }) // nothing scored isn't nought
        assertEquals("Blocked", breakdown.gate?.label)
        assertEquals(listOf("x", "y"), breakdown.gate?.reasons?.map { it.code })
        assertEquals(
            listOf("1 part of the scan failed (browser). What it checks is unknown, not passing.", "No repository."),
            breakdown.collectors?.gaps,
        )
    }

    @Test fun `a check that didn't run is never a pass`() {
        val scan = decode<PulseScanReply>(detail).scan
        fun ids(kind: PulseCheckKind) = scan.checks(kind).map { it.id }
        assertEquals(listOf("c"), ids(PulseCheckKind.PASSING))
        assertEquals(listOf("d", "e", "f", "g", "j"), ids(PulseCheckKind.UNCHECKED))
        assertEquals(listOf("h", "i"), ids(PulseCheckKind.NOT_APPLICABLE))
        assertEquals(listOf("a"), ids(PulseCheckKind.FIX)) // the standards row restates another check
        assertEquals(listOf("b"), ids(PulseCheckKind.WORTH_FIXING))
    }

    @Test fun `an old scan's breakdown, with most of it missing`() {
        val old = decode<PulseScoreBreakdown>(
            """{"rawScore":50,"finalScore":50,"byCategory":[{"category":"SEO","pass":1,"warn":0,"fail":0,"earned":1,"possible":2}]}""",
        )
        assertEquals(50, old.byCategory.first().score)
        assertNull(old.gate)
        assertNull(old.collectors)
        assertNull(old.completeness)
        assertTrue(old.capsApplied.isEmpty())
        // A part in a shape it can't read costs only that part.
        val odd = decode<PulseScoreBreakdown>("""{"byCategory":null,"completeness":81,"gate":{"decision":"READY"},"collectors":"none"}""")
        assertEquals(PulseScoreBreakdown(byCategory = emptyList(), completeness = 81.0), odd)
    }

    @Test fun `a scan with nothing worked out yet`() {
        val scan = decode<PulseScanReply>("""
        {"scan":{"id":"s","projectName":"P","clientName":null,"inputType":"FREE_TEXT","inputUrl":null,"inputGithubRepo":null,"status":"RUNNING",
        "startedAt":"2026-12-20T09:30:00.000Z","completedAt":null,"healthScore":null,"previousHealthScore":null,"llmAnalysis":null,"aiError":null,
        "scoreBreakdown":null,"shareToken":null,"isShared":false,"errorCode":null,"errorMessage":null,"checks":[]}}
        """).scan
        assertEquals(PulseScanState.RUNNING, scan.status)
        assertNull(scan.summary)
        assertNull(scan.target)
    }

    private fun check(
        id: String, status: PulseCheckStatus, category: String = "SEO", label: String = "x", checkKey: String = id,
        detail: String? = null, evidence: String? = null, severity: String? = null,
    ) = PulseCheck(id, checkKey, category, label, status, detail, evidence, severity)

    @Test fun `what was found, and how to fix it when the check says so apart`() {
        val split = check("1", PulseCheckStatus.FAIL, detail = "Open to all. Remediation: Close it.").explanation
        assertEquals(PulseCheck.Explanation("Open to all.", "Close it."), split)
        assertEquals(PulseCheck.Explanation("Open to all.", null), check("2", PulseCheckStatus.FAIL, detail = "Open to all.").explanation)
    }

    @Test fun `findings by area, the most serious first`() {
        val groups = PulseCheckGroup.groups(
            listOf(
                check("1", PulseCheckStatus.FAIL, "SEO", "Titles", severity = "LOW"),
                check("2", PulseCheckStatus.FAIL, "Security", "Low 10", severity = "LOW"),
                check("4", PulseCheckStatus.FAIL, "Security", "low 9", severity = "LOW"),
                check("3", PulseCheckStatus.FAIL, "Security", "Open", severity = "CRITICAL"),
            ),
        )
        assertEquals(listOf("Security", "SEO"), groups.map { it.category })
        assertEquals(listOf("3", "4", "2"), groups[0].checks.map { it.id })
    }

    @Test fun `a team's decision holds until the finding changes`() {
        val warning = check("1", PulseCheckStatus.WARN, checkKey = "k", detail = "3 pages have no title", evidence = "/a")
        val print = warning.fingerprint
        assertEquals("ca1647e7", print) // what the web's own function answers for these words
        assertEquals(print, check("1", PulseCheckStatus.WARN, detail = "14 pages \u00A0have no title", evidence = "/a").fingerprint)

        val sent = decode<PulseDecisions>("""
        {"states":[{"checkKey":"k","decision":"FALSE_POSITIVE","note":"Fine","taskId":null,"decidedByName":"Leo Grant","decidedAt":"2026-12-20T09:30:00.000Z",
          "fingerprint":"$print","decisionStatus":"WARN","passedSinceDecision":false},
          {"checkKey":"t","decision":null,"note":null,"taskId":"t1","decidedByName":null,"decidedAt":null}],"tasks":[]}
        """)
        assertEquals("Marked not a real issue by Leo Grant", sent.decision(warning)?.label)
        val worse = check("1", PulseCheckStatus.FAIL, checkKey = "k", detail = "3 pages have no title", evidence = "/a")
        val changed = check("1", PulseCheckStatus.WARN, checkKey = "k", detail = "No titles anywhere")
        val onBoard = check("2", PulseCheckStatus.WARN, checkKey = "t")
        assertNull(sent.decision(worse))
        assertNull(sent.decision(changed))
        assertNull(sent.decision(onBoard))
        assertTrue(sent.isOnBoard(onBoard) && !sent.isOnBoard(warning))
        val returned = PulseDecisions(listOf(PulseDecisions.State(checkKey = "k", decision = "ACCEPTED_RISK", passedSinceDecision = true)))
        assertNull(returned.decision(warning))
    }

    @Test fun `an accepted risk comes back when it's due another look`() {
        val warning = check("1", PulseCheckStatus.WARN, checkKey = "k")
        val state = decode<PulseDecisions>("""{"states":[{"checkKey":"k","decision":"ACCEPTED_RISK","reviewAt":"2026-12-20T09:30:00.000Z"}]}""").states.single()
        val due = Instant.parse("2026-12-20T09:30:00Z")
        assertTrue(state.covers(warning, due.minusSeconds(1)))
        assertFalse(state.covers(warning, due))
        assertTrue(state.copy(reviewAt = null).covers(warning))
    }

    @Test fun `the running scan's stream`() {
        fun event(json: String) = PulseScanProgress.of(ServerSentEvent(data = json))
        assertNull(event("""{"type":"checks","checks":[{"id":"1"}]}"""))
        assertEquals(
            PulseScanProgress.Checking(40, writingUp = false),
            event("""{"type":"meta","scan":{"status":"RUNNING","healthScore":null,"checksCompletedAt":null},"totalChecks":40}"""),
        )
        assertEquals(
            PulseScanProgress.Checking(300, writingUp = true),
            event("""{"type":"meta","scan":{"status":"RUNNING","checksCompletedAt":"2026-12-20T09:30:00.000Z"},"totalChecks":300}"""),
        )
        assertEquals(PulseScanProgress.Finished, event("""{"type":"meta","scan":{"status":"FAILED","checksCompletedAt":null},"totalChecks":3}"""))
        assertEquals(PulseScanProgress.Finished, event("""{"type":"complete"}"""))
        assertNull(event("nonsense"))
    }

    @Test fun `what a person types, whether a site, a store page or a repository`() {
        assertEquals(
            PulseTarget(PulseScanInput.URL, "https://www.example.com/about", "example.com"),
            PulseTarget.of(" www.example.com/about "),
        )
        assertEquals(PulseTarget(PulseScanInput.REPO, "acme/shop", "shop"), PulseTarget.of("https://github.com/acme/shop.git"))
        assertEquals("acme/shop.js", PulseTarget.of("acme/shop.js")?.value)
        assertEquals(PulseScanInput.URL, PulseTarget.of("example.com/about")?.inputType)
        assertEquals(PulsePlatform.IOS_APP, PulseTarget.of("https://apps.apple.com/gb/app/thing/id1")?.platform)
        assertEquals(PulsePlatform.ANDROID_APP, PulseTarget.of("play.google.com/store/apps/details?id=a.b")?.platform)
        assertNull(PulseTarget.of(""))
        assertNull(PulseTarget.of("hello"))
        assertNull(PulseTarget.of("two words.com"))
        assertNull(PulseTarget.of("https:///example.com"))
    }

    private fun body(endpoint: Endpoint<*>): Map<String, String> = decode(endpoint.body!!.decodeToString())

    @Test fun `starting a scan sends only what was chosen`() {
        val site = PulseApi.start(PulseScanDraft.of(PulseTarget.of("example.com")!!))
        assertEquals(HttpMethod.POST, site.method)
        assertEquals("api/pulse/scans", site.path)
        assertEquals(mapOf("projectName" to "example.com", "inputType" to "URL", "inputUrl" to "https://example.com", "platform" to "WEB_APP"), body(site))
        val repo = PulseApi.start(PulseScanDraft.of(PulseTarget.of("acme/shop")!!, name = " The shop ", platform = PulsePlatform.SAAS, clientId = "c1"))
        assertEquals(
            mapOf("projectName" to "The shop", "inputType" to "GITHUB_REPO", "inputGithubRepo" to "acme/shop", "platform" to "SAAS", "clientId" to "c1"),
            body(repo),
        )
        // A store page decides the platform, whatever the picker says.
        assertEquals(PulsePlatform.IOS_APP, PulseScanDraft.of(PulseTarget.of("https://apps.apple.com/app/id1")!!, platform = PulsePlatform.WEB_APP).platform)
        val idea = PulseScanDraft.describing("  A stock app for our two warehouses, on Android tablets. ")
        assertEquals("A stock app for our two", idea.projectName)
        assertEquals(PulseScanInput.TEXT, idea.inputType)
        assertEquals("A stock app for our two warehouses, on Android tablets.", idea.inputDescription)
        assertNull(idea.inputUrl)
    }

    @Test fun `sharing, stopping and the public address`() {
        assertEquals(HttpMethod.POST, PulseApi.share("s", on = true).method)
        assertEquals(HttpMethod.DELETE, PulseApi.share("s", on = false).method)
        assertEquals("api/pulse/scans/s/cancel", PulseApi.cancel("s").path)
        assertEquals("abc", decode<PulseShare>("""{"shareToken":"abc","isShared":true}""").shareToken)
        assertFalse(decode<PulseShare>("""{"isShared":false}""").isShared)
        assertEquals("https://foundry.gitwork.co.uk/report/abc", "https://foundry.gitwork.co.uk".toHttpUrl().pulseReportUrl("abc").toString())
    }

    @Test fun `opening a finding again sends null, not nothing`() {
        fun sent(choice: PulseDecisionChoice?, note: String?) =
            FoundryJson.parseToJsonElement(PulseApi.decideFinding("s", "k", choice, note).body!!.decodeToString()).jsonObject
        assertEquals(setOf("checkKey", "decision", "note"), sent(null, "Old note").keys)
        assertEquals(listOf(JsonNull, JsonNull), sent(null, "Old note").let { listOf(it["decision"], it["note"]) })
        assertEquals(FoundryJson.parseToJsonElement("""{"checkKey":"k","decision":"FALSE_POSITIVE","note":null}"""), sent(PulseDecisionChoice.FALSE_POSITIVE, null))
    }

    @Serializable private data class MeReply(val me: Me)

    /** A person with this role and these permissions; [modules] are the products the business has on. */
    private fun me(role: String, permissions: String, modules: String = "null"): Me = decode<MeReply>("""
    {"me":{"id":"u1","email":"dev@example.com","name":null,"avatarUrl":null,"role":"$role","roleLabel":"Developer",
    "permissions":$permissions,"hrCoversEveryone":false,"showDevRates":false,"workspaceModules":$modules,"isPlatformAdmin":false,
    "home":{"preset":"team","blocks":["today","my-day"],"tabs":false,"own":false},
    "workspace":{"id":"w1","slug":"gitwork","name":"Gitwork","productName":"Foundry","isGitwork":true}}}
    """).me

    @Test fun `starting a scan needs both permissions`() {
        val manager = me("STAFF", """["pulse.manage"]""")
        assertTrue(manager.canManagePulse)
        assertFalse(manager.canRunPulseScans)
        assertTrue(me("STAFF", """["pulse.manage","ai.generate"]""").canRunPulseScans)
        assertTrue(me("ADMIN", """["pulse.manage"]""").canRunPulseScans)
        assertFalse(me("DEVELOPER", """["pulse"]""").canManagePulse)
        // A business that hasn't switched Pulse on.
        assertFalse(me("STAFF", """["pulse.manage"]""", modules = """["clients","proposals"]""").canManagePulse)
    }
}
