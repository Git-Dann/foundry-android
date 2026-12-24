package uk.co.gitwork.foundry

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Test
import uk.co.gitwork.foundry.core.model.FoundryDocument
import uk.co.gitwork.foundry.core.model.FoundryDocument.Kind
import uk.co.gitwork.foundry.core.model.FoundryDocument.Status
import uk.co.gitwork.foundry.documents.DocumentCommentsRoute
import uk.co.gitwork.foundry.documents.DocumentVersionsRoute
import uk.co.gitwork.foundry.documents.DocumentVisitsRoute
import uk.co.gitwork.foundry.documents.Grouping
import uk.co.gitwork.foundry.documents.groupDocuments
import uk.co.gitwork.foundry.shell.DocumentRoute
import uk.co.gitwork.foundry.shell.DocumentsRoute
import java.time.LocalDate
import java.time.ZoneOffset

class DocumentShots(look: Look) : ScreenshotTest(look) {
    private fun text(text: String) = compose.onAllNodes(hasText(text, substring = true)).onLast()
    private fun reveal(text: String) = compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(text))
    private fun more() = compose.onAllNodes(hasContentDescription("More", substring = true)).onLast().performClick()

    @Test fun list() = shot("document-list", DocumentsRoute)

    @Test fun rowMenu() = shot("document-row-menu", DocumentsRoute) { text("December invoice").performTouchInput { longClick() } }

    @Test fun filter() = shot("document-filter", DocumentsRoute) { compose.onAllNodes(hasText("Status")).onFirst().performClick() }

    @Test fun nothingFound() = shot("document-search", DocumentsRoute) { compose.onNode(hasSetTextAction()).performTextInput("lighthouse") }

    @Test fun proposal() = shot("document-proposal", DocumentRoute("d1", "Booking app proposal"))

    @Test fun proposalFoot() = shot("document-proposal-foot", DocumentRoute("d1", "Booking app proposal")) { reveal("Comments") }

    @Test fun invoice() = shot("document-invoice", DocumentRoute("d8", "November invoice"))

    @Test fun agreement() = shot("document-signing", DocumentRoute("d3", "Support and maintenance agreement for the member app")) { reveal("Comments") }

    @Test fun archived() = shot("document-archived", DocumentRoute("d7", "Old website scope"))

    @Test fun menu() = shot("document-menu", DocumentRoute("d1", "Booking app proposal")) { more() }

    @Test fun stopSharing() = shot("document-stop-sharing", DocumentRoute("d1", "Booking app proposal")) {
        reveal("Share with a link")
        text("Share with a link").performClick()
    }

    @Test fun missing() = shot("document-missing", DocumentRoute("gone", ""))

    @Test fun comments() = shot("document-comments", DocumentCommentsRoute("d1"))

    @Test fun noComments() = shot("document-no-comments", DocumentCommentsRoute("d4"))

    @Test fun reply() = shot("document-reply", DocumentCommentsRoute("d1")) { text("Comment").performClick() }

    @Test fun versions() = shot("document-versions", DocumentVersionsRoute("d1"))

    @Test fun visits() = shot("document-visits", DocumentVisitsRoute("d1"))
}

class DocumentGroupTests {
    private val today = LocalDate.of(2026, 12, 24)
    private fun document(id: String, daysAgo: Long, client: String?, star: Boolean = false) = FoundryDocument(
        id, id, client, Status.DRAFT, today.minusDays(daysAgo).atTime(9, 0).toInstant(ZoneOffset.UTC), documentType = Kind.BRIEF, isFavorite = star,
    )
    private val all = listOf(document("a", 40, "Tidewater"), document("b", 0, null), document("c", 1, "harbour"), document("d", 5, "Beacon", star = true), document("e", 7, "Beacon"))

    @Test fun `by when they changed, starred first`() = assertEquals(
        listOf("Favourites", "Today", "Yesterday", "Previous 7 days", "November 2026"),
        groupDocuments(all, Grouping.UPDATED, today, ZoneOffset.UTC).map { it.title },
    )

    @Test fun `by client, with no client last`() =
        assertEquals(listOf("Favourites", "Beacon", "harbour", "Tidewater", "No client"), groupDocuments(all, Grouping.CLIENT, today, ZoneOffset.UTC).map { it.title })
}
