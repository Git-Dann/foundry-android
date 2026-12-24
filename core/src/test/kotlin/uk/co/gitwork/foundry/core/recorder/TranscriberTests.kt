package uk.co.gitwork.foundry.core.recorder

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 16-bit sound as a phone writes it. */
internal fun pcm(samples: Int, value: (Int) -> Float): ByteArray = ByteArray(samples * 2).also { out ->
    for (i in 0 until samples) { val s = (value(i) * 32767).toInt(); out[i * 2] = s.toByte(); out[i * 2 + 1] = (s shr 8).toByte() }
}

/** A saved recording of [parts] ten-second files: five seconds of sound, then five of quiet, in each. */
internal suspend fun RecordingStore.sample(id: String = "r1", parts: Int = 3, owner: String = "u1", at: Long = 1_000): LocalRecording {
    add(LocalRecording(id, owner, "Weekly catch-up", CaptureMode.MEETING, at))
    val made = (0 until parts).map { i ->
        val file = file(id, i)
        WavSegmentWriter(file, SAMPLE_RATE, 1, 16).use { w -> val sound = pcm(SAMPLE_RATE * 10) { if (it < SAMPLE_RATE * 5) 0.5f else 0f }; w.write(sound, sound.size) }
        LocalRecording.Part(i, file.length(), 10_000, Wav.sha256(file))
    }
    return update(id) { it.copy(parts = made, durationMs = parts * 10_000L, capture = CaptureState.SAVED) }!!
}

/** The bookkeeping around the models, on real files: resuming, giving up, trying again. */
class TranscriberTests {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var store: RecordingStore
    private lateinit var transcriber: Transcriber
    private val models = FakeModels()

    /** Loud means speech, and each piece becomes one line saying where it started. */
    private class FakeModels : SpeechModels {
        val starts = ArrayList<Long>()
        var crash: Exception? = null
        var speakersFail = false
        override suspend fun <T> detecting(block: suspend ((FloatArray) -> Boolean) -> T): T = block { w -> w.any { it > 0.1f } }
        override suspend fun transcribe(chunk: Chunker.Chunk): List<SpokenLine> {
            crash?.let { throw it }
            starts += chunk.startMs
            return listOf(SpokenLine(chunk.startMs, chunk.endMs, "said at ${chunk.startMs}"))
        }
        override suspend fun speakers(audio: RecordingAudio): List<SpeakerTurn> {
            if (speakersFail) throw IllegalStateException("model broke")
            return listOf(SpeakerTurn(0, 10_000, 5), SpeakerTurn(10_000, 60_000, 2))
        }
    }

    @Before fun open() { store = RecordingStore(folder.root); transcriber = Transcriber(store, models) }

    private suspend fun ready() { store.sample(); transcriber.queue("r1") }
    private suspend fun transcript() = store.get("r1")!!.transcript
    private suspend fun next() = Transcriber.next(store.load())
    private suspend fun work(keepGoing: () -> Boolean = { true }) = transcriber.run(next()!!.id, keepGoing)

    @Test fun `makes a transcript with speakers`() = runBlocking {
        ready()
        assertTrue(work())
        val t = transcript()
        assertEquals(TranscriptState.READY, t.state)
        assertEquals(30_000L, t.progressMs)
        assertEquals("numbered as they first speak", listOf(1, 2, 2), t.lines.map { it.speaker })
        assertNull(next())
    }

    @Test fun `stopping part-way carries on from there without repeating a line`() = runBlocking {
        ready()
        assertFalse(work { models.starts.size < 2 })
        assertEquals(TranscriptState.QUEUED, transcript().state)
        assertEquals(2, transcript().lines.size)
        // The app is closed and opened again: everything comes back off the disk.
        store = RecordingStore(folder.root); transcriber = Transcriber(store, models)
        assertTrue(work())
        assertEquals(3, models.starts.size)
        val lines = transcript().lines
        assertEquals(lines.map { it.startMs }.sorted(), lines.map { it.startMs })
        assertTrue("the last line starts in the last part, was ${lines.last().startMs}", lines.last().startMs in 19_500..20_100)
    }

    @Test fun `a run that keeps dying in the same place is given up on, then can be tried again`() = runBlocking {
        ready()
        models.crash = CancellationException("the phone stopped it")
        repeat(Transcriber.MAX_ATTEMPTS) { assertTrue(runCatching { work() }.isFailure) }
        assertEquals(TranscriptState.RUNNING, transcript().state)
        assertFalse(work())
        assertEquals(TranscriptState.FAILED, transcript().state)
        assertNull("one bad recording doesn't hold up the rest", next())
        models.crash = null
        transcriber.queue("r1")
        assertNull("nor does it start again by itself", next())
        transcriber.queue("r1", again = true)
        assertTrue(work())
    }

    @Test fun `words survive when speakers can't be told apart`() = runBlocking {
        ready(); models.speakersFail = true
        assertTrue(work())
        assertEquals(listOf(null, null, null), transcript().lines.map { it.speaker })
    }

    @Test fun `unreadable audio says so`() = runBlocking {
        ready(); File(store.file("r1", 1).path).writeText("not audio")
        assertFalse(work())
        assertEquals("Part 2 of the audio couldn\u2019t be read.", transcript().problem)
    }

    @Test fun `a recording deleted while it's being written out is let go`() = runBlocking {
        ready()
        assertFalse(work { runBlocking { store.remove("r1") }; true })
        assertNull(store.get("r1"))
    }

    @Test fun `lines become words and turns, in seconds, with a turn to each run of one voice`() = runBlocking {
        store.sample()
        val r = store.update("r1") {
            it.copy(transcript = it.transcript.copy(lines = listOf(SpokenLine(0, 1_500, "Hello.", 1), SpokenLine(1_500, 3_000, "It's me.", 1), SpokenLine(4_000, 5_000, "Hi.", 2), SpokenLine(6_000, 7_000, "So.", 1))))
        }!!
        val sent = r.newTranscript()
        assertEquals(listOf(0.0 to 1.5, 1.5 to 3.0, 4.0 to 5.0, 6.0 to 7.0), sent.segments.map { it.start to it.end })
        assertEquals(listOf("SPEAKER_00" to 3.0, "SPEAKER_01" to 5.0, "SPEAKER_00" to 7.0), sent.turns.map { it.speaker to it.end })
        assertEquals("en", sent.language)
    }
}
