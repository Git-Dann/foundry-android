package uk.co.gitwork.foundry.work.tasks

import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.ApiError
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.model.BoardLane
import uk.co.gitwork.foundry.core.model.ClientTask
import uk.co.gitwork.foundry.core.model.DispatchDraftApi
import uk.co.gitwork.foundry.core.model.DispatchDraftField
import uk.co.gitwork.foundry.core.model.DispatchDraftRequest
import uk.co.gitwork.foundry.core.model.TaskBlockRef
import uk.co.gitwork.foundry.core.model.TaskBoard
import uk.co.gitwork.foundry.core.model.TaskClientRef
import uk.co.gitwork.foundry.core.model.TaskDraft
import uk.co.gitwork.foundry.core.model.TaskLabel
import uk.co.gitwork.foundry.core.model.TaskPatch
import uk.co.gitwork.foundry.core.model.TaskPerson
import uk.co.gitwork.foundry.core.model.TaskPriority
import uk.co.gitwork.foundry.core.model.TaskRelease
import uk.co.gitwork.foundry.core.model.TaskStatus
import uk.co.gitwork.foundry.core.model.TaskUserRef
import uk.co.gitwork.foundry.core.model.TasksApi
import uk.co.gitwork.foundry.session.LocalApp
import uk.co.gitwork.foundry.ui.Avatar
import uk.co.gitwork.foundry.ui.AvatarStack
import uk.co.gitwork.foundry.ui.ChoiceRow
import uk.co.gitwork.foundry.ui.ClientPickerSheet
import uk.co.gitwork.foundry.ui.DateRow
import uk.co.gitwork.foundry.share.PictureStrip
import uk.co.gitwork.foundry.ui.Face
import uk.co.gitwork.foundry.ui.FormScreen
import uk.co.gitwork.foundry.ui.FoundrySheet
import uk.co.gitwork.foundry.ui.GroupNote
import uk.co.gitwork.foundry.ui.GroupRow
import uk.co.gitwork.foundry.ui.PageMargin
import uk.co.gitwork.foundry.ui.RowPosition
import uk.co.gitwork.foundry.ui.SectionHeader
import uk.co.gitwork.foundry.ui.TextFieldRow
import java.time.LocalDate

sealed interface TaskFormMode {
    /** With no client, the form asks which. */
    data class New(val client: TaskClientRef?, val laneId: String? = null, val start: Start = Start()) : TaskFormMode
    /** What's already known about a new one. With no [due], it's due today, as the web's new task starts. */
    data class Start(val title: String = "", val details: String = "", val due: LocalDate? = null)
    data class Edit(val task: ClientTask) : TaskFormMode
}

/** What a task form holds, and how it becomes a new task or a change to one. */
@Stable
internal class TaskFormState(mode: TaskFormMode) {
    val editing = (mode as? TaskFormMode.Edit)?.task
    val asksForClient = mode is TaskFormMode.New && mode.client == null
    private val start = (mode as? TaskFormMode.New)?.start ?: TaskFormMode.Start()

    var title by mutableStateOf(editing?.title ?: start.title)
    var details by mutableStateOf(editing?.description ?: start.details)
    var criteria by mutableStateOf(editing?.acceptanceCriteria.orEmpty())
    var client by mutableStateOf(editing?.client ?: (mode as? TaskFormMode.New)?.client)
    var laneId by mutableStateOf((mode as? TaskFormMode.New)?.laneId ?: TaskStatus.BACKLOG.name)
    var assignees by mutableStateOf(editing?.assignees.orEmpty())
    var due by mutableStateOf(if (editing == null) start.due ?: LocalDate.now() else editing.dueOn)
    var priority by mutableStateOf(TaskPriority.entries.firstOrNull { it.name == editing?.priority } ?: TaskPriority.MEDIUM)
    var label by mutableStateOf(TaskLabel.entries.firstOrNull { it.name == editing?.label })
    var releaseId by mutableStateOf(editing?.release?.id)
    var categoryId by mutableStateOf(editing?.featureBlock?.id)
    var estimate by mutableStateOf(editing?.estimateHours?.let(::hours).orEmpty())
    var choices by mutableStateOf(TaskChoices())
    /** Dispatch has something besides the title to write from. */
    var canDraft by mutableStateOf(false)

    val cleanTitle get() = title.trim()
    private val estimateHours: Double? get() = estimate.trim().replace(',', '.').toDoubleOrNull()
    val estimateIsWrong get() = estimate.isNotBlank() && estimateHours?.let { it in 0.0..10_000.0 } != true
    val canSave get() = cleanTitle.isNotEmpty() && cleanTitle.length <= 200 && client != null && !estimateIsWrong
    val edited get() = if (editing != null) patch(editing) != TaskPatch() else cleanTitle != start.title || details != start.details || criteria.isNotEmpty()

    val lanes: List<BoardLane> get() = TaskBoard.lanes(choices.columns)
    val people: List<TaskUserRef> get() = TaskPerson.assignable(choices.people, client?.id.orEmpty(), editing?.assignees ?: assignees)

    /** The task's own release and category stay on offer when the lists didn't load, so opening the form never clears them. */
    val releases: List<TaskRelease>
        get() {
            val own = editing?.release?.takeIf { own -> choices.releases.none { it.id == own.id } } ?: return choices.releases
            return listOf(TaskRelease(own.id, own.number, own.name)) + choices.releases
        }
    val categories: List<TaskBlockRef>
        get() {
            val own = editing?.featureBlock ?: return choices.categories
            return if (choices.categories.any { it.id == own.id }) choices.categories else listOf(own) + choices.categories
        }

    /**
     * The column always is one this client's board really has; another client's release doesn't come
     * along. Until [isFresh], a list with nothing in it may just not have been kept on this phone.
     */
    fun settle(isFresh: Boolean) {
        if (lanes.none { it.id == laneId } && (isFresh || choices.columns.isNotEmpty())) {
            val status = TaskStatus.of(laneId) ?: TaskStatus.BACKLOG
            laneId = TaskBoard.defaultColumn(status, choices.columns)?.id ?: status.name
        }
        if (editing == null) {
            if (choices.releases.none { it.id == releaseId } && (isFresh || choices.releases.isNotEmpty())) releaseId = null
            if (choices.categories.none { it.id == categoryId } && (isFresh || choices.categories.isNotEmpty())) categoryId = null
        }
    }

    private fun clean(text: String): String? = text.trim().ifEmpty { null }

    /** Only what changed, so two people editing different things don't undo each other. */
    private fun patch(task: ClientTask) = TaskPatch(
        title = cleanTitle.takeIf { it != task.title },
        description = change(clean(details), clean(task.description.orEmpty())),
        acceptanceCriteria = change(clean(criteria), clean(task.acceptanceCriteria.orEmpty())),
        priority = priority.takeIf { it.name != (task.priority ?: TaskPriority.MEDIUM.name) },
        label = change(label, TaskLabel.entries.firstOrNull { it.name == task.label }),
        assigneeIds = assignees.map { it.id }.takeIf { it.toSet() != task.assignees.map { person -> person.id }.toSet() },
        featureBlockId = change(categoryId, task.featureBlock?.id),
        releaseId = change(releaseId, task.release?.id),
        dueDate = change(due?.toString(), task.dueDay),
        estimateHours = if (estimateIsWrong) null else change(estimateHours, task.estimateHours),
    )

    private fun <T : Any> change(now: T?, before: T?): FieldChange<T>? = if (now == before) null else FieldChange(now)

    fun request(field: DispatchDraftField): DispatchDraftRequest {
        val written = if (field == DispatchDraftField.DESCRIPTION) details else criteria
        val other = if (field == DispatchDraftField.DESCRIPTION) criteria else details
        return if (editing != null) DispatchDraftRequest.saved(field, editing.id, written)
        else DispatchDraftRequest.new(field, client?.id.orEmpty(), cleanTitle, written, other)
    }

    suspend fun save(api: ApiClient): ClientTask {
        if (editing != null) {
            val patch = patch(editing)
            return if (patch == TaskPatch()) editing else api.send(TasksApi.update(editing.id, patch)).keepingDetails(editing)
        }
        val lane = lanes.firstOrNull { it.id == laneId }
        val status = lane?.stage ?: TaskStatus.BACKLOG
        val made = api.send(TasksApi.create(TaskDraft(
            client!!.id, cleanTitle, clean(details), clean(criteria), status, priority, label, assignees.map { it.id },
            categoryId, releaseId, dueDate = due?.toString(), estimateHours = estimateHours,
        )))
        // A task is made in its status; its custom column is a move. If only that fails the task is
        // there, in the status's own column, so it isn't reported as a failure and made twice.
        val column = lane?.columnId ?: return made
        return try { api.send(TasksApi.move(made.id, status, made.orderKey, column)) } catch (_: ApiError) { made }
    }

    /** What was typed and chosen: what the form was opened on comes from its mode, and the lists load again. */
    @Serializable
    private data class Filled(
        val title: String, val details: String, val criteria: String, val client: TaskClientRef?, val laneId: String, val assignees: List<TaskUserRef>,
        val due: String?, val priority: TaskPriority, val label: TaskLabel?, val releaseId: String?, val categoryId: String?, val estimate: String,
    )

    companion object {
        fun saver(mode: TaskFormMode) = Saver<TaskFormState, String>(
            save = {
                FoundryJson.encodeToString(Filled(
                    it.title, it.details, it.criteria, it.client, it.laneId, it.assignees, it.due?.toString(), it.priority, it.label, it.releaseId, it.categoryId, it.estimate,
                ))
            },
            restore = { text ->
                runCatching { FoundryJson.decodeFromString<Filled>(text) }.getOrNull()?.let { filled ->
                    TaskFormState(mode).apply {
                        title = filled.title
                        details = filled.details
                        criteria = filled.criteria
                        client = filled.client
                        laneId = filled.laneId
                        assignees = filled.assignees
                        due = filled.due?.let(LocalDate::parse)
                        priority = filled.priority
                        label = filled.label
                        releaseId = filled.releaseId
                        categoryId = filled.categoryId
                        estimate = filled.estimate
                    }
                }
            },
        )
    }
}

/** 4, 2.5: no ".0" on a whole number of hours. */
internal fun hours(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

/** A client task's fields, to add one or change one. It stays open if Foundry refuses, so nothing typed is lost. */
@Composable
fun TaskForm(mode: TaskFormMode, onDismiss: () -> Unit, onSaved: (ClientTask) -> Unit) = TaskForm(mode, onDismiss, emptyList()) { task, _ -> onSaved(task) }

/** The same, with [pictures] (JPEGs) to go on the new task. [onSaved] is told how many of them didn't. */
@Composable
fun TaskForm(mode: TaskFormMode, onDismiss: () -> Unit, pictures: List<ByteArray>, onSaved: (ClientTask, lost: Int) -> Unit) {
    val app = LocalApp.current
    val api = app.api
    val state = rememberSaveable(mode, saver = TaskFormState.saver(mode)) { TaskFormState(mode) }
    var drafting by remember { mutableStateOf<DispatchDraftField?>(null) }
    var choosingClient by remember { mutableStateOf(false) }
    var choosingPeople by remember { mutableStateOf(false) }
    val titleFocus = remember { FocusRequester() }
    val clientId = state.client?.id

    LaunchedEffect(clientId) {
        if (clientId == null) return@LaunchedEffect
        state.choices = TaskChoices.cached(api, clientId)
        state.settle(isFresh = false)
        state.choices = TaskChoices.load(api, clientId)
        state.settle(isFresh = true)
    }
    LaunchedEffect(clientId) {
        state.canDraft = false
        if (clientId == null || app.me?.canUseDispatch != true) return@LaunchedEffect
        val ask = state.editing?.let { DispatchDraftApi.readinessForTask(it.id) } ?: DispatchDraftApi.readinessForClient(clientId)
        state.canDraft = try { api.send(ask).ready } catch (_: ApiError) { false }
    }
    LaunchedEffect(Unit) { if (state.editing == null) titleFocus.requestFocus() }

    val offersDraft = state.canDraft && clientId != null && (state.editing != null || state.cleanTitle.length >= 3)
    FormScreen(
        title = if (state.editing == null) "New task" else "Edit task", saveLabel = if (state.editing == null) "Add" else "Save",
        onDismiss = onDismiss, edited = state.edited, canSave = state.canSave,
        onSave = {
            try {
                val task = state.save(api)
                // The task is there by now, so a picture that fails is told, never tried by saving again.
                var lost = 0
                pictures.forEachIndexed { index, picture -> try { api.send(TasksApi.attach(task.id, picture, "Picture ${index + 1}.jpg")) } catch (_: ApiError) { lost++ } }
                onSaved(task, lost)
                null
            } catch (error: ApiError) { error.message }
        },
    ) {
        TextFieldRow(
            "Title", state.title, { state.title = it }, Modifier.focusRequester(titleFocus), singleLine = false,
            isError = state.cleanTitle.length > 200, supporting = if (state.cleanTitle.length > 200) "Keep the title under 200 characters." else null,
        )
        TextFieldRow("Description", state.details, { state.details = it }, singleLine = false, minLines = 3)
        PictureStrip(pictures, inset = PageMargin)
        if (offersDraft) DispatchDraftButton(state.details, Modifier.padding(horizontal = 8.dp)) { drafting = DispatchDraftField.DESCRIPTION }
        if (state.asksForClient) {
            Column(Modifier.padding(top = 12.dp)) {
                GroupRow("Client", position = RowPosition.Only, supporting = state.client?.name ?: "Choose") { choosingClient = true }
            }
        }
        if (clientId != null) {
            Column(Modifier.padding(top = 12.dp)) {
                val isNew = state.editing == null
                val count = if (isNew) 4 else 3
                if (isNew) ChoiceRow("Column", state.laneId, state.lanes.map { it.id }, { id -> state.lanes.firstOrNull { it.id == id }?.label.orEmpty() }, RowPosition(0, count)) { state.laneId = it }
                GroupRow(
                    "Assigned", position = RowPosition(count - 3, count), supporting = state.assignees.joinToString { it.name }.ifEmpty { "No one" },
                    trailing = { AvatarStack(state.assignees.map { Face(it.name, api.absoluteUrl(it.avatarUrl)) }) },
                ) { choosingPeople = true }
                DateRow("Due date", state.due, RowPosition(count - 2, count), "No date", onClear = { state.due = null }) { state.due = it }
                ChoiceRow("Priority", state.priority, TaskPriority.entries, { it.label }, RowPosition(count - 1, count)) { state.priority = it }
            }
            if ((state.editing?.subtaskCount ?: 0) > 0) GroupNote("Its subtasks go to the same people.")
            Column(Modifier.padding(top = 16.dp)) {
                val releases = state.releases
                val categories = state.categories
                val count = 1 + (if (releases.isEmpty()) 0 else 1) + (if (categories.isEmpty()) 0 else 1)
                var row = 0
                if (releases.isNotEmpty()) {
                    ChoiceRow("Release", state.releaseId, listOf<String?>(null) + releases.map { it.id }, { id -> releases.firstOrNull { it.id == id }?.title ?: "None" }, RowPosition(row++, count)) { state.releaseId = it }
                }
                if (categories.isNotEmpty()) {
                    ChoiceRow("Category", state.categoryId, listOf<String?>(null) + categories.map { it.id }, { id -> categories.firstOrNull { it.id == id }?.name ?: "Not on the plan" }, RowPosition(row++, count)) { state.categoryId = it }
                }
                ChoiceRow("Label", state.label, listOf<TaskLabel?>(null) + TaskLabel.entries, { it?.label ?: "None" }, RowPosition(row, count)) { state.label = it }
            }
            Column(Modifier.padding(top = 12.dp)) {
                TextFieldRow(
                    "Estimate in hours", state.estimate, { state.estimate = it }, isError = state.estimateIsWrong,
                    supporting = if (state.estimateIsWrong) "A number of hours, up to 10,000." else null, keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
            SectionHeader("Acceptance criteria")
            TextFieldRow("What does done look like?", state.criteria, { state.criteria = it }, singleLine = false, minLines = 3)
            if (offersDraft) DispatchDraftButton(state.criteria, Modifier.padding(horizontal = 8.dp)) { drafting = DispatchDraftField.ACCEPTANCE_CRITERIA }
        }
    }
    drafting?.let { field ->
        val request = remember(field) { state.request(field) }
        DispatchDraftSheet(request, { drafting = null }) { if (field == DispatchDraftField.DESCRIPTION) state.details = it else state.criteria = it }
    }
    if (choosingClient) {
        ClientPickerSheet("Client", state.client?.slug, { choosingClient = false }) { state.client = TaskClientRef(it.id, it.name, it.slug) }
    }
    if (choosingPeople) PeoplePicker(state.people, state.assignees, { choosingPeople = false }) { state.assignees = it }
}

/** Who's on a task: a tick beside each face. */
@Composable
fun PeoplePicker(people: List<TaskUserRef>, chosen: List<TaskUserRef>, onDismiss: () -> Unit, onChange: (List<TaskUserRef>) -> Unit) = FoundrySheet(onDismiss, "Assigned") {
    val api = LocalApp.current.api
    var text by remember { mutableStateOf("") }
    val shown = people.filter { it.name.contains(text.trim(), ignoreCase = true) }
    if (people.isEmpty()) {
        GroupNote("There\u2019s no one to assign. The team couldn\u2019t be loaded, or no one is on this client yet.")
        return@FoundrySheet
    }
    if (people.size > 7) TextFieldRow("Search people", text, { text = it }, Modifier.padding(bottom = 8.dp))
    shown.forEachIndexed { index, person ->
        val isOn = chosen.any { it.id == person.id }
        GroupRow(
            person.name, Modifier.semantics { toggleableState = ToggleableState(isOn); role = Role.Checkbox }, RowPosition(index, shown.size), leading = { Avatar(person.name, api.absoluteUrl(person.avatarUrl)) },
            trailing = { Checkbox(isOn, null) },
        ) { onChange(if (isOn) chosen.filter { it.id != person.id } else chosen + person) }
    }
    if (shown.isEmpty()) GroupNote("No one by that name.")
}
