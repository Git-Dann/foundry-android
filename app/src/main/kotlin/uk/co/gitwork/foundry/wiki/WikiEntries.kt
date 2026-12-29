package uk.co.gitwork.foundry.wiki

import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy.Companion.detailPane
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy.Companion.listPane
import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.core.model.ClientWiki
import uk.co.gitwork.foundry.core.model.WikiSectionId
import uk.co.gitwork.foundry.shell.WikiPageRoute
import uk.co.gitwork.foundry.shell.WikiRoute
import uk.co.gitwork.foundry.ui.EmptyState

/** The pages this area draws. */
fun EntryProviderScope<NavKey>.wikiEntries() {
    entry<WikiRoute>(metadata = listPane("wiki") { EmptyState("Choose a page") }) { WikiHome(it) }
    entry<WikiPageRoute>(metadata = detailPane("wiki")) { route ->
        WikiFrame(route.slug) { model, wiki -> SectionPage(model, wiki, route.section, route.item, route.part) }
    }
}

/** One part of a wiki; or, with [item], one thing in it. */
@Composable
fun SectionPage(model: WikiModel, wiki: ClientWiki, section: WikiSectionId, item: String? = null, part: String? = null) {
    when (section) {
        WikiSectionId.BOARD -> if (item == null) PlanPage(model) else StagePage(model, item)
        WikiSectionId.DELIVERY -> if (item == null) DeliveryPage(model, wiki) else PhasePage(model, wiki, item)
        WikiSectionId.UPDATES -> if (item == null) UpdatesPage(model) else UpdatePage(model, item)
        WikiSectionId.MEETINGS -> if (item == null) MeetingsPage(model, wiki) else wiki.meetings.meetings.firstOrNull { it.id == item }?.let { MeetingPage(model, it) } ?: GonePage("Meeting")
        WikiSectionId.TEAM -> if (item == null) TeamPage(model, wiki) else (wiki.productTeam + wiki.team).firstOrNull { it.id == item }?.let { PersonPage(model, it) } ?: GonePage("Team")
        WikiSectionId.INTAKE -> if (item == null) RequestsPage(model, wiki) else RequestPage(model, wiki, item)
        WikiSectionId.LAUNCHPAD -> if (item == null) LaunchpadPage(model, wiki) else LaunchpadDocPage(model, wiki, item)
        WikiSectionId.COURSE_REQUESTS -> CoursesPage(model)
        WikiSectionId.METRICS -> if (item == null) MetricsPage(model, wiki) else MetricPage(model, wiki, item)
        WikiSectionId.INVOICES -> InvoicesPage(model)
        WikiSectionId.PLATFORMS -> if (item == null) PlatformsPage(model, wiki) else PlatformPage(model, wiki, item)
        WikiSectionId.MONITORS -> if (item == null) MonitorsPage(model, wiki) else MonitorOrIncidentPage(model, wiki, item)
        WikiSectionId.CHANGELOG -> ChangelogPage(model, wiki, item)
        WikiSectionId.DOCUMENTS -> ResourcesPage(model, wiki)
        WikiSectionId.PAGES -> if (item == null) TextPagesPage(model, wiki) else TextPagePage(model, wiki, item)
        WikiSectionId.DOCS -> if (item == null) DocsPage(model, wiki) else DocPage(model, wiki, item, part)
        else -> GonePage(section.title)
    }
}
