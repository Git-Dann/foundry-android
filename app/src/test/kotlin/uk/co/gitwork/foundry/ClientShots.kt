package uk.co.gitwork.foundry

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import org.junit.Test
import org.robolectric.annotation.Config
import uk.co.gitwork.foundry.samples.isEmptyBusiness
import uk.co.gitwork.foundry.shell.ClientRoute
import uk.co.gitwork.foundry.shell.ClientsRoute
import uk.co.gitwork.foundry.shell.Tab
import java.util.concurrent.TimeUnit

class ClientShots(look: Look) : ScreenshotTest(look) {
    private val harbour = ClientRoute("harbour-health", "Harbour Health")

    private val card get() = compose.onAllNodes(hasText("Harbour Health") and hasText("Retainer"))
    private fun tap(text: String) { compose.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick(); settle() }
    private fun press(description: String) { compose.onAllNodes(hasContentDescription(description, substring = true)).onFirst().performClick(); settle() }
    /** Each part of a client's page loads on its own, so on a busy computer the one looked for can still be on its way. */
    private fun scrollTo(text: String) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (runCatching { compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text)) }.isFailure) {
            check(System.nanoTime() < end) { "Never found \u201c$text\u201d on the page" }
            settle()
        }
        settle()
    }
    private fun swipe() { compose.onAllNodes(hasScrollToNodeAction()).onFirst().performTouchInput { swipeUp(bottom * 0.9f, bottom * 0.25f, 400) }; settle() }
    private fun menu(item: String) { press("More"); tap(item) }

    @Test fun list() = shot("clients", ClientsRoute, Tab.CLIENTS)
    @Test fun listEnd() = shot("clients-end", ClientsRoute, Tab.CLIENTS) { scrollTo("Recently deleted") }
    @Test fun noClients() {
        isEmptyBusiness = true
        try { shot("clients-none", ClientsRoute, Tab.CLIENTS) } finally { isEmptyBusiness = false }
    }
    @Test fun cardMenu() = shot("clients-menu", ClientsRoute, Tab.CLIENTS) {
        card.onFirst().performTouchInput { longClick() }
    }

    /** Part of the way from the card to the page, and back again. */
    @Test fun opening() = shot("client-back", ClientsRoute, Tab.CLIENTS) {
        compose.mainClock.autoAdvance = false
        card.onFirst().performClick()
        repeat(9) { compose.mainClock.advanceTimeByFrame() }
        save("client-opening")
        compose.mainClock.autoAdvance = true
        settle()
        press("Back")
    }
    @Test fun leads() = shot("clients-leads", ClientsRoute, Tab.CLIENTS) { tap("Leads  2") }
    @Test fun deleted() = shot("clients-deleted", ClientsRoute, Tab.CLIENTS) { scrollTo("Recently deleted"); tap("Recently deleted") }
    @Test fun page() = shot("client", harbour, Tab.CLIENTS)
    @Test fun page2() = shot("client-2", harbour, Tab.CLIENTS) { swipe() }
    @Test fun page3() = shot("client-3", harbour, Tab.CLIENTS) { swipe(); swipe() }
    @Test fun delete() = shot("client-delete", harbour, Tab.CLIENTS) { menu("Delete client") }
    @Test fun page4() = shot("client-4", harbour, Tab.CLIENTS) { swipe(); swipe(); swipe() }
    @Test fun northwind() = shot("client-northwind", ClientRoute("northwind-outdoors", "Northwind Outdoors"), Tab.CLIENTS)
    @Test fun juniper() = shot("client-juniper", ClientRoute("juniper-studio", "Juniper Studio"), Tab.CLIENTS)
    @Test fun beacon() = shot("client-beacon", ClientRoute("beacon-energy", "Beacon Energy"), Tab.CLIENTS)
    @Test fun empty() = shot("client-empty", ClientRoute("orchard-lane", "Orchard Lane"), Tab.CLIENTS)
    @Test fun missing() = shot("client-missing", ClientRoute("nobody", ""), Tab.CLIENTS)
    @Test fun more() = shot("client-menu", harbour, Tab.CLIENTS) { press("More") }
    @Test fun pause() = shot("client-pause", harbour, Tab.CLIENTS) { menu("Pause client") }
    @Test fun edit() = shot("client-edit", harbour, Tab.CLIENTS) { menu("Edit client") }
    @Test fun new() = shot("client-new", ClientsRoute, Tab.CLIENTS) { press("New client") }
    @Test fun project() = shot("project-new", harbour, Tab.CLIENTS) { menu("New project") }
    @Test fun projectEdit() = shot("project-edit", harbour, Tab.CLIENTS) { scrollTo("Clinic portal"); tap("Clinic portal") }
    @Test fun person() = shot("client-person", harbour, Tab.CLIENTS) { scrollTo("Amara Okafor"); tap("Amara Okafor") }
    @Test fun developers() = shot("client-developers", harbour, Tab.CLIENTS) { scrollTo("Team"); tap("Add") }
    @Test fun facts() = shot("client-facts", harbour, Tab.CLIENTS) { scrollTo("Facts and decisions"); tap("See all") }
}

/** An unfolded phone or a tablet: the list and the client side by side. */
@Config(application = TestApp::class, qualifiers = "w1000dp-h800dp-xhdpi")
class ClientWideShots(look: Look) : ScreenshotTest(look) {
    @Test fun list() = shot("clients-wide", ClientsRoute, Tab.CLIENTS)
    @Test fun client() = shot("client-wide", ClientsRoute, Tab.CLIENTS) {
        compose.onAllNodes(hasText("Harbour Health") and hasText("Retainer")).onFirst().performClick()
    }
}
