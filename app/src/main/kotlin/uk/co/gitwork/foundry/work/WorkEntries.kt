package uk.co.gitwork.foundry.work

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.shell.WorkRoute
import uk.co.gitwork.foundry.shell.TabPage
import uk.co.gitwork.foundry.ui.EmptyState

/** The pages this area draws. */
fun EntryProviderScope<NavKey>.workEntries() {
    entry<WorkRoute> { TabPage { EmptyState("Not built yet") } }
}
