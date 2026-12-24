package uk.co.gitwork.foundry.work

import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import uk.co.gitwork.foundry.shell.BoardRoute
import uk.co.gitwork.foundry.shell.TaskRoute
import uk.co.gitwork.foundry.shell.ToDoRoute
import uk.co.gitwork.foundry.shell.WorkRoute
import uk.co.gitwork.foundry.ui.EmptyState
import uk.co.gitwork.foundry.work.tasks.BoardPage
import uk.co.gitwork.foundry.work.tasks.TaskPage
import uk.co.gitwork.foundry.work.todos.ToDoPage
import uk.co.gitwork.foundry.work.todos.WorkPage

private const val SIDE_BY_SIDE = "work"

/** The pages this area draws. On a wide screen a task opens beside the Work tab's list. */
fun EntryProviderScope<NavKey>.workEntries() {
    entry<WorkRoute>(metadata = ListDetailSceneStrategy.listPane(SIDE_BY_SIDE) { EmptyState("Choose a task", "It opens here.") }) { WorkPage() }
    entry<TaskRoute>(metadata = ListDetailSceneStrategy.detailPane(SIDE_BY_SIDE)) { TaskPage(it) }
    entry<ToDoRoute> { ToDoPage(it) }
    entry<BoardRoute> { BoardPage(it) }
}
