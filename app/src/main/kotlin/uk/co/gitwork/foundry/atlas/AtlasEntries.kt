package uk.co.gitwork.foundry.atlas

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.shell.AtlasClientRoute
import uk.co.gitwork.foundry.shell.AtlasFolderRoute
import uk.co.gitwork.foundry.shell.AtlasMapRoute
import uk.co.gitwork.foundry.shell.AtlasRoute

fun EntryProviderScope<NavKey>.atlasEntries() {
    entry<AtlasRoute> { AtlasScreen() }
    entry<AtlasMapRoute> { AtlasMapScreen() }
    entry<AtlasClientRoute> { AtlasClientScreen(it.slug, it.name) }
    entry<AtlasFolderRoute> { AtlasFolderScreen(it.slug, it.folder, it.title) }
}
