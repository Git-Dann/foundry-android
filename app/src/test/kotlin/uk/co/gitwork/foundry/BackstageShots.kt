package uk.co.gitwork.foundry

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Test
import uk.co.gitwork.foundry.shell.BackstageArea
import uk.co.gitwork.foundry.shell.BackstageRoute

private fun area(area: BackstageArea) = BackstageRoute(area)

class BackstageShots(look: Look) : ScreenshotTest(look) {
    private fun scrollTo(text: String) = compose.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).onFirst().performScrollToNode(hasText(text))
    private fun tap(text: String) = compose.onAllNodes(hasText(text)).onFirst().performClick()
    private fun openMenu() = compose.onNode(hasContentDescription("New")).performClick()

    @Test fun backstage() = shot("backstage", BackstageRoute())
    @Test fun backstageEnd() = shot("backstage-end", BackstageRoute()) { scrollTo("Holiday allowances") }
    @Test fun newMenu() = shot("backstage-new", BackstageRoute()) { openMenu() }
    @Test fun requestLeave() = shot("leave-form", BackstageRoute()) { openMenu(); settle(); tap("Request leave") }
    @Test fun addExpense() = shot("expense-form", BackstageRoute()) { openMenu(); settle(); tap("Add expense") }
    @Test fun markOff() = shot("mark-off-form", BackstageRoute()) { openMenu(); settle(); tap("Mark someone off") }
    @Test fun leaveSheet() = shot("backstage-leave-sheet", BackstageRoute()) { tap("Amara Okafor") }
    @Test fun expenseSheet() = shot("backstage-expense-sheet", BackstageRoute()) { scrollTo("Priya Shah"); tap("Priya Shah") }
    @Test fun leaveList() = shot("leave-list", area(BackstageArea.LEAVE))
    @Test fun everyonesLeave() = shot("leave-everyone", area(BackstageArea.TEAM_LEAVE))
    @Test fun expenseList() = shot("expense-list", area(BackstageArea.EXPENSES))
    @Test fun teamCalendar() = shot("team-calendar", area(BackstageArea.CALENDAR))
    @Test fun comingUp() = shot("coming-up", area(BackstageArea.COMING_UP))
    @Test fun allowances() = shot("allowances", area(BackstageArea.ALLOWANCES))
    @Test fun allowanceSheet() = shot("allowance-sheet", area(BackstageArea.ALLOWANCES)) { tap("Amara Okafor") }
}
