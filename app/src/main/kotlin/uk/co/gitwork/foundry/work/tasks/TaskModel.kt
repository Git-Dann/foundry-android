package uk.co.gitwork.foundry.work.tasks

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.model.BoardLane
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.TaskAttachment
import uk.co.gitwork.foundry.core.model.TaskBoard
import uk.co.gitwork.foundry.core.model.TaskComment
import uk.co.gitwork.foundry.core.model.TaskDetail
import uk.co.gitwork.foundry.core.model.TaskDraft
import uk.co.gitwork.foundry.core.model.TaskFeedback
import uk.co.gitwork.foundry.core.model.TaskMentions
import uk.co.gitwork.foundry.core.model.TaskPatch
import uk.co.gitwork.foundry.core.model.TaskPerson
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.TaskUserRef
import uk.co.gitwork.foundry.core.model.TasksApi
import uk.co.gitwork.foundry.session.AppModel
import java.time.Instant

/** One client task, with everything said and attached to it. Changes show at once and go back if Foundry refuses. */
class TaskModel(private val app: AppModel, val id: String) : ViewModel() {
    private val api = app.api

    var detail by mutableStateOf<TaskDetail?>(null)
        private set
    /** Said by the client on their own board, and what the team answered there. */
    var feedback by mutableStateOf<List<TaskFeedback>>(emptyList())
        private set
    var choices by mutableStateOf(TaskChoices())
        private set
    var loadFailure by mutableStateOf<ApiError?>(null)
        private set
    /** A change that was refused, for a snackbar. */
    var failure by mutableStateOf<String?>(null)
    /** Archived or deleted from here: the page has nothing more to show. */
    var isGone by mutableStateOf(false)
        private set
    var isUploading by mutableStateOf(false)
        private set

    val task: ClientTask? get() = detail?.task
    val lanes: List<BoardLane> get() = TaskBoard.lanes(choices.columns)
    val laneId: String? get() = task?.let { TaskBoard.laneId(it, choices.columns) }

    /** Counts changes made here, so a refresh that began before one doesn't undo it on screen. */
    private var edits = 0

    init {
        viewModelScope.launch {
            TaskNews.items.collect { news ->
                val task = news.task
                if (news.id != id || news.from === this@TaskModel) return@collect
                if (task == null) isGone = true else show(keepingText(task))
            }
        }
    }

    /** A list's copy of a task leaves out its description, its criteria and what it's blocked on. */
    private fun keepingText(task: ClientTask): ClientTask {
        val known = this.task ?: return task
        return task.copy(
            description = task.description ?: known.description,
            acceptanceCriteria = task.acceptanceCriteria ?: known.acceptanceCriteria,
            blockedReason = task.blockedReason ?: known.blockedReason,
            blockedResponse = task.blockedResponse ?: known.blockedResponse,
        )
    }

    suspend fun load() {
        if (detail == null) detail = api.cached(TasksApi.task(id))
        task?.let { choices = TaskChoices.cached(api, it.client.id) }
        viewModelScope.launch {
            // Refused to some people, and older servers don't have it: the thread just stays away.
            try { feedback = api.send(TasksApi.feedback(id)).feedback } catch (_: ApiError) { }
        }
        val before = edits
        try {
            val fresh = api.send(TasksApi.task(id))
            if (edits == before) detail = fresh
            loadFailure = null
            choices = TaskChoices.load(api, fresh.task.client.id)
        } catch (error: ApiError) {
            if (detail == null) loadFailure = error else failure = error.message
        }
    }

    private fun show(task: ClientTask) {
        edits++
        detail = detail?.copy(task = task)
    }

    /** Shows the server's copy here, and tells the screens behind. */
    fun keep(saved: ClientTask) {
        show(saved)
        TaskNews.changed(saved, from = this)
    }

    /** Shows [next], sends it, and puts back what it was if it's refused. */
    private fun change(next: ClientTask, patch: TaskPatch, done: () -> Unit = {}) {
        val before = task ?: return
        show(next)
        viewModelScope.launch {
            try {
                keep(api.send(TasksApi.update(id, patch)).keepingDetails(before))
                done()
            } catch (error: ApiError) {
                undo(before, error)
            }
        }
    }

    /**
     * As [change], for a form that stays open until it's saved. Null when it was, else what went
     * wrong. It's sent from here, so turning the phone doesn't stop it halfway.
     */
    private suspend fun save(patch: TaskPatch): String? = viewModelScope.async {
        val before = task ?: return@async null
        try {
            keep(api.send(TasksApi.update(id, patch)).keepingDetails(before))
            null
        } catch (error: ApiError) {
            error.message
        }
    }.await()

    private suspend fun undo(before: ClientTask, error: ApiError) {
        show(before)
        failure = error.message
        try { detail = api.send(TasksApi.task(id)) } catch (_: ApiError) { }
    }

    fun move(lane: BoardLane) {
        val before = task ?: return
        if (laneId == lane.id) return
        show(before.copy(status = lane.stage, boardColumnId = lane.columnId))
        viewModelScope.launch {
            try {
                keep(api.send(TasksApi.move(id, lane.stage, before.orderKey, lane.columnId)).keepingCounts(before))
            } catch (error: ApiError) {
                undo(before, error)
            }
        }
    }

    suspend fun block(reason: String): String? = save(TaskPatch(blockedReason = FieldChange(reason)))

    fun unblock() {
        change((task ?: return).copy(blockedReason = null, blockedResponse = null), TaskPatch(blockedReason = FieldChange.clear))
    }

    suspend fun flag(note: String): String? = save(TaskPatch(flag = FieldChange(TaskPatch.Flag(note.ifEmpty { null }))))

    fun unflag() {
        change((task ?: return).copy(flag = null), TaskPatch(flag = FieldChange.clear))
    }

    fun archive() {
        val task = task ?: return
        val archiving = task.archivedAt == null
        change(task.copy(archivedAt = if (archiving) Instant.now().toString() else null), TaskPatch(archived = archiving)) { if (archiving) isGone = true }
    }

    fun delete() {
        viewModelScope.launch {
            try {
                api.send(TasksApi.delete(id))
                TaskNews.removed(id, from = this@TaskModel)
                isGone = true
            } catch (error: ApiError) {
                failure = error.message
            }
        }
    }

    // Subtasks

    /** Swaps a subtask in, and keeps the count on the board's card right. */
    fun keepSubtask(subtask: ClientTask) {
        val now = detail?.subtasks ?: return
        subtasks(if (now.any { it.id == subtask.id }) now.map { if (it.id == subtask.id) subtask else it } else now + subtask)
    }

    private fun subtasks(next: List<ClientTask>) {
        val task = task ?: return
        detail = detail?.copy(subtasks = next)
        keep(task.copy(subtaskCount = next.size, subtaskDoneCount = next.count { it.status == TaskStatus.DONE }))
    }

    fun tick(subtask: ClientTask) {
        val next = subtask.copy(status = if (subtask.status == TaskStatus.DONE) TaskStatus.TODO else TaskStatus.DONE)
        keepSubtask(next)
        viewModelScope.launch {
            try {
                keepSubtask(api.send(TasksApi.update(subtask.id, TaskPatch(status = next.status))))
            } catch (error: ApiError) {
                keepSubtask(subtask)
                failure = error.message
            }
        }
    }

    /** The parent's category and release go with it, and (from the server) its people. False when it wasn't added. */
    suspend fun addSubtask(title: String): Boolean {
        val parent = task ?: return false
        return try {
            keepSubtask(api.send(TasksApi.create(TaskDraft(parent.client.id, title, featureBlockId = parent.featureBlock?.id, releaseId = parent.release?.id, parentId = id))))
            true
        } catch (error: ApiError) {
            failure = error.message
            false
        }
    }

    fun deleteSubtask(subtask: ClientTask) {
        viewModelScope.launch {
            try {
                api.send(TasksApi.delete(subtask.id))
                detail?.let { subtasks(it.subtasks.filter { sub -> sub.id != subtask.id }) }
            } catch (error: ApiError) {
                failure = error.message
            }
        }
    }

    // Pictures

    fun pictureUrl(picture: TaskAttachment, small: Boolean): String? =
        api.absoluteUrl(picturePath(picture) + if (small) "?thumb=1" else "")

    fun picturePath(picture: TaskAttachment): String = "/api/tasks/$id/attachments/${picture.id}"

    fun attach(uri: Uri) {
        isUploading = true
        viewModelScope.launch {
            try {
                val picture = readPicture(app.getApplication(), uri)
                if (picture == null) {
                    failure = "That picture couldn\u2019t be read."
                    return@launch
                }
                val saved = api.send(TasksApi.attach(id, picture, "Photo.jpg"))
                attachments { it + saved }
            } catch (error: ApiError) {
                failure = error.message
            } finally {
                isUploading = false
            }
        }
    }

    fun deletePicture(picture: TaskAttachment) {
        viewModelScope.launch {
            try {
                api.send(TasksApi.deleteAttachment(id, picture.id))
                attachments { now -> now.filter { it.id != picture.id } }
            } catch (error: ApiError) {
                failure = error.message
            }
        }
    }

    private fun attachments(change: (List<TaskAttachment>) -> List<TaskAttachment>) {
        edits++
        detail = detail?.let { it.copy(attachments = change(it.attachments)) }
    }

    // Talking

    /** Who can be mentioned: the people who could be given the task. */
    fun mentionable(text: String): List<TaskUserRef> {
        val task = task ?: return emptyList()
        val typed = TaskMentions.query(text) ?: return emptyList()
        return TaskPerson.assignable(choices.people, task.client.id, task.assignees).filter { it.name.contains(typed, ignoreCase = true) }.take(4)
    }

    /** False when it wasn't sent, so what was typed isn't lost. */
    suspend fun comment(text: String, mentioned: List<TaskUserRef>): Boolean {
        val body = TaskMentions.encode(text.trim(), mentioned)
        if (body.length > 5_000) {
            failure = "Keep a comment under 5,000 characters."
            return false
        }
        return try {
            val saved: TaskComment = api.send(TasksApi.comment(id, body))
            detail?.let { now ->
                detail = now.copy(comments = now.comments + saved)
                keep(now.task.copy(commentCount = now.comments.size + 1))
            }
            true
        } catch (error: ApiError) {
            failure = error.message
            false
        }
    }

    /** A reply the client reads. Null when it was sent, else what went wrong. */
    suspend fun replyToClient(text: String): String? = try {
        feedback = feedback + api.send(TasksApi.replyToClient(id, text.trim())).entry
        null
    } catch (error: ApiError) {
        error.message
    }
}
