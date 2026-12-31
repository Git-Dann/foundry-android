package uk.co.gitwork.foundry.core.api

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant

/**
 * The last good answer to each request, on disk, so a screen opens on what it showed last time and
 * then refreshes.
 *
 * Only successful, signed-in reads are kept, in the app's private cache folder, and all are erased on
 * sign-out, so nothing outlives the session that fetched it.
 */
class ResponseCache(private val directory: File) {
    fun key(path: String, query: List<Pair<String, String>>): String {
        val text = path + "?" + query.joinToString("&") { "${it.first}=${it.second}" }
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun read(key: String): ByteArray? = runCatching { File(directory, key).takeIf { it.exists() }?.readBytes() }.getOrNull()

    /** When the answer was kept, so a screen that opens on it can say how old it is. */
    fun date(key: String): Instant? = File(directory, key).lastModified().takeIf { it > 0 }?.let(Instant::ofEpochMilli)

    fun write(data: ByteArray, key: String) {
        // Large answers (a file, a long export) aren't worth keeping.
        if (data.size >= 2_000_000) return
        try {
            directory.mkdirs()
            val temporary = File.createTempFile("write", null, directory)
            temporary.writeBytes(data)
            if (!temporary.renameTo(File(directory, key))) temporary.delete()
        } catch (_: IOException) {
            // A cache that can't be written is only a slower start.
        }
    }

    fun remove(key: String) { File(directory, key).delete() }

    /** Everything, on sign-out. */
    fun clear() { directory.deleteRecursively() }
}
