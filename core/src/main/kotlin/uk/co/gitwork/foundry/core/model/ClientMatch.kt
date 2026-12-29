package uk.co.gitwork.foundry.core.model

import java.text.Normalizer

/** Which client someone means by a name they said out loud. It never guesses between two. */
sealed interface ClientMatch {
    data class One(val client: ClientSummary) : ClientMatch
    data class Several(val clients: List<ClientSummary>) : ClientMatch
    /** Nothing by that name; [near] sound a little like it. */
    data class None(val near: List<ClientSummary>) : ClientMatch

    companion object {
        fun find(said: String, clients: List<ClientSummary>): ClientMatch {
            val wanted = words(said)
            if (wanted.isEmpty()) return None(emptyList())
            clients.filter { words(it.name) == wanted || words(it.slug) == wanted }.let { if (it.isNotEmpty()) return of(it) }
            // "Harbour" for Harbour Health, and "the Harbour Health project" for the same.
            clients.filter { client -> words(client.name).let { name -> name.containsAll(wanted) || wanted.containsAll(name) } }.let { if (it.isNotEmpty()) return of(it) }
            clients.filter { words(it.name).joinToString("").startsWith(wanted.joinToString("")) }.let { if (it.isNotEmpty()) return of(it) }
            return None(clients.filter { client -> words(client.name).any { name -> wanted.any { it.length > 2 && name.isNear(it) } } }.take(5))
        }

        private fun of(clients: List<ClientSummary>) = clients.singleOrNull()?.let(::One) ?: Several(clients)

        private fun words(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase()
            .replace("&", " and ").replace(apostrophes, "").split(gaps).filter { it.isNotEmpty() }

        private val marks = Regex("\\p{M}+")
        private val apostrophes = Regex("['\u2019]")
        private val gaps = Regex("[^\\p{L}\\p{N}]+")

        /** The same but for a letter or two, which is how a name comes out of speech. */
        private fun String.isNear(other: String): Boolean {
            if (startsWith(other) || other.startsWith(this)) return true
            var row = IntArray(other.length + 1) { it }
            forEachIndexed { i, a ->
                val next = IntArray(other.length + 1)
                next[0] = i + 1
                other.forEachIndexed { j, b -> next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a == b) 0 else 1) }
                row = next
            }
            return row.last() <= if (minOf(length, other.length) > 5) 2 else 1
        }
    }
}
