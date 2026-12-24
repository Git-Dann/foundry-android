package uk.co.gitwork.foundry.backstage

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.shell.BackstageArea
import uk.co.gitwork.foundry.shell.BackstageRoute

/** The pages this area draws. */
fun EntryProviderScope<NavKey>.backstageEntries() {
    entry<BackstageRoute> {
        when (it.area) {
            null -> BackstageScreen()
            BackstageArea.LEAVE -> LeaveListScreen(everyone = false)
            BackstageArea.TEAM_LEAVE -> LeaveListScreen(everyone = true)
            BackstageArea.EXPENSES -> ExpenseListScreen(everyone = false)
            BackstageArea.TEAM_EXPENSES -> ExpenseListScreen(everyone = true)
            BackstageArea.CALENDAR -> TeamCalendarScreen()
            BackstageArea.COMING_UP -> ComingUpScreen()
            BackstageArea.ALLOWANCES -> AllowancesScreen()
        }
    }
}
