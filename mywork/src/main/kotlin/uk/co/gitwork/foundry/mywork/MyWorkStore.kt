package uk.co.gitwork.foundry.mywork

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.TaskDraft
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.TaskUserRef
import uk.co.gitwork.foundry.core.model.TasksApi
import uk.co.gitwork.foundry.core.model.cutTo
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Everything a My work screen draws. */
data class MyWorkState(
    val items: List<MyWorkItem> = emptyList(),
    val lists: List<MyWorkList> = emptyList(),
    val tasks: List<ClientTask> = emptyList(),
    val phase: Phase = Phase.Loading,
    /** The last refused change, for a snackbar. */
    val failure: String? = null,
    /** Why the client tasks couldn't be read, when the to-dos could: they show without them. */
    val tasksFailure: String? = null,
) {
    sealed interface Phase {
        data object Loading : Phase
        data object Loaded : Phase
        data class Failed(val message: String) : Phase
    }

    fun rows(place: MyWorkPlace, today: String = CalendarDay.today()): MyWorkPlaceRows =
        MyWorkRules.rows(place, items, tasks, today, includeTasks = place.includesTasks)

    fun count(place: MyWorkPlace, today: String = CalendarDay.today()): Int = MyWorkRules.count(place, items, tasks, today)

    fun item(id: String): MyWorkItem? = items.firstOrNull { it.id == id }
    fun list(id: String?): MyWorkList? = lists.firstOrNull { it.id == id }

    /** Open assigned client tasks, for the Assigned page. */
    val openTasks: List<ClientTask> get() = tasks.filter { it.status != TaskStatus.DONE && it.archivedAt == null }
}

/**
 * The person's My work, and the client tasks assigned to them.
 *
 * Every change shows at once and is then sent; if the server refuses, the change is undone and
 * [MyWorkState.failure] says why. With no API (sample data) changes stay on the device.
 *
 * Requests run in [scope], so leaving a screen halfway never loses a change or its undoing. The scope
 * should last as long as the sign-in, on the main dispatcher.
 */
class MyWorkStore(
    private val api: ApiClient?,
    private val scope: CoroutineScope,
    items: List<MyWorkItem> = emptyList(),
    lists: List<MyWorkList> = emptyList(),
    tasks: List<ClientTask> = emptyList(),
    /**
     * False for a guest: My work is for the business's own people, and the server refuses it. They
     * still have the client tasks they're on.
     */
    val isPersonal: Boolean = true,
) {
    private val current = MutableStateFlow(
        MyWorkState(items, lists.sortedBy { it.orderKey }, tasks, if (api == null) MyWorkState.Phase.Loaded else MyWorkState.Phase.Loading),
    )
    val state: StateFlow<MyWorkState> = current.asStateFlow()

    /**
     * Items still being saved. A new one shows at once with an id of this phone's own; anything done
     * to it before the server answers waits for the real id.
     */
    private val saving = ConcurrentHashMap<String, Deferred<Result<MyWorkItem>>>()

    /** Changes made here, those still on their way to the server, and whether a refresh is waiting for them. */
    private var edits = 0
    private var sending = 0
    private var owesRefresh = false

    private val today: String get() = CalendarDay.today()

    /** The refusal has been shown. */
    fun clearFailure() = current.update { it.copy(failure = null) }

    // Reading

    suspend fun load() {
        val api = api ?: return
        // Last time's to-dos first (kept on this phone only, erased on sign-out), then refresh.
        if (isPersonal && isEmpty && current.value.phase != MyWorkState.Phase.Loaded) {
            api.cached(MyWorkApi.snapshot())?.let { kept ->
                val tasks = api.cached(assignedTasks)
                current.update { it.copy(tasks = tasks ?: it.tasks).showing(kept) }
            }
        }
        if (current.value.phase is MyWorkState.Phase.Failed) current.update { it.copy(phase = MyWorkState.Phase.Loading) }
        owesRefresh = false
        coroutineScope {
            // Neither waits for the other: a slow list of client tasks mustn't hold up the to-dos.
            launch { loadTasks(api) }
            if (isPersonal) loadMine(api)
        }
    }

    private suspend fun loadMine(api: ApiClient) {
        try {
            val mine = fresh(MyWorkApi.snapshot(), api) ?: return
            current.update { it.showing(mine) }
        } catch (error: ApiError) {
            loadFailed(error)
        }
    }

    private suspend fun loadTasks(api: ApiClient) {
        try {
            val tasks = fresh(assignedTasks, api) ?: return
            current.update { it.copy(tasks = tasks, tasksFailure = null, phase = if (isPersonal) it.phase else MyWorkState.Phase.Loaded) }
        } catch (error: ApiError) {
            if (isPersonal) current.update { it.copy(tasksFailure = error.message) } else loadFailed(error)
        }
    }

    /**
     * The server's answer, or null if a change is still being sent: showing it would untick what was
     * just ticked. It's asked for again once the change has gone, or now if it already has.
     */
    private suspend fun <T> fresh(request: Endpoint<T>, api: ApiClient): T? {
        while (true) {
            val before = edits
            val answer = api.send(request)
            if (sending > 0) {
                owesRefresh = true
                return null
            }
            if (edits == before) return answer
        }
    }

    /** Sends a change. What's asked for while it's on its way is out of date by the time it lands. */
    private suspend fun <T> sending(send: suspend () -> T): T {
        edits++
        sending++
        try {
            return send()
        } finally {
            edits++
            sending--
            if (sending == 0 && owesRefresh) scope.launch { load() }
        }
    }

    private val isEmpty: Boolean get() = current.value.run { items.isEmpty() && lists.isEmpty() }

    private fun MyWorkState.showing(snapshot: MyWorkSnapshot) =
        copy(items = snapshot.items, lists = snapshot.lists.sortedBy { it.orderKey }, phase = MyWorkState.Phase.Loaded)

    private fun loadFailed(error: ApiError) = current.update {
        if (it.phase == MyWorkState.Phase.Loaded) it.copy(failure = error.message) else it.copy(phase = MyWorkState.Phase.Failed(error.message))
    }

    // Changing items

    /**
     * Adds what was typed in a place's quick add. The line is parsed on the device; the place fills
     * in what the line didn't say (a list's items go in that list, Today's are for today).
     */
    suspend fun quickAdd(text: String, place: MyWorkPlace): MyWorkItem? {
        if (text.isBlank()) return null
        val parsed = QuickAdd.parse(text.trim(), today, current.value.lists)
        val dueDate = parsed.dueDate ?: when (place) {
            MyWorkPlace.Today -> today
            MyWorkPlace.Upcoming -> CalendarDay.adding(1, today)
            else -> null
        }
        val listId = parsed.listId ?: (place as? MyWorkPlace.InList)?.id
        return add(MyWorkDraft(parsed.title, listId = listId, dueDate = dueDate, dueTime = parsed.dueTime))
    }

    /** The saved item, or null when the server refused it and [MyWorkState.failure] says why. */
    suspend fun add(draft: MyWorkDraft): MyWorkItem? = made(draft).getOrElse { refused(it); null }

    /** Adds a to-do from a form, which stays open and says so when it's refused. Null when it was saved, else what went wrong. */
    suspend fun create(draft: MyWorkDraft): String? = made(draft).problem

    private suspend fun made(draft: MyWorkDraft): Result<MyWorkItem> {
        val now = Instant.now()
        val local = MyWorkItem(
            id = localId(), title = draft.title, note = draft.note, listId = draft.listId, dueDate = draft.dueDate,
            dueTime = draft.dueTime.takeIf { draft.dueDate != null }, repeats = draft.repeats.takeIf { draft.dueDate != null },
            orderKey = now.toEpochMilli().toDouble(), createdAt = now.toString(),
        )
        current.update { it.copy(items = it.items + local) }
        val api = api ?: return Result.success(local)
        val creation = scope.async {
            sending {
                try {
                    val saved = api.send(MyWorkApi.createItem(draft)).item
                    current.update { it.replacing(local.id, saved) }
                    Result.success(saved)
                } catch (error: ApiError) {
                    current.update { it.without(local.id) }
                    Result.failure(error)
                }
            }
        }
        saving[local.id] = creation
        return creation.await()
    }

    /**
     * The item as the server knows it. A row or sheet opened on one that was only just added still
     * holds this phone's own id for it.
     */
    private suspend fun saved(item: MyWorkItem): Result<MyWorkItem> {
        val creation = saving[item.id] ?: return Result.success(item)
        return creation.await().map { current.value.item(it.id) ?: it }
    }

    /** Changes a to-do; a refusal puts it back and [MyWorkState.failure] says why. */
    suspend fun update(item: MyWorkItem, patch: MyWorkPatch) {
        changed(item, patch).onFailure(::refused)
    }

    /** Changes a to-do from a form, as [create]. */
    suspend fun save(item: MyWorkItem, patch: MyWorkPatch): String? = changed(item, patch).problem

    private suspend fun changed(item: MyWorkItem, patch: MyWorkPatch): Result<Unit> = toTheEnd {
        val id = saved(item).getOrElse { return@toTheEnd Result.failure(it) }.id
        val before = current.value.item(id) ?: return@toTheEnd Result.success(Unit)
        current.update { it.replacing(id, patch.applied(before)) }
        val ticksOffARepeat = patch.status == MyWorkStatus.DONE && before.repeats != null && before.dueDate != null
        if (api == null) {
            if (ticksOffARepeat && !before.isDone) repeatOnThisPhone(before)
            return@toTheEnd Result.success(Unit)
        }
        sending {
            try {
                val saved = api.send(MyWorkApi.updateItem(id, patch.copy(today = today))).item
                current.update { it.replacing(id, saved) }
                // Ticking off a repeating item makes the next one on the server: fetch it.
                if (ticksOffARepeat) owesRefresh = true
                Result.success(Unit)
            } catch (error: ApiError) {
                current.update { it.replacing(id, before) }
                Result.failure(error)
            }
        }
    }

    /** The sample does what the server does: the next one goes on the list. */
    private fun repeatOnThisPhone(before: MyWorkItem) {
        val next = before.copy(
            id = localId(), dueDate = MyWorkRepeatRule.nextOccurrence(before.dueDate ?: return, before.repeats ?: return, today),
            status = MyWorkStatus.TODO, completedAt = null, source = "MANUAL", createdAt = "",
        )
        current.update { state ->
            state.copy(items = state.items.map { if (it.id == before.id) it.copy(repeats = null) else it } + next)
        }
    }

    suspend fun toggle(item: MyWorkItem): Unit =
        update(item, MyWorkPatch(status = if (item.isDone) MyWorkStatus.TODO else MyWorkStatus.DONE))

    suspend fun delete(item: MyWorkItem) {
        removed(item).onFailure(::refused)
    }

    private suspend fun removed(item: MyWorkItem): Result<Unit> = toTheEnd {
        val id = saved(item).getOrElse { return@toTheEnd Result.failure(it) }.id
        val index = current.value.items.indexOfFirst { it.id == id }
        if (index < 0) return@toTheEnd Result.success(Unit)
        val removed = current.value.items[index]
        current.update { it.without(id) }
        if (api == null) return@toTheEnd Result.success(Unit)
        sending {
            try {
                api.send(MyWorkApi.deleteItem(id))
                Result.success(Unit)
            } catch (error: ApiError) {
                current.update { state ->
                    val at = index.coerceAtMost(state.items.size)
                    if (state.item(id) == null) state.copy(items = state.items.take(at) + removed + state.items.drop(at)) else state
                }
                Result.failure(error)
            }
        }
    }

    /** Moves an item to another status column (the Board view) at a place in it. */
    suspend fun move(item: MyWorkItem, status: MyWorkStatus, orderKey: Double): Unit =
        update(item, MyWorkPatch(status = status.takeIf { it != item.status }, orderKey = orderKey))

    // Lists

    /** The list as saved, or what went wrong, which the form that asked says. [name] isn't blank. */
    suspend fun createList(name: String): Result<MyWorkList> = toTheEnd {
        val trimmed = name.trim().cutTo(60)
        val local = MyWorkList(localId(), trimmed, orderKey = (current.value.lists.lastOrNull()?.orderKey ?: 0.0) + 1)
        current.update { it.copy(lists = it.lists + local) }
        if (api == null) return@toTheEnd Result.success(local)
        sending {
            try {
                val saved = api.send(MyWorkApi.createList(trimmed)).list
                current.update { it.replacing(local.id, saved) }
                Result.success(saved)
            } catch (error: ApiError) {
                current.update { state -> state.copy(lists = state.lists.filter { it.id != local.id }) }
                Result.failure(error)
            }
        }
    }

    /** Null when it was renamed, else what went wrong. */
    suspend fun renameList(list: MyWorkList, name: String): String? = toTheEnd {
        val trimmed = name.trim().cutTo(60)
        val before = current.value.list(list.id)
        if (trimmed.isEmpty() || before == null) return@toTheEnd null
        current.update { it.replacing(list.id, before.copy(name = trimmed)) }
        if (api == null) return@toTheEnd null
        sending {
            try {
                api.send(MyWorkApi.renameList(list.id, trimmed))
                null
            } catch (error: ApiError) {
                current.update { it.replacing(list.id, before) }
                error.message
            }
        }
    }

    /** Deletes a list; its items drop to Unsorted, as on the server. */
    suspend fun deleteList(list: MyWorkList): Unit = toTheEnd {
        val before = current.value
        current.update { state ->
            state.copy(
                lists = state.lists.filter { it.id != list.id },
                items = state.items.map { if (it.listId == list.id) it.copy(listId = null) else it },
            )
        }
        if (api == null) return@toTheEnd
        sending {
            try {
                api.send(MyWorkApi.deleteList(list.id))
            } catch (error: ApiError) {
                current.update { it.copy(lists = before.lists, items = before.items, failure = error.message) }
            }
        }
    }

    // Assigned client tasks

    /** Moves one of the person's client tasks to a status, keeping its place in the order. */
    suspend fun setStatus(task: ClientTask, status: TaskStatus): Unit = toTheEnd {
        val before = current.value.tasks.firstOrNull { it.id == task.id } ?: return@toTheEnd
        current.update { it.replacing(before.copy(status = status, boardColumnId = null)) }
        if (api == null) return@toTheEnd
        sending {
            try {
                val saved = api.send(TasksApi.move(task.id, status, before.orderKey, boardColumnId = null)).keepingCounts(before)
                current.update { it.replacing(saved) }
            } catch (error: ApiError) {
                current.update { it.replacing(before).copy(failure = error.message) }
            }
        }
    }

    /**
     * A client task changed elsewhere (its sheet, its board): shown here if it's still this person's,
     * dropped if they were taken off it or it was archived.
     */
    fun taskChanged(task: ClientTask, me: String?) {
        edits++
        val isMine = task.archivedAt == null && task.parentId == null && task.assignees.any { it.id == me }
        current.update { state ->
            when {
                !isMine -> state.copy(tasks = state.tasks.filter { it.id != task.id })
                state.tasks.any { it.id == task.id } -> state.replacing(task)
                else -> state.copy(tasks = state.tasks + task)
            }
        }
    }

    fun taskRemoved(id: String) {
        edits++
        current.update { state -> state.copy(tasks = state.tasks.filter { it.id != id }) }
    }

    /**
     * A to-do that turned out to be client work: it goes on that client's board, assigned to the
     * person, with its note as the description, and only then leaves their list, so it is never in
     * neither place. [item] carries the words as they read now, saved or not. Returns what went
     * wrong, or null.
     */
    suspend fun makeClientTask(item: MyWorkItem, client: TaskClientRef, me: TaskUserRef): String? = toTheEnd {
        // Added a moment ago: the server's id for it, with the words as they read here.
        val mine = saved(item).getOrElse { return@toTheEnd it.message }.copy(title = item.title, note = item.note, dueDate = item.dueDate)
        if (api == null) {
            val made = ClientTask(
                localId(), client, mine.title, TaskStatus.BACKLOG, assignees = listOf(me), description = mine.note, priority = "MEDIUM", dueDate = mine.dueDate,
            )
            current.update { it.without(mine.id).copy(tasks = it.tasks + made) }
            return@toTheEnd null
        }
        try {
            taskChanged(api.send(TasksApi.create(clientTaskDraft(mine, client.id, me.id))), me.id)
        } catch (error: ApiError) {
            return@toTheEnd error.message
        }
        removed(mine).problem?.let { "It\u2019s on ${client.name}\u2019s board now, but it couldn\u2019t be taken off your list, so delete it there. $it" }
    }

    // Helpers

    private val Result<*>.problem: String? get() = exceptionOrNull()?.message

    private fun refused(error: Throwable) = current.update { it.copy(failure = error.message) }

    /** Runs in the store's own scope, so a screen that closes can't stop it halfway. */
    private suspend fun <T> toTheEnd(work: suspend () -> T): T = scope.async { work() }.await()

    private fun localId() = "local-${UUID.randomUUID()}"

    private fun MyWorkState.replacing(id: String, item: MyWorkItem) = copy(items = items.map { if (it.id == id) item else it })
    private fun MyWorkState.replacing(id: String, list: MyWorkList) = copy(lists = lists.map { if (it.id == id) list else it })
    private fun MyWorkState.replacing(task: ClientTask) = copy(tasks = tasks.map { if (it.id == task.id) task else it })
    private fun MyWorkState.without(id: String) = copy(items = items.filter { it.id != id })

    companion object {
        /**
         * Every client task the person is on. The server counts recently finished ones too, so a
         * lower limit would leave out open tasks for anyone with a busy quarter.
         */
        private val assignedTasks = TasksApi.tasks(assigneeId = "me", limit = 500)

        /**
         * The server's limits are shorter for a task (200 characters, 10,000) than for a to-do. A
         * title that doesn't fit is kept whole at the top of the description.
         */
        internal fun clientTaskDraft(item: MyWorkItem, clientId: String, me: String): TaskDraft {
            val fits = item.title.length <= 200
            val note = listOfNotNull(item.title.takeIf { !fits }, item.note).joinToString("\n\n")
            return TaskDraft(
                clientId, if (fits) item.title else item.title.cutTo(190) + "\u2026",
                description = note.ifEmpty { null }?.cutTo(10_000), assigneeIds = listOf(me), dueDate = item.dueDate,
            )
        }
    }
}
