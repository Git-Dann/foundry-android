package uk.co.gitwork.foundry.documents

import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import uk.co.gitwork.foundry.shell.DocumentRoute
import uk.co.gitwork.foundry.shell.DocumentsRoute
import uk.co.gitwork.foundry.shell.Route
import uk.co.gitwork.foundry.ui.EmptyState

@Serializable internal data class DocumentVersionsRoute(val id: String) : Route
@Serializable internal data class DocumentVisitsRoute(val id: String) : Route
@Serializable internal data class DocumentCommentsRoute(val id: String) : Route

private const val SCENE = "documents"

/** The pages this area draws. On a wide screen the list and a document sit side by side. */
fun EntryProviderScope<NavKey>.documentEntries() {
    entry<DocumentsRoute>(metadata = ListDetailSceneStrategy.listPane(SCENE) { EmptyState("Choose a document") }) { DocumentsScreen() }
    entry<DocumentRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { DocumentScreen(it.id, it.title) }
    entry<DocumentVersionsRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { DocumentVersionsScreen(it.id) }
    entry<DocumentVisitsRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { DocumentVisitsScreen(it.id) }
    entry<DocumentCommentsRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { DocumentCommentsScreen(it.id) }
}
