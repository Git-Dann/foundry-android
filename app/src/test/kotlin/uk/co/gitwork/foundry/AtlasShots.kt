package uk.co.gitwork.foundry

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Before
import org.junit.Test
import uk.co.gitwork.foundry.atlas.AtlasReading
import uk.co.gitwork.foundry.samples.AtlasSample
import uk.co.gitwork.foundry.shell.AccountRoute
import uk.co.gitwork.foundry.shell.AtlasClientRoute
import uk.co.gitwork.foundry.shell.AtlasFolderRoute
import uk.co.gitwork.foundry.shell.AtlasMapRoute
import uk.co.gitwork.foundry.shell.AtlasRoute

class AtlasShots(look: Look) : ScreenshotTest(look) {
    @Before fun noModel() { AtlasReading.writer = AtlasReading.none }
    @After fun usual() { AtlasSample.isOnline = true; AtlasSample.more = 0; AtlasReading.writer = AtlasReading.none }

    @Test fun atlas() = shot("atlas", AtlasRoute)
    @Test fun atlasAway() { AtlasSample.isOnline = false; shot("atlas-away", AtlasRoute) }
    @Test fun account() = shot("account-atlas", AccountRoute) { compose.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("What Atlas reads", substring = true)) }
    @Test fun map() = shot("atlas-map", AtlasMapRoute)
    @Test fun mapPicked() = shot("atlas-map-picked", AtlasMapRoute) {
        // Second by name, so one step round from Atlas itself is the first.
        compose.onNode(hasContentDescription("Atlas, connected")).performSemanticsAction(SemanticsActions.SetProgress) { it(2f) }
    }
    @Test fun mapFull() { AtlasSample.more = 18; shot("atlas-map-full", AtlasMapRoute) }
    @Test fun client() = shot("atlas-client", AtlasClientRoute("harbour-health", "Harbour Health"))
    @Test fun answer() = answer("atlas-answer")
    @Test fun answerFromGemini() {
        AtlasReading.writer = { flowOf("Launch is planned for the second week of January, once the test group has signed off.") }
        answer("atlas-answer-gemini")
    }

    private fun answer(name: String) = shot(name, AtlasClientRoute("harbour-health", "Harbour Health")) {
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("What did we agree about launch?")
        settle()
        compose.onNode(hasContentDescription("Send")).performClick()
    }
    @Test fun folder() = shot("atlas-folder", AtlasFolderRoute("harbour-health", "", "Harbour Health"))
}
