package uk.co.gitwork.foundry.core.recorder

import kotlin.math.sqrt

/** Links the same voice across blocks by comparing voice prints. Pure, unit-tested. */
class Voices(private val sameVoice: Float = 0.5f) {
    private class Known(var print: FloatArray, var seen: Int)
    private val known = ArrayList<Known>()

    fun idFor(print: FloatArray?): Int {
        if (print == null) return UNKNOWN
        val best = known.indices.maxByOrNull { similarity(known[it].print, print) }
        if (best != null && similarity(known[best].print, print) >= sameVoice) {
            val k = known[best]
            for (i in k.print.indices) k.print[i] = (k.print[i] * k.seen + print[i]) / (k.seen + 1)
            k.seen++
            return best
        }
        known += Known(print.copyOf(), 1)
        return known.lastIndex
    }

    /** Removes "speakers" who are really a cough or a passer-by: under [minMs] in the whole recording. */
    fun dropPassing(turns: List<SpeakerTurn>, minMs: Long = 2_000): List<SpeakerTurn> {
        val spoke = turns.groupingBy { it.speaker }.fold(0L) { n, t -> n + t.endMs - t.startMs }
        val kept = turns.filter { it.speaker != UNKNOWN && spoke.getValue(it.speaker) >= minMs }
        return kept.ifEmpty { turns.filter { it.speaker != UNKNOWN } }
    }

    companion object {
        const val UNKNOWN = -1
        fun similarity(a: FloatArray, b: FloatArray): Float {
            var dot = 0f; var na = 0f; var nb = 0f
            for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
            return if (na == 0f || nb == 0f) 0f else dot / sqrt(na * nb)
        }
    }
}
