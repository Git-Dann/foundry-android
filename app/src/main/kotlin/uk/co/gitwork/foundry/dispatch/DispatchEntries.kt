package uk.co.gitwork.foundry.dispatch

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.shell.DispatchRoute

/** The pages this area draws. */
fun EntryProviderScope<NavKey>.dispatchEntries() {
    entry<DispatchRoute> { DispatchScreen() }
}
