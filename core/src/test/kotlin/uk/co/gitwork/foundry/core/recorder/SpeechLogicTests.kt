package uk.co.gitwork.foundry.core.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechLogicTests {
    private val loud = 1f
    private fun audio(vararg parts: Pair<Int, Float>): FloatArray = parts.map { (ms, v) -> FloatArray(ms * 16) { v } }.fold(FloatArray(0)) { a, b -> a + b }
    private fun chunker(start: Long = 0) = Chunker({ it[0] == loud }, start)

    @Test fun `silence is dropped and speech keeps its place`() {
        val c = chunker(start = 60_000)
        val out = c.feed(audio(5_000 to 0f, 3_000 to loud, 4_000 to 0f)) + listOfNotNull(c.finish())
        val only = out.single()
        assertTrue("starts just before the first word, was ${only.startMs}", only.startMs in 64_500..65_000)
        assertTrue("ends at the long pause, was ${only.endMs}", only.endMs in 69_000..69_400)
    }

    @Test fun `someone who never pauses is still cut before the recogniser's limit`() {
        val c = chunker()
        val out = c.feed(audio(70_000 to loud)) + listOfNotNull(c.finish())
        assertEquals(3, out.size)
        assertTrue(out.all { it.samples.size <= 28_600 * 16 })
        assertEquals("nothing is lost between pieces", out[0].endMs.toDouble(), out[1].startMs.toDouble(), 1.0)
        assertEquals(70_000.0, out.last().endMs.toDouble(), 1.0)
    }

    @Test fun `odd-sized blocks give the same cuts as one big one`() {
        val a = audio(800 to 0f, 14_000 to loud, 400 to 0f, 5_000 to loud)
        val whole = chunker().let { c -> c.feed(a) + listOfNotNull(c.finish()) }
        val bits = chunker().let { c -> a.toList().chunked(777).flatMap { c.feed(it.toFloatArray()) } + listOfNotNull(c.finish()) }
        assertEquals(whole.map { it.startMs to it.samples.size }, bits.map { it.startMs to it.samples.size })
        assertEquals(2, whole.size)
    }

    @Test fun `tokens become timed sentences`() {
        val lines = Lines.fromTokens(arrayOf(" Hel", "lo", ".", " It", " costs", " 3", ".", "5", " million", "?"),
            floatArrayOf(0f, .2f, .4f, 1f, 1.2f, 1.5f, 1.6f, 1.7f, 2f, 2.4f), floatArrayOf(), 10_000, 20_000)
        assertEquals(listOf("Hello.", "It costs 3.5 million?"), lines.map { it.text })
        assertEquals(10_000L, lines[0].startMs); assertEquals(11_000L, lines[1].startMs)
    }

    @Test fun `lines go to whoever talked most, numbered as they first speak`() {
        val lines = listOf(SpokenLine(0, 2_000, "a"), SpokenLine(2_000, 4_000, "b"), SpokenLine(9_000, 9_500, "c"), SpokenLine(20_000, 21_000, "d"))
        val turns = listOf(SpeakerTurn(0, 2_300, 7), SpeakerTurn(2_300, 5_000, 2), SpeakerTurn(19_000, 22_000, 7))
        assertEquals("c has no turn, so it stays with the last speaker", listOf(1, 2, 2, 1), Lines.withSpeakers(lines, turns).map { it.speaker })
    }

    @Test fun `the same voice is recognised in a later block and a cough is not a person`() {
        val v = Voices()
        val a = v.idFor(floatArrayOf(1f, 0f, 0.1f)); val b = v.idFor(floatArrayOf(0f, 1f, 0f))
        assertNotEquals(a, b)
        assertEquals(a, v.idFor(floatArrayOf(0.9f, 0.1f, 0f)))
        assertEquals(Voices.UNKNOWN, v.idFor(null))
        val kept = v.dropPassing(listOf(SpeakerTurn(0, 30_000, a), SpeakerTurn(30_000, 30_500, b), SpeakerTurn(31_000, 40_000, Voices.UNKNOWN)))
        assertEquals(setOf(a), kept.map { it.speaker }.toSet())
    }
}
