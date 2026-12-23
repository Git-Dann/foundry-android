package uk.co.gitwork.foundry.home

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.account.AccountScreen
import uk.co.gitwork.foundry.shell.HomeRoute
import uk.co.gitwork.foundry.shell.AccountRoute
import uk.co.gitwork.foundry.shell.LocalNavigator
import uk.co.gitwork.foundry.shell.TabPage
import uk.co.gitwork.foundry.ui.EmptyState

/** The pages this area draws. */
fun EntryProviderScope<NavKey>.homeEntries() {
    entry<HomeRoute> { TabPage { EmptyState("Not built yet") } }
    entry<AccountRoute> { AccountScreen(LocalNavigator.current::back) }
}
