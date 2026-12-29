package uk.co.gitwork.foundry.work.tasks

import androidx.compose.material3.SnackbarHostState
import uk.co.gitwork.foundry.ui.offersUndo
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.BoardColumn
import uk.co.gitwork.foundry.core.model.BoardFilter
import uk.co.gitwork.foundry.core.model.BoardLane
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskBlockRef
import uk.co.gitwork.foundry.core.model.TaskBoard
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.TaskPatch
import uk.co.gitwork.foundry.core.model.TaskReleaseRef
import uk.co.gitwork.foundry.core.model.TaskUserRef
import uk.co.gitwork.foundry.core.model.TasksApi
import uk.co.gitwork.foundry.session.AppModel
import java.time.Instant
import java.time.LocalDate

/** One column as it's drawn. */
data class Lane(val lane: BoardLane, val tasks: List<ClientTask>)

/** A client's task board: its cards and columns, what it's narrowed to, and every change made on it. */
class BoardModel(private val app: AppModel, private val slug: String) : ViewModel() {
    private val api = app.api

    var client by mutableStateOf(ref())
        private set
    var tasks by mutableStateOf<List<ClientTask>>(emptyList())
        private set
    var columns by mutableStateOf<List<BoardColumn>>(emptyList())
        private set
    var isLoading by mutableStateOf(true)
        private set
    /** The board couldn't be read and there's nothing to show. */
    var loadFailure by mutableStateOf<String?>(null)
        private set
    /** A change that was refused, for a snackbar. */
    var failure by mutableStateOf<String?>(null)
    var filter by mutableStateOf(BoardFilter())
        private set

    /** Counts changes made here, so a refresh that began before one doesn't undo it on screen. */
    private var edits = 0

    val me: TaskUserRef? get() = app.user?.let { TaskUserRef(it.id, app.name, app.me?.avatarUrl) }

    val lanes: List<Lane> by derivedStateOf {
        val today = LocalDate.now().toString()
        val arranged = TaskBoard.arrange(tasks.filter { filter.matches(it, today) }, columns)
        TaskBoard.lanes(columns).map { Lane(it, arranged[it.id].orEmpty()) }
    }

    // What the board's own tasks offer the filter.
    val people: List<TaskUserRef> by derivedStateOf { tasks.flatMap { it.assignees }.distinctBy { it.id }.sortedBy { it.name.lowercase() } }
    val releases: List<TaskReleaseRef> by derivedStateOf {
        tasks.mapNotNull { it.release }.filter { it.number.isNotEmpty() }.distinctBy { it.id }.sortedByDescending { it.number }
    }
    val categories: List<TaskBlockRef> by derivedStateOf { tasks.mapNotNull { it.featureBlock }.distinctBy { it.id }.sortedBy { it.name.lowercase() } }

    init {
        viewModelScope.launch {
            if (app.prefs.get(MINE_ONLY) == true) filter = filter.copy(personId = app.user?.id)
            load()
        }
        viewModelScope.launch {
            TaskNews.items.collect { news ->
                val task = news.task
                when {
                    news.from === this@BoardModel -> {}
                    task == null -> take(news.id, null)
                    task.client.slug == slug -> take(task.id, task)
                }
            }
        }
    }

    private fun ref() = app.clientBook.find(slug)?.let { TaskClientRef(it.id, it.name, it.slug) }

    /** [asked]: the person pulled to refresh, so a failure is said even with cards on show. */
    suspend fun load(asked: Boolean = false) {
        if (client == null) {
            app.clientBook.refresh()
            client = ref()
        }
        val id = client?.id
        if (id == null) {
            loadFailure = app.clientBook.failure?.message ?: "This client isn\u2019t in your list any more."
            isLoading = false
            return
        }
        if (tasks.isEmpty()) api.cached(TasksApi.tasks(clientId = id, limit = LIMIT))?.let { kept ->
            tasks = kept
            columns = api.cached(TasksApi.boardColumns(id)) ?: columns
            isLoading = false
        }
        val before = edits
        try {
            coroutineScope {
                // Columns that don't load keep what's on show: without them every card in "QA" would
                // jump to its status's own column.
                val fresh = async { orNull(TasksApi.boardColumns(id)) }
                val loaded = api.send(TasksApi.tasks(clientId = id, limit = LIMIT))
                columns = fresh.await() ?: columns
                if (edits == before) tasks = loaded
                loadFailure = null
            }
        } catch (error: ApiError) {
            if (tasks.isEmpty()) loadFailure = error.message else if (asked) failure = error.message
        }
        isLoading = false
    }

    private suspend fun <T> orNull(endpoint: Endpoint<T>): T? = try { api.send(endpoint) } catch (_: ApiError) { null }

    /** Narrows the board. "Assigned to me" is remembered for the next board too. */
    fun narrow(to: BoardFilter) {
        val mine = to.personId != null && to.personId == app.user?.id
        if (to.personId != filter.personId) viewModelScope.launch { app.prefs.set(MINE_ONLY, mine) }
        filter = to
    }

    fun showEverything() = narrow(BoardFilter())

    /** Drops a card into a lane before another card, or at its end when [beforeId] is null. */
    fun move(taskId: String, laneId: String, beforeId: String?) {
        val lane = TaskBoard.lanes(columns).firstOrNull { it.id == laneId } ?: return
        val before = tasks.firstOrNull { it.id == taskId } ?: return
        val key = TaskBoard.placement(taskId, TaskBoard.arrange(tasks, columns)[laneId].orEmpty(), beforeId)
        changed(before.copy(status = lane.stage, orderKey = key, boardColumnId = lane.columnId))
        viewModelScope.launch {
            try {
                val saved = api.send(TasksApi.move(taskId, lane.stage, key, lane.columnId, beforeId)).keepingCounts(before)
                changed(saved)
                // Two cards shared a key, so the server spaced the whole column out again: every other key here is old.
                if (saved.orderKey != key) load()
            } catch (error: ApiError) {
                changed(before)
                failure = error.message
                // The board's columns may have changed on the web.
                load()
            }
        }
    }

    fun laneId(task: ClientTask): String = TaskBoard.laneId(task, columns)

    fun archive(task: ClientTask, snackbar: SnackbarHostState) {
        change(task, task.copy(archivedAt = Instant.now().toString()), TaskPatch(archived = true))
        viewModelScope.launch { if (snackbar.offersUndo("Archived")) restore(task)?.let { failure = it } }
    }

    /** Null once it's back on the board, else what went wrong: the archive covers the board, and says it there. */
    suspend fun restore(task: ClientTask): String? = viewModelScope.async {
        try {
            changed(api.send(TasksApi.update(task.id, TaskPatch(archived = false))).keepingDetails(task))
            null
        } catch (error: ApiError) {
            error.message
        }
    }.await()

    /** Puts someone on a task, or takes them off. */
    fun toggle(person: TaskUserRef, task: ClientTask) {
        val next = if (task.assignees.any { it.id == person.id }) task.assignees.filter { it.id != person.id } else task.assignees + person
        change(task, task.copy(assignees = next), TaskPatch(assigneeIds = next.map { it.id }))
    }

    private fun change(before: ClientTask, after: ClientTask, patch: TaskPatch) {
        changed(after)
        viewModelScope.launch {
            try {
                changed(api.send(TasksApi.update(before.id, patch)).keepingDetails(before))
            } catch (error: ApiError) {
                changed(before)
                failure = error.message
            }
        }
    }

    /** A task as saved, here or by the new-task form. */
    fun changed(task: ClientTask) {
        take(task.id, task)
        TaskNews.changed(task, from = this)
    }

    private fun take(id: String, task: ClientTask?) {
        edits++
        tasks = when {
            task == null || task.archivedAt != null -> tasks.filter { it.id != id }
            tasks.any { it.id == id } -> tasks.map { if (it.id == id) task else it }
            task.parentId == null -> tasks + task
            else -> tasks
        }
    }

    suspend fun archived(): List<ClientTask> = client?.let { api.send(TasksApi.archived(it.id)) }.orEmpty()

    private companion object {
        const val LIMIT = 500
        val MINE_ONLY = booleanPreferencesKey("work.board.mineOnly")
    }
}
