package uk.co.gitwork.foundry.dispatch

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.shell.DispatchRoute
import uk.co.gitwork.foundry.shell.TabPage
import uk.co.gitwork.foundry.ui.EmptyState

/** The pages this area draws. */
fun EntryProviderScope<NavKey>.dispatchEntries() {
    entry<DispatchRoute> { TabPage { EmptyState("Not built yet") } }
}
