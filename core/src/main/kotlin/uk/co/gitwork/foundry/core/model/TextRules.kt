package uk.co.gitwork.foundry.core.model

import java.math.BigInteger
import java.text.Normalizer

/** Matching and ordering names the way a person reads them. */
internal object TextRules {
    private val marks = Regex("\\p{Mn}+")
    private val runs = Regex("[0-9]+|[^0-9]+")

    /** Without case or accents. */
    private fun fold(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase()

    fun contains(text: String, words: String): Boolean = fold(words) in fold(text)

    /** Alphabetical, with "Phase 2" before "Phase 10". */
    val byName: Comparator<String> = Comparator { a, b ->
        val left = runs.findAll(fold(a)).map { it.value }.toList()
        val right = runs.findAll(fold(b)).map { it.value }.toList()
        left.zip(right).firstNotNullOfOrNull { (x, y) ->
            val order = if (x[0] in '0'..'9' && y[0] in '0'..'9') BigInteger(x).compareTo(BigInteger(y)) else x.compareTo(y)
            order.takeIf { it != 0 }
        } ?: (left.size - right.size).takeIf { it != 0 } ?: a.compareTo(b)
    }
}

/** The first [limit] characters as the server counts them, never half an emoji. */
fun String.cutTo(limit: Int): String =
    if (length <= limit) this else take(if (this[limit - 1].isHighSurrogate()) limit - 1 else limit)
