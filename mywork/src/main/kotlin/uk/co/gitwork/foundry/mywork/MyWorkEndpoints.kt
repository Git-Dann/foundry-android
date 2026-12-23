package uk.co.gitwork.foundry.mywork

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.FieldChange
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.putChange
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import java.time.Instant
import java.time.temporal.ChronoUnit

/** A new item. Day, time and repeat are dropped by the server when there is no day. */
@Serializable
data class MyWorkDraft(
    val title: String,
    val note: String? = null,
    val listId: String? = null,
    val dueDate: String? = null,
    val dueTime: String? = null,
    @SerialName("repeat") val repeats: MyWorkRepeat? = null,
)

/**
 * A change to an item. A field left null is not sent; `FieldChange.clear` clears it. [today] is the
 * device's own day, which the server needs to work out a repeating item's next date.
 */
data class MyWorkPatch(
    val title: String? = null,
    val note: FieldChange<String>? = null,
    val listId: FieldChange<String>? = null,
    val dueDate: FieldChange<String>? = null,
    val dueTime: FieldChange<String>? = null,
    val repeats: FieldChange<MyWorkRepeat>? = null,
    val status: MyWorkStatus? = null,
    val orderKey: Double? = null,
    val today: String? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        title?.let { put("title", it) }
        putChange("note", note, ::JsonPrimitive)
        putChange("listId", listId, ::JsonPrimitive)
        putChange("dueDate", dueDate, ::JsonPrimitive)
        putChange("dueTime", dueTime, ::JsonPrimitive)
        putChange("repeat", repeats) { JsonPrimitive(it.name) }
        status?.let { put("status", it.name) }
        orderKey?.let { put("orderKey", it) }
        today?.let { put("today", it) }
    }

    /** The item with the change made, as the server will make it, to show before it answers. */
    fun applied(item: MyWorkItem, now: Instant = Instant.now()): MyWorkItem {
        val due = if (dueDate != null) dueDate.value else item.dueDate
        return item.copy(
            title = title ?: item.title,
            note = if (note != null) note.value else item.note,
            listId = if (listId != null) listId.value else item.listId,
            dueDate = due,
            // A time or a repeat means nothing without a day: setting one is ignored, and clearing the day clears both.
            dueTime = when {
                dueTime != null && due != null -> dueTime.value
                dueDate != null && due == null -> null
                else -> item.dueTime
            },
            repeats = when {
                repeats != null && due != null -> repeats.value
                dueDate != null && due == null -> null
                else -> item.repeats
            },
            status = status ?: item.status,
            completedAt = when {
                status == null -> item.completedAt
                status != MyWorkStatus.DONE -> null
                item.isDone -> item.completedAt
                else -> now.truncatedTo(ChronoUnit.SECONDS).toString()
            },
            orderKey = orderKey ?: item.orderKey,
        )
    }
}

object MyWorkApi {
    fun snapshot(): Endpoint<MyWorkSnapshot> = get("api/my-work")

    fun createItem(draft: MyWorkDraft): Endpoint<MyWorkItemEnvelope> = send(HttpMethod.POST, "api/my-work/items", draft)
    fun updateItem(id: String, patch: MyWorkPatch): Endpoint<MyWorkItemEnvelope> = send(HttpMethod.PATCH, "api/my-work/items/$id", patch.toJson())
    fun deleteItem(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/my-work/items/$id")

    fun createList(name: String): Endpoint<MyWorkListEnvelope> = send(HttpMethod.POST, "api/my-work/lists", mapOf("name" to name))
    fun renameList(id: String, name: String): Endpoint<MyWorkListEnvelope> = send(HttpMethod.PATCH, "api/my-work/lists/$id", mapOf("name" to name))
    /** The list's items stay, and drop to Unsorted. */
    fun deleteList(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/my-work/lists/$id")
}
