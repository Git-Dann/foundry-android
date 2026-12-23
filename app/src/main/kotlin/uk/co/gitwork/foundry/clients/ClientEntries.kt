package uk.co.gitwork.foundry.clients

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.shell.ClientsRoute
import uk.co.gitwork.foundry.shell.TabPage
import uk.co.gitwork.foundry.ui.EmptyState

/** The pages this area draws. */
fun EntryProviderScope<NavKey>.clientEntries() {
    entry<ClientsRoute> { TabPage { EmptyState("Not built yet") } }
}
