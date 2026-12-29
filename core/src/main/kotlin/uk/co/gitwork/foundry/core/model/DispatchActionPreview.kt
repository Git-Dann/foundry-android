package uk.co.gitwork.foundry.core.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A proposed Dispatch action, read into the parts a preview shows: the tasks it makes, the fields it
 * changes, the text it posts, and its warnings. The server sends the card as a title and plain lines
 * (`dispatch/assistant/tools.ts`); this reads those lines without any server change, and a line it
 * doesn't recognise is still shown as it came.
 */
data class DispatchActionPreview(
    val style: Style,
    /** A short name for what kind of change this is, e.g. "New task". */
    val kind: String,
    val title: String,
    val items: List<Item>,
    val fields: List<Field>,
    /** Text the action posts, e.g. a comment or a Slack message. */
    val message: String?,
    val warnings: List<Warning>,
    /** The confirm button's words: the action itself, e.g. "Create task". */
    val confirmTitle: String,
    /**
     * Whether the person can review and change this before it happens: new tasks and task updates
     * open a sheet, the rest confirm straight away.
     */
    val isEditable: Boolean,
) {
    enum class Style { CREATE, UPDATE, COMMENT, FLAG, POST, OTHER }

    enum class Warning {
        /** "This can't be undone." */
        IRREVERSIBLE,
        /** "Your client will see this." */
        CLIENT_VISIBLE,
    }

    /**
     * Who a new task goes to. Dispatch can only give a task to the asker or leave it unassigned;
     * whoever it suggests instead is [Item.suggested].
     */
    enum class Assignee { YOU, UNASSIGNED }

    /** A task the action creates: its title, and who it's for and when, where the server said. */
    data class Item(
        val title: String,
        val assignee: Assignee? = null,
        val suggested: String? = null,
        val dueDate: LocalDate? = null,
        /** The due date written for people. */
        val due: String? = null,
        /** How long it should take, as the server wrote it: "2.5h". */
        val estimate: String? = null,
    ) {
        /** Who it's for, in words: "You, Sam suggested". */
        val owner: String? get() {
            val who = when (assignee) {
                Assignee.YOU -> "You"
                Assignee.UNASSIGNED -> "Unassigned"
                null -> return null
            }
            return if (suggested == null) who else "$who, $suggested suggested"
        }
    }

    /** A field the action changes, e.g. "Due date" to "Tue 23 Dec". */
    data class Field(
        val label: String,
        val value: String,
        /** Set when the value is a date. */
        val date: LocalDate? = null,
        /** The key as the server sent it, e.g. `status`, so a view can draw it its own way. */
        val key: String = "",
        /** The value as the server sent it, e.g. `IN_REVIEW` or `2026-12-23`. */
        val raw: String = "",
    ) {
        /** The server sends only the start of anything long. */
        val isCut: Boolean get() = raw.length >= 120
    }

    val isDestructive: Boolean get() = Warning.IRREVERSIBLE in warnings

    companion object {
        fun of(card: DispatchActionCard, today: LocalDate = LocalDate.now(), locale: Locale = Locale.getDefault()): DispatchActionPreview =
            Reader(today, locale).preview(card)

        /** "2026-12-23" as "Wed 23 Dec" (with the year when it isn't this year). Anything else unchanged. */
        internal fun formatDate(text: String, today: LocalDate, locale: Locale): String {
            val day = parseDate(text) ?: return text
            return DateTimeFormatter.ofPattern(if (day.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", locale).format(day)
        }

        /** "2026-12-23" as a day, or null if it isn't one. */
        private fun parseDate(text: String): LocalDate? {
            val parts = text.split("-")
            if (parts.size != 3 || parts[0].length != 4) return null
            val (year, month, day) = parts.map { it.toIntOrNull() ?: return null }
            return runCatching { LocalDate.of(year, month, day) }.getOrNull()
        }

        /** camelCase or snake_case as "Sentence case". */
        private fun humanise(key: String): String = key
            .replace(Regex("(?<=.)(?=\\p{Lu})"), " ").split('_', '-', ' ').filter { it.isNotEmpty() }
            .joinToString(" ") { it.lowercase() }
            .replace(" id", "")
            .replaceFirstChar(Char::uppercase)
    }

    /** Reading the lines. */
    private class Reader(private val today: LocalDate, private val locale: Locale) {
        fun preview(card: DispatchActionCard): DispatchActionPreview {
            val all = card.lines.map { it.trim() }.filter { it.isNotEmpty() }
            val warnings = all.mapNotNull(::warning)
            val lines = all.filter { warning(it) == null }
            fun made(
                style: Style, kind: String, confirmTitle: String,
                items: List<Item> = emptyList(), fields: List<Field> = emptyList(), message: String? = null,
            ) = DispatchActionPreview(
                style, kind, card.title, items, fields, message, warnings, confirmTitle,
                isEditable = card.kind in setOf("create_tasks", "create_subtasks", "update_task"),
            )
            return when (card.kind) {
                "create_tasks" -> {
                    val many = lines.size != 1
                    made(Style.CREATE, if (many) "New tasks" else "New task", if (many) "Create ${lines.size} tasks" else "Create task", items = lines.map(::item))
                }
                "create_subtasks" -> {
                    val many = lines.size != 1
                    made(Style.CREATE, if (many) "New subtasks" else "New subtask", if (many) "Add ${lines.size} subtasks" else "Add subtask", items = lines.map(::item))
                }
                "update_task" -> made(Style.UPDATE, "Change", "Save changes", fields = lines.map { field(withKey(it)) })
                "comment" -> made(Style.COMMENT, "Internal comment", "Post comment", message = lines.joinToString("\n"))
                "flag" -> {
                    val clearing = card.title.startsWith("Clear")
                    made(
                        Style.FLAG, if (clearing) "Clear flag" else "Flag", if (clearing) "Clear flag" else "Flag task",
                        message = lines.joinToString("\n").ifEmpty { null },
                    )
                }
                "slack_post" -> made(Style.POST, "Slack", "Post", message = lines.joinToString("\n"))
                else -> made(Style.OTHER, "Change", if (Warning.IRREVERSIBLE in warnings) "Delete" else "Confirm", fields = lines.map(::field))
            }
        }

        private fun warning(line: String): Warning? = when (line) {
            "This can't be undone.", "This can\u2019t be undone." -> Warning.IRREVERSIBLE
            "Your client will see this." -> Warning.CLIENT_VISIBLE
            else -> null
        }

        /** "Title · you (suggested: Sam) · due 2026-12-23 · 2.5h", read from the end, as a title can have a separator of its own. */
        private fun item(line: String): Item {
            val parts = line.split(" \u00B7 ").toMutableList()
            val estimate = parts.last().takeIf { parts.size > 2 && Regex("\\d+(\\.\\d+)?h").matches(it) }?.also { parts.removeAt(parts.lastIndex) }
            val due = parts.last().takeIf { parts.size > 2 && it.startsWith("due ") }?.removePrefix("due ")?.also { parts.removeAt(parts.lastIndex) }
            // Something the server added that isn't read here: keep it on the title, not lost.
            val who = Regex("(you|unassigned)(?: \\(suggested: (.+)\\))?").matchEntire(parts.last())?.takeIf { parts.size > 1 } ?: return Item(line)
            return Item(
                parts.dropLast(1).joinToString(" \u00B7 "), if (who.groupValues[1] == "you") Assignee.YOU else Assignee.UNASSIGNED,
                who.groupValues[2].ifEmpty { null }, due?.let(::parseDate), due?.let { formatDate(it, today, locale) }, estimate,
            )
        }

        /**
         * The server names a change in words now ("Due", "In Review"). It used to send `dueDate` and
         * `IN_REVIEW`, and chats from then still open, so both read the same from here on.
         */
        private fun withKey(line: String): String {
            val label = line.substringBefore(": ", "")
            val key = names[label] ?: label.takeIf { it == "status" } ?: return line
            val value = line.substringAfter(": ")
            return "$key: ${if (key == "status") status(value) else value}"
        }

        /** "In Review" as "IN_REVIEW". One this app doesn't know is left as it came. */
        private fun status(words: String): String {
            fun plain(text: String) = text.lowercase().filter { it.isLetter() }
            return (TaskStatus.entries.map { it.name } + "UI_DONE").firstOrNull { plain(it) == plain(words) } ?: words
        }

        private val names = mapOf("Status" to "status", "Due" to "dueDate", "Title" to "title", "Description" to "description", "Acceptance criteria" to "acceptanceCriteria")

        /** "dueDate: 2026-12-23" is ("Due date", "Tue 23 Dec"); "Assign it to you" is ("Assignee", "You"). */
        private fun field(line: String): Field {
            if (line == "Assign it to you") return Field("Assignee", "You", key = "assignee")
            val key = line.substringBefore(": ", "")
            if (key.isEmpty() || ' ' in key) return Field("", line)
            val raw = line.substringAfter(": ")
            val shown = if (key == "status") TaskStatus.label(raw) else value(raw)
            return Field(humanise(key), shown, date = parseDate(raw), key = key, raw = raw)
        }

        /** Dates read as dates, and `IN_PROGRESS` reads as "In progress". */
        private fun value(raw: String): String {
            if (parseDate(raw) != null) return formatDate(raw, today, locale)
            return if (raw.length > 1 && raw.all { it.isUpperCase() || it == '_' }) inWords(raw) else raw
        }
    }
}
