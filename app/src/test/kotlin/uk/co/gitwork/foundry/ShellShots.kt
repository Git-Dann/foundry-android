package uk.co.gitwork.foundry

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasContentDescription
import org.junit.Test
import uk.co.gitwork.foundry.shell.AccountRoute
import uk.co.gitwork.foundry.shell.HomeRoute
import uk.co.gitwork.foundry.welcome.Welcome

class ShellShots : ScreenshotTest() {
    @Test fun home() = shot("home", HomeRoute)
    @Test fun account() = shot("account", AccountRoute)
    @Test fun menu() = shot("menu", HomeRoute) { compose.onNode(hasContentDescription("Menu", substring = true)).performClick() }
    @Test fun welcome() = (0..5).forEach { page ->
        shot("welcome$page", listOf(if (page % 2 == 0) Look.LIGHT else Look.DARK)) { uk.co.gitwork.foundry.ui.FoundryTheme { Welcome("Dana", page) {} } }
    }
}
