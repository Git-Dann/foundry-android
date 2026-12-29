package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.ObjectReader
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.WikiDoor
import uk.co.gitwork.foundry.core.api.readOrNull
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.api.upload
import uk.co.gitwork.foundry.core.api.urlPathEncoded

/**
 * The Launchpad (§43): everything Gitwork needs from the client to start and to ship. A kit of
 * modules, each with requirements to tick off, questions to answer and legal drafts
 * (`LaunchpadDTO`).
 */
@Serializable(with = WikiLaunchpad.Reader::class)
data class WikiLaunchpad(
    val enabled: Boolean,
    /** A template has been chosen; without one there's nothing to list. */
    val assigned: Boolean,
    val templateName: String? = null,
    val modules: List<Module> = emptyList(),
    val enabledModules: List<String> = emptyList(),
    val answers: Map<String, WikiAnswer> = emptyMap(),
    val items: List<ItemState> = emptyList(),
    val docs: List<Doc> = emptyList(),
) {
    internal object Reader : ObjectReader<WikiLaunchpad>("WikiLaunchpad", {
        val modules = optional<Structure>("structure")?.modules.orEmpty()
        WikiLaunchpad(
            enabled = optional("enabled") ?: false,
            assigned = optional("assigned") ?: modules.isNotEmpty(),
            templateName = optional("templateName"),
            modules = modules,
            enabledModules = list("enabledModules"),
            answers = (fields["answers"] as? JsonObject).orEmpty()
                .mapNotNull { (id, answer) -> json.readOrNull(WikiAnswer.serializer(), answer)?.let { id to it } }.toMap(),
            items = list("items"),
            docs = list("docs"),
        )
    })

    @Serializable(with = Structure.Reader::class)
    internal data class Structure(val modules: List<Module>) {
        object Reader : ObjectReader<Structure>("LaunchpadStructure", { Structure(list("modules")) })
    }

    @Serializable(with = Module.Reader::class)
    data class Module(
        val id: String,
        val title: String,
        val blurb: String? = null,
        val alwaysOn: Boolean? = null,
        val fields: List<Field> = emptyList(),
    ) {
        internal object Reader : ObjectReader<Module>("LaunchpadModule", {
            Module(required("id"), optional("title") ?: "", optional("blurb"), optional("alwaysOn"), list("fields"))
        })
    }

    @Serializable
    data class Field(
        val id: String,
        /**
         * checklist_item · legal_doc · short_text · long_text · email · phone · url · link ·
         * number · select · multiselect · checkbox · bank_details · static
         */
        val type: String,
        val label: String,
        val helper: String? = null,
        val hint: String? = null,
        val placeholder: String? = null,
        val required: Boolean? = null,
        val options: List<Option>? = null,
        val showIf: ShowIf? = null,
        /** Who it comes from: the client, unless this says otherwise. */
        val ownedByClient: Boolean? = null,
        val docKey: String? = null,
        /** Added for this client alone, so it can be taken away again. */
        val custom: Boolean? = null,
    ) {
        @Serializable
        data class Option(val id: String, val label: String)

        @Serializable
        data class ShowIf(val fieldId: String, @SerialName("equals") val answer: WikiAnswer)

        val isRequirement: Boolean get() = type == "checklist_item"
        val isDoc: Boolean get() = type == "legal_doc" && docKey != null

        /** A question the app can ask. Bank details stay on the web. */
        val isQuestion: Boolean get() = type in questionTypes
    }

    @Serializable
    enum class Status(val title: String) {
        @SerialName("NEEDED") NEEDED("Needed"),
        @SerialName("PROVIDED") PROVIDED("Provided"),
        @SerialName("NA") NOT_NEEDED("Not needed"),
    }

    @Serializable
    data class ItemState(
        val itemId: String,
        val status: Status,
        val link: String? = null,
        val note: String? = null,
        val ownedByClient: Boolean? = null,
        val updatedBy: String? = null,
        val updatedAt: Timestamp? = null,
        val files: List<File>? = null,
    ) {
        companion object {
            /** A requirement nobody has touched is one still needed (`DEFAULT_ITEM_STATUS`). */
            fun untouched(itemId: String) = ItemState(itemId, Status.NEEDED)
        }
    }

    @Serializable
    data class File(val id: String, val filename: String, val size: Long? = null, val uploadedByName: String? = null)

    /** A legal draft: a starting point for the client's own lawyer. */
    @Serializable
    data class Doc(
        val docKey: String,
        val title: String,
        val body: String? = null,
        /** TEMPLATE · EDITED · APPROVED */
        val status: String? = null,
        val approvedAt: Timestamp? = null,
        val updatedAt: Timestamp? = null,
    ) {
        val isApproved: Boolean get() = status == "APPROVED"
    }

    data class ShownModule(val module: Module, val fields: List<Field>)

    /**
     * The modules switched on for this client, with only the fields their answers call for
     * (`visibleFields`). A module with nothing to show is left out.
     */
    val shownModules: List<ShownModule>
        get() {
            val known = modules.flatMap { it.fields }.map { it.id }.toSet()
            return modules.filter { it.alwaysOn == true || it.id in enabledModules }.mapNotNull { module ->
                val fields = module.fields.filter { field ->
                    val rule = field.showIf
                    rule == null || rule.fieldId !in known || answers[rule.fieldId] == rule.answer
                }
                if (fields.isEmpty()) null else ShownModule(module, fields)
            }
        }

    fun state(field: Field): ItemState = state(field.id)
    private fun state(itemId: String) = items.firstOrNull { it.itemId == itemId } ?: ItemState.untouched(itemId)

    data class Progress(val settled: Int, val total: Int)

    /** How many requirements there are, and how many are settled: provided, or not needed. */
    val progress: Progress
        get() {
            val requirements = shownModules.flatMap { it.fields }.filter { it.isRequirement }
            return Progress(requirements.count { state(it).status != Status.NEEDED }, requirements.size)
        }

    fun fromClient(field: Field): Boolean = state(field).ownedByClient ?: field.ownedByClient ?: true

    /**
     * The kit after a change, worked out the way the server will (`applyItemPatch`): a link is
     * evidence, so adding one settles a requirement and taking the only one away reopens it, unless
     * a status is set.
     */
    fun patched(itemId: String, patch: WikiLaunchpadPatch): WikiLaunchpad {
        val before = state(itemId)
        val link = if (patch.link == null) before.link else patch.link.ifEmpty { null }
        val hasEvidence = link != null || !before.files.isNullOrEmpty()
        val next = before.copy(
            note = if (patch.note == null) before.note else patch.note.ifEmpty { null },
            link = link,
            status = when {
                patch.status != null -> patch.status
                patch.link == null -> before.status
                hasEvidence && before.status == Status.NEEDED -> Status.PROVIDED
                !hasEvidence && before.status == Status.PROVIDED -> Status.NEEDED
                else -> before.status
            },
        )
        val at = items.indexOfFirst { it.itemId == itemId }
        return copy(items = if (at < 0) items + next else items.toMutableList().also { it[at] = next })
    }
}

private val questionTypes = setOf("short_text", "long_text", "email", "phone", "url", "link", "number", "select", "multiselect", "checkbox")

/** An answer: text, a number, yes or no, or a list of choices. */
@Serializable(with = WikiAnswerSerializer::class)
sealed interface WikiAnswer {
    data class Text(val value: String) : WikiAnswer
    data class Number(val value: Double) : WikiAnswer
    data class Flag(val value: Boolean) : WikiAnswer
    data class Choices(val values: List<String>) : WikiAnswer

    /** In words, with a choice shown by its label. */
    fun words(options: List<WikiLaunchpad.Field.Option>?): String {
        fun label(id: String) = options?.firstOrNull { it.id == id }?.label ?: id
        return when (this) {
            is Text -> label(value)
            is Number -> decimal(value, 0, 2)
            is Flag -> if (value) "Yes" else "No"
            is Choices -> values.map(::label).let { words ->
                if (words.size < 2) words.joinToString("") else words.dropLast(1).joinToString(", ") + " and " + words.last()
            }
        }
    }

    val isBlank: Boolean
        get() = when (this) {
            is Text -> value.isBlank()
            is Choices -> values.isEmpty()
            is Number, is Flag -> false
        }
}

internal object WikiAnswerSerializer : KSerializer<WikiAnswer> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("uk.co.gitwork.foundry.WikiAnswer")

    override fun deserialize(decoder: Decoder): WikiAnswer {
        val input = decoder as? JsonDecoder ?: throw SerializationException("An answer is only read from JSON")
        val element = input.decodeJsonElement()
        if (element is JsonPrimitive && element !is JsonNull) {
            if (element.isString) return WikiAnswer.Text(element.content)
            element.booleanOrNull?.let { return WikiAnswer.Flag(it) }
            element.doubleOrNull?.let { return WikiAnswer.Number(it) }
        }
        if (element is JsonArray) return WikiAnswer.Choices(input.json.decodeFromJsonElement(ListSerializer(String.serializer()), element))
        throw SerializationException("Not an answer: $element")
    }

    override fun serialize(encoder: Encoder, value: WikiAnswer) {
        val element: JsonElement = when (value) {
            is WikiAnswer.Text -> JsonPrimitive(value.value)
            is WikiAnswer.Number -> JsonPrimitive(value.value)
            is WikiAnswer.Flag -> JsonPrimitive(value.value)
            is WikiAnswer.Choices -> JsonArray(value.values.map(::JsonPrimitive))
        }
        encoder.encodeSerializableValue(JsonElement.serializer(), element)
    }
}

/** `PATCH …/launchpad/items/{id}`. Only what changed is sent; an empty link clears it. */
@Serializable
data class WikiLaunchpadPatch(val status: WikiLaunchpad.Status? = null, val link: String? = null, val note: String? = null)

/** `POST …/launchpad/custom-items`: a requirement for this client alone. */
@Serializable
data class WikiLaunchpadNewItem(val moduleId: String, val label: String, val helper: String? = null, val ownedByClient: Boolean)

/** Every Launchpad write answers with the whole kit. */
@Serializable
data class WikiLaunchpadReply(val launchpad: WikiLaunchpad)

object WikiLaunchpadApi {
    fun patchItem(door: WikiDoor, id: String, patch: WikiLaunchpadPatch): Endpoint<WikiLaunchpadReply> =
        send(HttpMethod.PATCH, path(door, "items/${id.urlPathEncoded}"), patch)

    fun answer(door: WikiDoor, fieldId: String, answer: WikiAnswer): Endpoint<WikiLaunchpadReply> =
        send(HttpMethod.PATCH, door.path(if (door.isClient) "launchpad" else "launchpad/answers"), mapOf("answers" to mapOf(fieldId to answer)))

    fun addItem(door: WikiDoor, item: WikiLaunchpadNewItem): Endpoint<WikiLaunchpadReply> =
        send(HttpMethod.POST, path(door, "custom-items"), item)

    fun deleteItem(door: WikiDoor, id: String): Endpoint<WikiLaunchpadReply> =
        request(HttpMethod.DELETE, path(door, "custom-items/${id.urlPathEncoded}"))

    /** A file for a requirement, up to 10 MB, which settles it. */
    fun uploadFile(door: WikiDoor, itemId: String, data: ByteArray, filename: String, mimeType: String): Endpoint<WikiLaunchpadReply> =
        upload(HttpMethod.POST, path(door, "items/${itemId.urlPathEncoded}/files"), data, field = "file",
            filename = filename.replace("\"", ""), mimeType = mimeType)

    private fun path(door: WikiDoor, rest: String) = door.path("launchpad/$rest")
}
