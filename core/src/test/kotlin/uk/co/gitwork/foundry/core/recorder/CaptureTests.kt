package uk.co.gitwork.foundry.core.recorder

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

class CaptureTests {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val microphone = FakeMicrophone()
    private var free = 10L * 1024 * 1024 * 1024
    @After fun close() = scope.cancel()

    /** Sound as fast as it's asked for: each sample is one more than the last, so a gap would show. */
    private class FakeMicrophone : Microphone {
        @Volatile var isOn = false
        @Volatile var gone = false
        @Volatile var isClosed = false
        override var isSilenced = false
        private var next = 0
        override fun start() { isOn = true }
        override fun stop() { isOn = false }
        override fun read(buffer: ByteArray): Int {
            check(isOn) { "read while stopped" }
            if (gone) return -6
            Thread.sleep(1)
            for (i in 0 until buffer.size / 2) { buffer[i * 2] = next.toByte(); buffer[i * 2 + 1] = (next shr 8).toByte(); next = (next + 1) and 0x7FFF }
            return buffer.size
        }
        override fun close() { isOn = false; isClosed = true }
    }

    private fun engine(store: RecordingStore, partMs: Long = 1_000, maxMs: Long = CaptureEngine.MAX_MS) =
        CaptureEngine(store, scope, { microphone }, { free }, partMs = partMs, maxMs = maxMs)

    private suspend fun CaptureEngine.active(until: (CaptureStatus.Active) -> Boolean) = withTimeout(10_000) { status.first { it is CaptureStatus.Active && until(it) } as CaptureStatus.Active }
    private suspend fun CaptureEngine.stopped() = withTimeout(10_000) { status.first { it is CaptureStatus.Stopped } as CaptureStatus.Stopped }

    private fun samples(store: RecordingStore, r: LocalRecording): List<Int> = store.files(r).flatMap { f ->
        val b = f.readBytes()
        (Wav.HEADER_BYTES until b.size step 2).map { (b[it].toInt() and 0xFF) or (b[it + 1].toInt() shl 8) }
    }

    @Test fun `records in parts with not a sample lost between them`() = runBlocking {
        val store = RecordingStore(folder.root); val engine = engine(store)
        val started = engine.start("u1", CaptureMode.MEETING) as StartResult.Started
        assertEquals(StartResult.AlreadyRecording, engine.start("u1", CaptureMode.JOURNAL))
        assertTrue(engine.active { it.elapsedMs > 2_500 }.levels.isNotEmpty())
        engine.stop()
        assertEquals(CaptureStatus.Stopped(started.id, StopReason.PERSON, kept = true), engine.status.value)
        val r = store.get(started.id)!!
        assertEquals(CaptureState.SAVED, r.capture)
        assertTrue(r.parts.size >= 3)
        assertEquals(r.durationMs, r.parts.sumOf { it.durationMs })
        assertTrue(r.parts.all { it.sha256 == Wav.sha256(store.file(r.id, it.index)) && it.bytes == store.file(r.id, it.index).length() })
        val sound = samples(store, r)
        assertTrue("every sample follows the last", sound.zipWithNext().all { (a, b) -> b == (a + 1) and 0x7FFF })
        assertTrue(microphone.isClosed)
    }

    @Test fun `pausing stops the microphone and the clock, and carrying on joins up`() = runBlocking {
        val store = RecordingStore(folder.root); val engine = engine(store)
        val id = (engine.start("u1", CaptureMode.VOICE_NOTE) as StartResult.Started).id
        engine.active { it.elapsedMs > 1_200 }
        engine.pause()
        val at = engine.active { it.isPaused }.elapsedMs
        assertFalse("the microphone is off, not just ignored", microphone.isOn)
        Thread.sleep(150)
        assertEquals(at, (engine.status.value as CaptureStatus.Active).elapsedMs)
        engine.bookmark()
        engine.resume()
        engine.active { !it.isPaused && it.elapsedMs > at + 500 }
        engine.stop()
        val r = store.get(id)!!
        assertEquals(listOf(at), r.bookmarks)
        assertTrue(samples(store, r).zipWithNext().all { (a, b) -> b == (a + 1) and 0x7FFF })
    }

    @Test fun `stopping while paused keeps what was said`() = runBlocking {
        val store = RecordingStore(folder.root); val engine = engine(store)
        val id = (engine.start("u1", CaptureMode.VOICE_NOTE) as StartResult.Started).id
        engine.active { it.elapsedMs > 1_200 }; engine.pause(); engine.active { it.isPaused }
        engine.stop()
        assertTrue(engine.stopped().kept)
        assertEquals(CaptureState.SAVED, store.get(id)!!.capture)
    }

    @Test fun `a full phone stops it with everything so far kept`() = runBlocking {
        val store = RecordingStore(folder.root); val engine = engine(store)
        free = CaptureEngine.ROOM_TO_START - 1
        assertEquals(StartResult.NoRoom(free), engine.start("u1", CaptureMode.MEETING))
        free = CaptureEngine.ROOM_TO_START
        val id = (engine.start("u1", CaptureMode.MEETING) as StartResult.Started).id
        free = CaptureEngine.ROOM_TO_CARRY_ON - 1
        assertEquals(StopReason.STORAGE_LOW, engine.stopped().reason)
        assertEquals(1_000L, store.get(id)!!.durationMs)
    }

    @Test fun `losing the microphone keeps the recording, and a tap by mistake leaves nothing behind`() = runBlocking {
        val store = RecordingStore(folder.root); val engine = engine(store)
        engine.start("u1", CaptureMode.MEETING); engine.active { it.elapsedMs > 1_200 }
        microphone.gone = true
        assertEquals(CaptureStatus.Stopped((engine.stopped()).id, StopReason.MICROPHONE_LOST, true), engine.status.value)
        engine.acknowledge()
        assertEquals(CaptureStatus.Idle, engine.status.value)
        val id = (engine.start("u1", CaptureMode.MEETING) as StartResult.Started).id
        assertFalse(engine.stopped().kept)
        assertNull(store.get(id))
        assertFalse(store.folder(id).exists())
    }

    @Test fun `it stops at what Foundry will take`() = runBlocking {
        val engine = engine(RecordingStore(folder.root), maxMs = 2_000)
        engine.start("u1", CaptureMode.MEETING)
        assertEquals(StopReason.TOO_LONG, engine.stopped().reason)
    }

    @Test fun `a power cut that kept only the draft of its details still leaves the recording`() = runBlocking {
        val store = RecordingStore(folder.root)
        store.add(LocalRecording("r1", "u1", "Call", CaptureMode.MEETING, 5))
        val details = java.io.File(folder.root, "r1/recording.json")
        assertTrue(details.renameTo(java.io.File(details.path + ".new")))
        assertEquals("Call", RecordingStore(folder.root).load().single().title)
    }

    /** A folder where the file should be: nothing can open it, whoever is running the test. */
    private fun RecordingStore.spoil(id: String, part: Int): () -> Unit {
        val file = file(id, part); val aside = java.io.File(folder.root.parentFile, "aside-${System.nanoTime()}")
        assertTrue(file.renameTo(aside) && file.mkdir())
        return { assertTrue(file.delete() && aside.renameTo(file)) }
    }

    private fun cutOff(id: String, at: Long = 5) = runBlocking {
        RecordingStore(folder.root).run {
            add(LocalRecording(id, "u1", "Meeting", CaptureMode.MEETING, at))
            WavSegmentWriter(file(id, 0), SAMPLE_RATE, 1, 16).use { it.write(ByteArray(64_000), 64_000) }
        }
    }

    @Test fun `sound that can't be read is kept and tried again, and doesn't hold up the others`() = runBlocking {
        cutOff("bad"); cutOff("good", at = 6)
        val store = RecordingStore(folder.root)
        val mend = store.spoil("bad", 0)
        assertEquals(listOf("good"), store.recover())
        val bad = store.get("bad")!!
        assertEquals(Stage.Unreadable, Stage.of(bad, hasSpeech = true, sending = false))
        assertFalse(Uploader.wants(bad, "u1"))
        assertNull(Transcriber.next(listOf(bad.copy(transcript = LocalRecording.Transcript(TranscriptState.QUEUED)))))
        store.prune(Long.MAX_VALUE)
        assertTrue(store.get("bad") != null)
        mend()
        val next = RecordingStore(folder.root)
        assertEquals(listOf("bad"), next.recover())
        assertEquals(2_000L, next.get("bad")!!.durationMs)
    }

    @Test fun `a folder the phone can't list isn't an empty one`() = runBlocking {
        cutOff("r1")
        val store = RecordingStore(folder.root); store.load()
        val real = store.folder("r1"); val aside = java.io.File(folder.root.parentFile, "aside-${System.nanoTime()}")
        assertTrue(real.renameTo(aside))
        assertEquals(emptyList<String>(), store.recover())
        assertEquals(CaptureState.UNREADABLE, store.get("r1")!!.capture)
        assertTrue(aside.renameTo(real))
        assertEquals("asked again in the same sitting", listOf("r1"), store.recover())
    }

    @Test fun `files that had sound in them and have gone aren't taken for silence`() = runBlocking {
        val store = RecordingStore(folder.root)
        store.add(LocalRecording("r1", "u1", "Meeting", CaptureMode.MEETING, 5, parts = listOf(LocalRecording.Part(0, 64_044, 2_000, "x"))))
        assertEquals(emptyList<String>(), store.recover())
        assertEquals(CaptureState.UNREADABLE, store.get("r1")!!.capture)
    }

    @Test fun `a list of recordings that can't be read is asked for again`() = runBlocking {
        cutOff("r1")
        val aside = java.io.File(folder.root.parentFile, "aside-${System.nanoTime()}")
        assertTrue(folder.root.renameTo(aside) && folder.root.createNewFile())
        val store = RecordingStore(folder.root)
        assertEquals(emptyList<LocalRecording>(), store.load())
        assertTrue(folder.root.delete() && aside.renameTo(folder.root))
        assertEquals(listOf("r1"), store.load().map { it.id })
    }

    @Test fun `a recording whose file can't be finished is kept, whole, for the next launch`() = runBlocking {
        val store = RecordingStore(folder.root); val engine = engine(store)
        val id = (engine.start("u1", CaptureMode.MEETING) as StartResult.Started).id
        engine.active { it.elapsedMs > 200 }
        val mend = store.spoil(id, 0)
        val stopped = engine.stopped()
        assertTrue(stopped.kept)
        assertEquals(CaptureState.UNREADABLE, store.get(id)!!.capture)
        mend()
        val next = RecordingStore(folder.root)
        assertEquals(listOf(id), next.recover())
        val r = next.get(id)!!
        assertEquals("under its own number", listOf(0), r.parts.map { it.index })
        assertEquals(1_000L, r.durationMs)
        assertTrue(samples(next, r).zipWithNext().all { (a, b) -> b == (a + 1) and 0x7FFF })
    }

    @Test fun `a recording cut off by a kill is put right from its files`() = runBlocking {
        val before = RecordingStore(folder.root)
        before.add(LocalRecording("r1", "u1", "Meeting", CaptureMode.MEETING, 5, parts = listOf(LocalRecording.Part(0, 1, 1, "wrong"))))
        WavSegmentWriter(before.file("r1", 0), SAMPLE_RATE, 1, 16).use { it.write(ByteArray(64_000), 64_000) }
        // The part being written when it died: no sizes in its header, and half a sample at the end.
        RandomAccessFile(before.file("r1", 1), "rw").use { it.write(Wav.header(SAMPLE_RATE, 1, 16, 0)); it.write(ByteArray(32_001)) }
        before.add(LocalRecording("empty", "u1", "Meeting", CaptureMode.MEETING, 6))
        before.add(LocalRecording("now", "u1", "Meeting", CaptureMode.MEETING, 7))

        val store = RecordingStore(folder.root)
        assertEquals(listOf("r1"), store.recover(recording = "now"))
        val r = store.get("r1")!!
        assertEquals(CaptureState.RECOVERED, r.capture)
        assertEquals(3_000L, r.durationMs)
        assertEquals(listOf(2_000L, 1_000L), r.parts.map { it.durationMs })
        assertEquals(Wav.sha256(store.file("r1", 0)), r.parts[0].sha256)
        assertEquals(16_000, Wav.read(store.file("r1", 1))!!.samples.size)
        assertNull("there was nothing in it", store.get("empty"))
        assertTrue(store.get("now")!!.isRecording)
        assertEquals("once is enough", emptyList<String>(), store.recover(recording = "now"))
    }
}
