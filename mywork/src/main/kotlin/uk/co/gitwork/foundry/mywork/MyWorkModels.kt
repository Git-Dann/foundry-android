package uk.co.gitwork.foundry.mywork

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Required
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// My work: a person's own to-dos and lists. Private to them: no AI ever reads it, on the server or
// on this phone (playbook, section 0).

/** Named as the server spells them; anything unknown reads as To do. */
@Serializable(with = MyWorkStatusSerializer::class)
enum class MyWorkStatus(val label: String) { TODO("To do"), DOING("Doing"), DONE("Done") }

internal object MyWorkStatusSerializer : KSerializer<MyWorkStatus> {
    override val descriptor = PrimitiveSerialDescriptor("MyWorkStatus", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: MyWorkStatus) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): MyWorkStatus {
        val text = decoder.decodeString()
        return MyWorkStatus.entries.firstOrNull { it.name == text } ?: MyWorkStatus.TODO
    }
}

@Serializable
enum class MyWorkRepeat(val label: String) {
    DAILY("Every day"), WEEKDAYS("Every weekday"), WEEKLY("Every week"), MONTHLY("Every month")
}

@Serializable
data class MyWorkItem(
    val id: String,
    val title: String,
    val note: String? = null,
    val listId: String? = null,
    /** "YYYY-MM-DD": the owner's own calendar day, not a timestamp. */
    val dueDate: String? = null,
    /** "HH:MM", 24-hour. Always null when there is no day. */
    val dueTime: String? = null,
    @SerialName("repeat") val repeats: MyWorkRepeat? = null,
    @Required val status: MyWorkStatus = MyWorkStatus.TODO,
    @Required val orderKey: Double = 0.0,
    val completedAt: String? = null,
    /** MANUAL, DESK, SLACK or COMMITMENT, kept as text. */
    @Required val source: String = "MANUAL",
    @Required val createdAt: String = "",
) {
    val isDone: Boolean get() = status == MyWorkStatus.DONE
}

@Serializable
data class MyWorkList(val id: String, val name: String, @Required val orderKey: Double = 0.0)

/** `GET /api/my-work`: open items, items finished in the last 14 days, and every list. */
@Serializable
data class MyWorkSnapshot(val items: List<MyWorkItem>, val lists: List<MyWorkList>)

@Serializable data class MyWorkItemEnvelope(val item: MyWorkItem)
@Serializable data class MyWorkListEnvelope(val list: MyWorkList)
