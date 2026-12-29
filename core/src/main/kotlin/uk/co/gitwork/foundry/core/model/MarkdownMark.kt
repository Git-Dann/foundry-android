package uk.co.gitwork.foundry.core.model

/** The few marks a wiki page uses, put on by a button instead of typed. */
enum class MarkdownMark {
    HEADING, BOLD, BULLETS, NUMBERS;

    data class Marked(val text: String, val selection: IntRange) {
        val start: Int get() = selection.first
        /** After the last selected character; the same as [start] for a cursor. */
        val end: Int get() = selection.last + 1
    }

    /** The text with the mark put on, or taken off when it's already there, and what to select after. */
    fun applied(text: String, start: Int, end: Int): Marked = if (this == BOLD) wrapped(text, start, end) else prefixed(text, start, end)

    private fun wrapped(text: String, start: Int, end: Int): Marked {
        val before = text.substring(0, start)
        val chosen = text.substring(start, end)
        val after = text.substring(end)
        return if (before.endsWith("**") && after.startsWith("**")) joined(before.dropLast(2), chosen, after.drop(2))
        else joined("$before**", chosen, "**$after")
    }

    /** Marks each line the selection touches. */
    private fun prefixed(text: String, start: Int, end: Int): Marked {
        val from = text.lastIndexOf('\n', start - 1) + 1
        val to = text.indexOf('\n', end).let { if (it < 0) text.length else it }
        val lines = text.substring(from, to).split('\n')
        val written = lines.filter { it.isNotEmpty() }
        val marked = written.isNotEmpty() && written.all { markOn(it) == this }
        var number = 0
        val changed = lines.joinToString("\n") { line ->
            if (line.isEmpty() && lines.size > 1) return@joinToString line
            number++
            val bare = line.replaceFirst(any, "")
            when {
                marked -> bare
                this == NUMBERS -> "$number. $bare"
                this == BULLETS -> "- $bare"
                else -> "## $bare"
            }
        }
        val result = joined(text.substring(0, from), changed, text.substring(to))
        // One line: the cursor goes to its end, to carry on typing. Several stay selected.
        return if (lines.size == 1) Marked(result.text, result.end until result.end) else result
    }

    private companion object {
        val any = Regex("^(?:#{1,6}|-|\\*|\\d+\\.) ")
        val heading = Regex("^#{1,6} ")
        val number = Regex("^\\d+\\. ")

        fun markOn(line: String): MarkdownMark? = when {
            line.startsWith("- ") || line.startsWith("* ") -> BULLETS
            heading.containsMatchIn(line) -> HEADING
            number.containsMatchIn(line) -> NUMBERS
            else -> null
        }

        fun joined(before: String, chosen: String, after: String) =
            Marked(before + chosen + after, before.length until before.length + chosen.length)
    }
}
