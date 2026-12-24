package uk.co.gitwork.foundry.core.recorder

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

const val SAMPLE_RATE = 16_000

/** Something about speech or its audio that went wrong, in words for the person. */
class SpeechException(message: String) : Exception(message)

/**
 * 16-bit PCM WAV. A recording is kept as minute-long WAV files because one is valid up to its last
 * sample: a file cut off by a crash or a flat battery is whole again once 44 bytes are rewritten.
 */
object Wav {
    const val HEADER_BYTES = 44

    fun header(sampleRate: Int, channels: Int, bitsPerSample: Int, dataBytes: Long): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = dataBytes.coerceAtMost(0xFFFF_FFFFL - 36).toInt()
        return ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + dataSize); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(channels.toShort())
            putInt(sampleRate); putInt(byteRate); putShort(blockAlign.toShort()); putShort(bitsPerSample.toShort())
            put("data".toByteArray()); putInt(dataSize)
        }.array()
    }

    /** Rewrites a header left unfinished, and drops half a sample at the end. Returns the bytes of sound. */
    fun repair(file: File, sampleRate: Int, channels: Int, bitsPerSample: Int): Long {
        RandomAccessFile(file, "rw").use { raf ->
            if (raf.length() < HEADER_BYTES) {
                raf.setLength(0)
                raf.write(header(sampleRate, channels, bitsPerSample, 0))
                return 0
            }
            val frame = (channels * bitsPerSample / 8).toLong()
            val data = ((raf.length() - HEADER_BYTES) / frame) * frame
            raf.setLength(HEADER_BYTES + data)
            raf.seek(0)
            raf.write(header(sampleRate, channels, bitsPerSample, data))
            return data
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 18)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    class Pcm(val samples: FloatArray, val sampleRate: Int)

    fun read(file: File): Pcm? = runCatching { decode(file.readBytes()) }.getOrNull()

    /** Mono, in [-1, 1]. Null for anything that isn't 16-bit PCM. */
    fun decode(bytes: ByteArray): Pcm? {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < HEADER_BYTES || String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
        var pos = 12
        var channels = 0
        var rate = 0
        var bits = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val size = b.getInt(pos + 4)
            if (size < 0) return null
            if (id == "fmt ") { channels = b.getShort(pos + 10).toInt(); rate = b.getInt(pos + 12); bits = b.getShort(pos + 22).toInt() }
            if (id == "data") {
                if (bits != 16 || channels < 1) return null
                return Pcm(
                    FloatArray(minOf(size, bytes.size - pos - 8) / 2 / channels) { i ->
                        var sum = 0f
                        for (c in 0 until channels) sum += b.getShort(pos + 8 + (i * channels + c) * 2) / 32768f
                        sum / channels
                    },
                    rate,
                )
            }
            pos += 8 + size + (size and 1)
        }
        return null
    }
}

/** Adds sound to a WAV file, forcing it to the disk every couple of seconds so little is ever at risk. */
class WavSegmentWriter(
    val file: File,
    private val sampleRate: Int,
    private val channels: Int,
    private val bitsPerSample: Int,
    private val syncEveryBytes: Long = 64_000,
) : AutoCloseable {
    private val raf = RandomAccessFile(file, "rw").apply {
        setLength(0)
        write(Wav.header(sampleRate, channels, bitsPerSample, 0))
    }
    var dataBytes: Long = 0
        private set
    private var unsynced = 0L
    private var closed = false

    fun write(buffer: ByteArray, length: Int) {
        check(!closed) { "Segment already closed" }
        raf.write(buffer, 0, length)
        dataBytes += length
        unsynced += length
        if (unsynced >= syncEveryBytes) {
            raf.fd.sync()
            unsynced = 0
        }
    }

    val durationMs: Long get() = dataBytes * 1000 / (sampleRate * channels * bitsPerSample / 8)

    /** One that fails can be tried again. */
    override fun close() {
        if (closed) return
        raf.setLength(Wav.HEADER_BYTES + dataBytes)
        raf.seek(0)
        raf.write(Wav.header(sampleRate, channels, bitsPerSample, dataBytes))
        raf.fd.sync()
        closed = true
        raf.close()
    }

    /** Lets go of a file that couldn't be finished. What's in it stays. */
    fun release() {
        closed = true
        try { raf.close() } catch (_: IOException) { }
    }
}

/** A recording's sound a file at a time, so an hour's meeting never sits in memory. */
class RecordingAudio(private val files: List<File>, private val durationsMs: List<Long>) {
    val totalMs: Long get() = durationsMs.sum()

    /**
     * Blocks from [fromMs] on, each with its start in ms. A part that can't be read is an error, never
     * skipped: that would shift every later timestamp without anyone knowing.
     */
    fun blocks(fromMs: Long = 0): Sequence<Pair<Long, FloatArray>> = sequence {
        var at = 0L
        files.forEachIndexed { i, file ->
            val end = at + durationsMs[i]
            if (end > fromMs) {
                val pcm = Wav.read(file) ?: throw SpeechException("Part ${i + 1} of the audio couldn\u2019t be read.")
                if (pcm.samples.isEmpty() && durationsMs[i] > 0) throw SpeechException("Part ${i + 1} of the audio couldn\u2019t be read.")
                if (pcm.sampleRate != SAMPLE_RATE) throw SpeechException("Unsupported sample rate (${pcm.sampleRate} Hz).")
                val skip = ((fromMs - at).coerceAtLeast(0) * SAMPLE_RATE / 1000).toInt().coerceAtMost(pcm.samples.size)
                yield((at + skip * 1000L / SAMPLE_RATE) to if (skip == 0) pcm.samples else pcm.samples.copyOfRange(skip, pcm.samples.size))
            }
            at = end
        }
    }
}

object Levels {
    const val SILENT = -90f

    /** How loud 16-bit little-endian PCM is, in dB below full scale: -90 to 0. */
    fun decibels(buffer: ByteArray, length: Int): Float {
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < length) {
            val sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
            sum += sample.toDouble() * sample
            count++
            i += 2
        }
        if (count == 0 || sum == 0.0) return SILENT
        return (20 * kotlin.math.log10(kotlin.math.sqrt(sum / count) / 32768.0)).toFloat().coerceIn(SILENT, 0f)
    }

    /** A bar's height, 0 to 1. Talking across a table is about -45 dB and a voice up close about -15. */
    fun height(decibels: Float): Float = ((decibels + 55f) / 45f).coerceIn(0f, 1f)
}
