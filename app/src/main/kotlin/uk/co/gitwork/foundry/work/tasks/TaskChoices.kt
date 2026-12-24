package uk.co.gitwork.foundry.work.tasks

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.BoardColumn
import uk.co.gitwork.foundry.core.model.TaskBlockRef
import uk.co.gitwork.foundry.core.model.TaskPerson
import uk.co.gitwork.foundry.core.model.TaskRelease
import uk.co.gitwork.foundry.core.model.TasksApi

/**
 * What a client's task can be given: who can take it, its releases, the plan's categories and the
 * board's columns. Each comes from its own route, so one that's refused leaves the others, and the
 * form then only offers what loaded.
 */
data class TaskChoices(
    val people: List<TaskPerson> = emptyList(),
    val releases: List<TaskRelease> = emptyList(),
    val categories: List<TaskBlockRef> = emptyList(),
    val columns: List<BoardColumn> = emptyList(),
) {
    companion object {
        suspend fun cached(api: ApiClient, clientId: String) = TaskChoices(
            api.cached(TasksApi.people()).orEmpty(), api.cached(TasksApi.releases(clientId)).orEmpty(),
            api.cached(TasksApi.categories(clientId)).orEmpty(), api.cached(TasksApi.boardColumns(clientId)).orEmpty(),
        )

        suspend fun load(api: ApiClient, clientId: String): TaskChoices = coroutineScope {
            val people = async { api.freshOrKept(TasksApi.people()) }
            val releases = async { api.freshOrKept(TasksApi.releases(clientId)) }
            val categories = async { api.freshOrKept(TasksApi.categories(clientId)) }
            val columns = async { api.freshOrKept(TasksApi.boardColumns(clientId)) }
            TaskChoices(people.await(), releases.await(), categories.await(), columns.await())
        }

        private suspend fun <T> ApiClient.freshOrKept(endpoint: Endpoint<List<T>>): List<T> =
            try { send(endpoint) } catch (_: ApiError) { cached(endpoint).orEmpty() }
    }
}
