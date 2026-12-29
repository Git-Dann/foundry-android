package uk.co.gitwork.foundry.core.model

/** Words shared from another app, as a title and the rest of it. */
data class SharedWords(val title: String = "", val details: String = "") {
    val isEmpty: Boolean get() = title.isEmpty() && details.isEmpty()
    /** Both, for something with no notes of its own. */
    val all: String get() = listOf(title, details).filter { it.isNotEmpty() }.joinToString("\n")

    companion object {
        private const val TITLE = 120
        private const val MOST = 10_000

        /** A browser sends a page's name as the subject and its address as the text; most other apps send only text. */
        fun of(subject: String?, text: String?): SharedWords {
            val words = text.orEmpty().trim().take(MOST)
            val name = subject.orEmpty().lines().joinToString(" ").trim()
            if (name.isNotEmpty()) return SharedWords(name.take(TITLE), words.takeIf { it != name }.orEmpty())
            val first = words.lineSequence().firstOrNull().orEmpty().trim()
            // An address, or a paragraph, isn't a title: the person writes one over it.
            if (first.length > TITLE || first.startsWith("http://") || first.startsWith("https://")) return SharedWords("", words)
            return SharedWords(first, words.removePrefix(first).trim())
        }
    }
}
