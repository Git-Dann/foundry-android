package uk.co.gitwork.foundry.core.text

import java.text.Normalizer

/** Lower case with the accents off, so "Zoë" is found by "zoe". */
internal fun String.folded(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

/** Whether [words] appear in this text, whatever their case or accents. */
internal fun String.looselyContains(words: String): Boolean = folded().contains(words.folded())

/** By name, whatever the case. */
internal val CaselessOrder: Comparator<String> = compareBy<String> { it.folded() }.thenBy { it.lowercase() }

/** By name as a file list sorts it: whatever the case, and "Step 2" before "Step 10". */
internal val NaturalOrder: Comparator<String> = Comparator { a, b ->
    val left = parts(a)
    val right = parts(b)
    left.zip(right).firstNotNullOfOrNull { (x, y) -> comparePart(x, y).takeIf { it != 0 } }
        ?: (left.size - right.size).takeIf { it != 0 } ?: CaselessOrder.compare(a, b)
}

private fun parts(text: String): List<String> = Regex("[0-9]+|[^0-9]+").findAll(text.folded()).map { it.value }.toList()

private fun comparePart(a: String, b: String): Int {
    if (a[0] !in '0'..'9' || b[0] !in '0'..'9') return a.compareTo(b)
    val x = a.trimStart('0')
    val y = b.trimStart('0')
    return if (x.length != y.length) x.length - y.length else x.compareTo(y)
}
