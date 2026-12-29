package uk.co.gitwork.foundry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.ClientWiki.ChangelogEntry
import uk.co.gitwork.foundry.core.model.WikiCourseRequests.CourseRequest
import uk.co.gitwork.foundry.core.model.WikiInvoices
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.core.model.WikiUpdates
import uk.co.gitwork.foundry.core.text.Markdown
import uk.co.gitwork.foundry.core.text.preview
import uk.co.gitwork.foundry.wiki.CourseFilter
import uk.co.gitwork.foundry.wiki.SectionState
import uk.co.gitwork.foundry.wiki.UpdatesRow
import uk.co.gitwork.foundry.wiki.away
import uk.co.gitwork.foundry.wiki.changeWords
import uk.co.gitwork.foundry.wiki.dueWords
import uk.co.gitwork.foundry.wiki.fileSize
import uk.co.gitwork.foundry.wiki.hostOf
import uk.co.gitwork.foundry.wiki.monthName
import uk.co.gitwork.foundry.wiki.releaseDay
import uk.co.gitwork.foundry.wiki.rows
import uk.co.gitwork.foundry.wiki.search
import uk.co.gitwork.foundry.wiki.shown
import uk.co.gitwork.foundry.wiki.shownSections
import uk.co.gitwork.foundry.wiki.snippet
import uk.co.gitwork.foundry.wiki.stateOf
import uk.co.gitwork.foundry.wiki.versions
import uk.co.gitwork.foundry.wiki.webAddress
import uk.co.gitwork.foundry.wiki.words
import java.time.Instant
import java.time.LocalDate

/** What the wiki works out for itself. */
class WikiRulesTests {
    private val today = LocalDate.of(2026, 12, 24)
    private fun midnight(day: String) = Instant.parse("${day}T00:00:00Z")
    private fun wiki(json: String) = FoundryJson.decodeFromString<ClientWiki>(json)

    @Test fun aDueDayIsCountedInWholeDays() {
        assertEquals("1 day late" to true, dueWords(midnight("2026-12-23"), today))
        assertEquals("4 days late" to true, dueWords(midnight("2026-12-20"), today))
        assertEquals("Due today" to false, dueWords(midnight("2026-12-24"), today))
        assertFalse(dueWords(midnight("2026-12-25"), today).second)
    }

    @Test fun howFarOffADayIs() {
        assertEquals("today", away(midnight("2026-12-24"), today))
        assertEquals("tomorrow", away(midnight("2026-12-25"), today))
        assertEquals("yesterday", away(midnight("2026-12-23"), today))
        assertEquals("in 13 days", away(midnight("2027-01-06"), today))
        assertEquals("3 weeks ago", away(midnight("2026-12-03"), today))
        assertEquals("2 months ago", away(midnight("2026-10-20"), today))
    }

    @Test fun aMonthSaysItsYearOnlyWhenItIsntThisOne() {
        assertEquals("November", monthName("2026-11", today))
        assertEquals("November 2025", monthName("2025-11", today))
        assertNull(monthName("soon", today))
    }

    @Test fun onlyWebLinksOpen() {
        assertEquals("https://app.tidewater.example", webAddress(" app.tidewater.example "))
        assertEquals("http://tidewater.example/a", webAddress("http://tidewater.example/a"))
        assertNull(webAddress("javascript://alert(1)"))
        assertNull(webAddress("file:///etc/hosts"))
        assertNull(webAddress("  "))
        assertEquals("tidewater.example", hostOf("https://www.tidewater.example/routes"))
    }

    @Test fun aReleaseDaySaysNothingUnlessItMoved() {
        assertEquals(releaseDay(today, today), releaseDay(null, null))
        assertFalse(releaseDay(null, today) == releaseDay(today, today))
        assertFalse(releaseDay(today, null) == releaseDay(null, today))
    }

    @Test fun aSnippetShowsTheWordsAroundTheMatch() {
        val body = "# Launch\n\n" + "Before the day. ".repeat(10) + "\n- Check the café menu\n- Tell Ana\n\n" + "After the day. ".repeat(10)
        val found = snippet("cafe", "Checklist", body)!!
        assertTrue(found, found.startsWith("\u2026") && found.endsWith("\u2026") && "Check the café menu Tell Ana" in found)
        assertEquals("Hello there", snippet("check", "Checklist", "Hello\n\nthere"))
        assertNull(snippet("tide", "Checklist", "Hello"))
    }

    @Test fun invoicesShowOnlyOnceTheServerSaysSoAndTheTimelineGivesWayToThePlan() {
        val wiki = wiki("""{"clientSlug":"tidewater","gitworkSections":true,"board":{"enabled":true},"timeline":{"blocks":[],"milestones":[]}}""")
        assertFalse(WikiSectionId.INVOICES in wiki.shownSections(null))
        assertFalse(WikiSectionId.TIMELINE in wiki.shownSections(null))
        assertTrue(WikiSectionId.BOARD in wiki.shownSections(null))
        assertEquals(WikiSectionId.INVOICES in wiki.sections, WikiSectionId.INVOICES in wiki.shownSections(FoundryJson.decodeFromString<WikiInvoices>("""{"invoices":[]}""")))
    }

    @Test fun aClientSeesInvoicesOnlyWhenTheyMayReadThem() {
        val read = FoundryJson.decodeFromString<WikiInvoices>("""{"invoices":[]}""")
        val theirs = wiki("""{"clientSlug":"tidewater","visibleSections":["board","intake"]}""")
        assertFalse(WikiSectionId.INVOICES in theirs.shownSections(null))
        assertTrue(WikiSectionId.INVOICES in theirs.shownSections(read))
        // A link to one section shows that section and nothing else.
        assertEquals(listOf(WikiSectionId.INTAKE), wiki("""{"clientSlug":"tidewater","visibleSections":["intake"]}""").shownSections(read))
    }

    @Test fun aRowSaysTheWorstNews() {
        val none = SectionState()
        val requests = """"intakeItems":[{"id":"r1","title":"One","stage":"NEW"},{"id":"r2","title":"Two","stage":"DONE"}]"""
        assertEquals(SectionState("1", "open"), wiki("{$requests}").stateOf(WikiSectionId.INTAKE, null))
        val asked = wiki("""{$requests,"blockers":[{"id":"b1","title":"Which?","taskId":"t1","question":"Which?"}]}""")
        assertEquals(SectionState("1", "waiting on the client"), asked.stateOf(WikiSectionId.INTAKE, null))
        assertEquals(none, wiki("{}").stateOf(WikiSectionId.MONITORS, null))
        assertEquals(none, wiki("{}").stateOf(WikiSectionId.PAGES, null))
    }

    @Test fun invoicesSayPenceOnlyWhenThereAreSome() {
        assertEquals("\u00A312,600", WikiInvoices.Amount(1_260_000, "GBP").words)
        assertEquals("\u00A39,450.50", WikiInvoices.Amount(945_050, "GBP").words)
    }

    @Test fun aPreviewIsWordsNotMarks() {
        assertEquals("Launch Tell Ana Check the menu Said once", Markdown.preview("# Launch\n\n- [ ] Tell **Ana**\n1. Check the menu\n\n---\n> Said once"))
    }

    @Test fun quietWeeksFoldButTheNewestAndALoneOneDont() {
        fun quiet(start: String) = WikiUpdates.Week(start)
        fun busy(start: String) = WikiUpdates.Week(start, items = listOf(WikiUpdates.Item("i$start", "done", title = "Done")))
        val rows = WikiUpdates(
            weeks = listOf(quiet("2026-12-21"), quiet("2026-12-14"), quiet("2026-12-07"), busy("2026-11-30"), quiet("2026-11-23")),
            published = listOf(WikiUpdates.Published("p", "2026-11-16", "Signed off", "Thanks")),
        ).rows()
        assertEquals(
            listOf("2026-12-21", listOf("2026-12-14", "2026-12-07"), "2026-11-30", "2026-11-23", "2026-11-16"),
            rows.map { if (it is UpdatesRow.Quiet) it.starts else (it as UpdatesRow.Week).start },
        )
        assertEquals("Signed off", (rows.last() as UpdatesRow.Week).update?.subject)
    }

    @Test fun theChangelogGroupsByVersionNewestFirst() {
        fun entry(id: String, platform: String, version: String?, day: String) = ChangelogEntry(id, platform, version, "Entry $id", releasedAt = midnight(day))
        val entries = listOf(
            entry("a", "IOS", "1.0", "2026-10-01"), entry("b", "ANDROID", "1.1", "2026-11-01"),
            entry("c", "ALL", "1.1", "2026-11-02"), entry("d", "WEB", " ", "2026-12-01"),
        )
        assertEquals(listOf(null, "1.1", "1.0"), entries.versions(null).map { it.first })
        assertEquals(listOf("c", "b"), entries.versions("ANDROID").flatMap { it.second }.map { it.id })
    }

    @Test fun searchingCoursesLooksAcrossEveryStatus() {
        val courses = listOf(CourseRequest("1", "Loch Arden", "Scotland", "NEW"), CourseRequest("2", "Ardennes", "France", "ADDED"), CourseRequest("3", "Pinewood", "England", "REJECTED"))
        assertEquals(listOf("1", "3"), courses.shown(CourseFilter.ACTIVE, "").map { it.id })
        assertEquals(listOf("1", "2"), courses.shown(CourseFilter.ACTIVE, "arden").map { it.id })
    }

    @Test fun searchReadsSectionsRequestsAndTheChangelog() {
        val wiki = wiki("""{"intakeItems":[{"id":"r1","title":"Map goes blank","stage":"NEW"}],"changelog":[{"id":"c1","title":"Offline","body":"New **map** packs","version":"2.0"}]}""")
        assertEquals(listOf("Requests" to "r1", "Changelog" to "c1"), wiki.search("map", emptyList()).map { it.group to it.item })
        assertEquals(listOf(WikiSectionId.CHANGELOG), wiki.search("changel", listOf(WikiSectionId.CHANGELOG, WikiSectionId.TEAM)).map { it.section })
    }

    @Test fun figuresAreWrittenTheHouseWay() {
        assertEquals("+13.3%", changeWords(0.1334))
        assertEquals("\u22125.6%", changeWords(-0.056))
        assertEquals("640 bytes", fileSize(640))
        assertEquals("88 kB", fileSize(88_400))
        assertEquals("4.2 MB", fileSize(4_200_000))
    }
}
