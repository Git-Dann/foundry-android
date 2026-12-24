package uk.co.gitwork.foundry

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import org.junit.Test
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.shell.WikiRoute

class WikiShots(look: Look) : ScreenshotTest(look) {
    private fun page(section: WikiSectionId, item: String? = null, part: String? = null) = WikiPageRoute("tidewater", section, item, part)
    private fun fresh(section: WikiSectionId) = WikiPageRoute("juniper-studio", section)
    private fun text(text: String) = compose.onAllNodes(hasText(text)).onLast()
    private fun reveal(text: String) = compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(text, substring = true))
    private fun press(description: String) = compose.onAllNodes(hasContentDescription(description, substring = true)).onLast().performClick()

    @Test fun home() = shot("wiki-home", WikiRoute("tidewater"))

    @Test fun homeFoot() = shot("wiki-home-foot", WikiRoute("tidewater")) { reveal("Docs & handover") }

    @Test fun search() = shot("wiki-search", WikiRoute("tidewater")) { compose.onNode(hasSetTextAction()).performTextInput("map") }

    @Test fun newWiki() = shot("wiki-home-new", WikiRoute("orchard-lane"))

    @Test fun plan() = shot("wiki-plan", page(WikiSectionId.BOARD))

    @Test fun planFoot() = shot("wiki-plan-foot", page(WikiSectionId.BOARD)) { reveal("1 release") }

    @Test fun planAdd() = shot("wiki-plan-add", page(WikiSectionId.BOARD)) { press("Add") }

    @Test fun planEmpty() = shot("wiki-plan-empty", fresh(WikiSectionId.BOARD))

    @Test fun card() = shot("wiki-card-new", page(WikiSectionId.BOARD)) { press("Add"); settle(); text("New card").performClick() }

    @Test fun release() = shot("wiki-release", page(WikiSectionId.BOARD)) { text("2 of 5 done").performClick() }

    @Test fun delivery() = shot("wiki-delivery", page(WikiSectionId.DELIVERY))

    @Test fun phase() = shot("wiki-delivery-phase", page(WikiSectionId.DELIVERY, "tb2"))

    @Test fun updates() = shot("wiki-updates", page(WikiSectionId.UPDATES))

    @Test fun updatesFoot() = shot("wiki-updates-foot", page(WikiSectionId.UPDATES)) { reveal("Last week") }

    @Test fun update() = shot("wiki-update", page(WikiSectionId.UPDATES)) { reveal("Offline maps are with Apple"); text("Offline maps are with Apple").performClick() }

    @Test fun updateNew() = shot("wiki-update-new", page(WikiSectionId.UPDATES)) { text("Write update").performClick() }

    @Test fun meetingsShare() = shot("wiki-meetings-share", page(WikiSectionId.MEETINGS)) { text("Share meetings").performClick() }

    @Test fun meetings() = shot("wiki-meetings", page(WikiSectionId.MEETINGS))

    @Test fun meeting() = shot("wiki-meeting", page(WikiSectionId.MEETINGS, "mt1"))

    @Test fun team() = shot("wiki-team", page(WikiSectionId.TEAM))

    @Test fun person() = shot("wiki-person", page(WikiSectionId.TEAM, "u4"))

    @Test fun requests() = shot("wiki-requests", page(WikiSectionId.INTAKE))

    @Test fun request() = shot("wiki-request", page(WikiSectionId.INTAKE, "r1"))

    @Test fun requestFoot() = shot("wiki-request-foot", page(WikiSectionId.INTAKE, "r1")) { compose.onAllNodes(hasScrollToNodeAction()).onLast().performTouchInput { repeat(4) { swipeUp() } } }

    @Test fun requestNew() = shot("wiki-request-new", page(WikiSectionId.INTAKE)) { text("New request").performClick() }

    @Test fun launchpad() = shot("wiki-launchpad", page(WikiSectionId.LAUNCHPAD))

    @Test fun launchpadItem() = shot("wiki-launchpad-item", page(WikiSectionId.LAUNCHPAD)) { text("Domain and DNS access").performClick() }

    @Test fun launchpadQuestion() = shot("wiki-launchpad-question", page(WikiSectionId.LAUNCHPAD)) { text("Who answers App Store reviews?").performClick() }

    @Test fun launchpadNew() = shot("wiki-launchpad-new", page(WikiSectionId.LAUNCHPAD)) { text("Add item").performClick() }

    @Test fun launchpadDoc() = shot("wiki-launchpad-doc", page(WikiSectionId.LAUNCHPAD, "privacy"))

    @Test fun courses() = shot("wiki-courses", page(WikiSectionId.COURSE_REQUESTS))

    @Test fun courseMenu() = shot("wiki-courses-menu", page(WikiSectionId.COURSE_REQUESTS)) { text("Pinewood Heath").performTouchInput { longClick() } }

    @Test fun metrics() = shot("wiki-metrics", page(WikiSectionId.METRICS))

    @Test fun metric() = shot("wiki-metric", page(WikiSectionId.METRICS, "revenue"))

    @Test fun invoices() = shot("wiki-invoices", page(WikiSectionId.INVOICES))

    @Test fun platforms() = shot("wiki-platforms", page(WikiSectionId.PLATFORMS))

    @Test fun platform() = shot("wiki-platform", page(WikiSectionId.PLATFORMS, "pl3"))

    @Test fun resources() = shot("wiki-resources", page(WikiSectionId.DOCUMENTS))

    @Test fun monitors() = shot("wiki-monitors", page(WikiSectionId.MONITORS))

    @Test fun monitorsEmpty() = shot("wiki-monitors-empty", fresh(WikiSectionId.MONITORS))

    @Test fun monitor() = shot("wiki-monitor", page(WikiSectionId.MONITORS, "mo2"))

    @Test fun monitorFoot() = shot("wiki-monitor-foot", page(WikiSectionId.MONITORS, "mo1")) { reveal("Domain renews") }

    @Test fun monitorNew() = shot("wiki-monitor-new", page(WikiSectionId.MONITORS)) { text("New monitor").performClick() }

    @Test fun maintenance() = shot("wiki-monitor-maintenance", page(WikiSectionId.MONITORS, "mo2")) { text("Pause alerts for maintenance").performClick() }

    @Test fun incident() = shot("wiki-incident", page(WikiSectionId.MONITORS, "i1"))

    @Test fun incidentUpdate() = shot("wiki-incident-update", page(WikiSectionId.MONITORS, "i1")) { text("Post update").performClick() }

    @Test fun changelog() = shot("wiki-changelog", page(WikiSectionId.CHANGELOG))

    @Test fun changelogFound() = shot("wiki-changelog-found", page(WikiSectionId.CHANGELOG, "ch5"))

    @Test fun changelogNew() = shot("wiki-changelog-new", page(WikiSectionId.CHANGELOG)) { text("New entry").performClick() }

    @Test fun pages() = shot("wiki-pages", page(WikiSectionId.PAGES))

    @Test fun faq() = shot("wiki-page", page(WikiSectionId.PAGES, "p2"))

    @Test fun docs() = shot("wiki-docs", page(WikiSectionId.DOCS))

    @Test fun runbook() = shot("wiki-doc", page(WikiSectionId.DOCS, "d2"))

    @Test fun api() = shot("wiki-api", page(WikiSectionId.DOCS, "d3"))

    @Test fun endpoint() = shot("wiki-endpoint", page(WikiSectionId.DOCS, "d3", "GET /routes"))

    @Test fun gone() = shot("wiki-gone", page(WikiSectionId.PAGES, "nothing"))
}
