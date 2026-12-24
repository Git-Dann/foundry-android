package uk.co.gitwork.foundry.notes

import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.shell.AskNoteRoute
import uk.co.gitwork.foundry.shell.NoteRoute
import uk.co.gitwork.foundry.shell.NotesRoute
import uk.co.gitwork.foundry.shell.RecorderRoute
import uk.co.gitwork.foundry.ui.EmptyState

private const val SCENE = "notes"

/** The pages this area draws. On a wide screen the list and a note, or the recorder, sit side by side. */
fun EntryProviderScope<NavKey>.noteEntries() {
    entry<NotesRoute>(metadata = ListDetailSceneStrategy.listPane(SCENE) { EmptyState("Choose a note") }) { NotesScreen() }
    entry<NoteRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { NoteScreen(it.id) }
    entry<RecorderRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { RecorderScreen() }
    entry<AskNoteRoute>(metadata = ListDetailSceneStrategy.detailPane(SCENE)) { AskNoteScreen(it.id, it.title) }
}
