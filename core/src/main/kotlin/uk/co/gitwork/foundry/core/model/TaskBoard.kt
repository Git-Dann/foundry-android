package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import java.time.Instant

/** One of a client's own board columns: a lane inside a status ("QA" inside In review). */
@Serializable
data class BoardColumn(
    val id: String,
    val name: String,
    val stage: TaskStatus,
    /** This column stands in for its status's own lane. */
    val isDefault: Boolean? = null,
)

/** A column as drawn: one of the five statuses, or a custom lane inside one. */
data class BoardLane(
    /** The status's name, or the custom column's id. */
    val id: String,
    val label: String,
    val stage: TaskStatus,
    /** Null for a status's own lane. */
    val columnId: String?,
)

/**
 * The board's rules, from the web's `lib/tasks/board-columns.ts`, so the phone and the web put every
 * card in the same place.
 */
object TaskBoard {
    /** Statuses in order, each followed by its custom lanes; a default column replaces its status's lane. */
    fun lanes(columns: List<BoardColumn>): List<BoardLane> = TaskStatus.entries.flatMap { status ->
        val own = if (defaultColumn(status, columns) == null) listOf(BoardLane(status.name, status.label, status, columnId = null)) else emptyList()
        own + columns.filter { it.stage == status }.map { BoardLane(it.id, it.name, status, columnId = it.id) }
    }

    fun defaultColumn(status: TaskStatus, columns: List<BoardColumn>): BoardColumn? =
        columns.firstOrNull { it.stage == status && it.isDefault == true }

    /** The lane a task sits in. A column that is gone, or belongs to another status, is ignored. */
    fun laneId(task: ClientTask, columns: List<BoardColumn>): String =
        columns.firstOrNull { it.id == task.boardColumnId }?.takeIf { it.stage == task.status }?.id
            ?: defaultColumn(task.status, columns)?.id
            ?: task.status.name

    /** Each lane's tasks in board order, by lane id. */
    fun arrange(tasks: List<ClientTask>, columns: List<BoardColumn>): Map<String, List<ClientTask>> =
        tasks.filter { it.archivedAt == null }.sortedBy { it.orderKey }.groupBy { laneId(it, columns) }

    /**
     * The orderKey for a card dropped between two others (either may be missing), as the web does:
     * the midpoint, or a step past the end.
     */
    fun orderKey(previous: Double?, next: Double?): Double = when {
        previous != null && next != null -> (previous + next) / 2
        previous != null -> previous + 1024
        next != null -> next - 1024
        else -> 1024.0
    }

    /**
     * Where a card lands when dropped in a lane before [beforeId] (null: at the end), worked out from
     * the lane's current cards without the card itself.
     */
    fun placement(taskId: String, laneTasks: List<ClientTask>, beforeId: String?): Double {
        val others = laneTasks.filter { it.id != taskId }
        val index = if (beforeId == null) -1 else others.indexOfFirst { it.id == beforeId }
        if (index < 0) return orderKey(others.lastOrNull()?.orderKey, null)
        return orderKey(others.getOrNull(index - 1)?.orderKey, others[index].orderKey)
    }
}

/** What a board is narrowed to. Everything set must match, as the web's filter bar works. */
data class BoardFilter(
    val text: String = "",
    val personId: String? = null,
    val priority: TaskPriority? = null,
    val releaseId: String? = null,
    val categoryId: String? = null,
    val flagged: Boolean = false,
    val overdue: Boolean = false,
    val stuck: Boolean = false,
) {
    /** Something beyond the search text is set. */
    val isNarrowed: Boolean
        get() = personId != null || priority != null || releaseId != null || categoryId != null || flagged || overdue || stuck

    /** [today] is "YYYY-MM-DD". */
    fun matches(task: ClientTask, today: String, now: Instant = Instant.now()): Boolean {
        val words = text.trim()
        return when {
            words.isNotEmpty() && !TextRules.contains(task.title, words) -> false
            personId != null && task.assignees.none { it.id == personId } -> false
            priority != null && task.priority != priority.name -> false
            releaseId != null && task.release?.id != releaseId -> false
            categoryId != null && task.featureBlock?.id != categoryId -> false
            flagged && task.flag == null -> false
            overdue && (task.status == TaskStatus.DONE || (task.dueDay ?: "9999") >= today) -> false
            stuck && !task.isStuck(now) -> false
            else -> true
        }
    }
}
