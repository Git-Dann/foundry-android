package uk.co.gitwork.foundry.core.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer
import java.io.ByteArrayOutputStream
import java.util.UUID

enum class HttpMethod { GET, POST, PATCH, PUT, DELETE }

/** For endpoints whose response body the app doesn't read. */
@Serializable
data object Empty

/**
 * One request and the type its response decodes to.
 *
 * Endpoints are values built by functions in each feature's file, so a path is written exactly once
 * and the type it returns is fixed where it's written.
 */
class Endpoint<T>(
    val method: HttpMethod,
    val path: String,
    val serializer: KSerializer<T>,
    val query: List<Pair<String, String>> = emptyList(),
    val body: ByteArray? = null,
    val contentType: String = JSON_TYPE,
    /** Sign-in endpoints run before a credential exists. */
    val authenticated: Boolean = true,
    /** For an answer that takes longer than the usual 30 seconds (Dispatch writing something). */
    val timeoutSeconds: Long? = null,
    /** Anything the route needs besides the usual ones. Never the credential: the client adds that. */
    val headers: List<Pair<String, String>> = emptyList(),
    /** A name to keep the last answer under, for a read that has to be asked by POST. GETs are kept anyway. */
    val keptAs: String? = null,
) {
    internal val isKept: Boolean get() = authenticated && (method == HttpMethod.GET || keptAs != null)

    companion object { const val JSON_TYPE = "application/json" }
}

inline fun <reified T> get(path: String, vararg query: Pair<String, String?>): Endpoint<T> =
    Endpoint(HttpMethod.GET, path, serializer(), query = query.mapNotNull { (k, v) -> v?.let { k to it } })

/** A request with no body. */
inline fun <reified T> request(method: HttpMethod, path: String, vararg query: Pair<String, String?>, timeoutSeconds: Long? = null): Endpoint<T> =
    Endpoint(method, path, serializer(), query = query.mapNotNull { (k, v) -> v?.let { k to it } }, timeoutSeconds = timeoutSeconds)

/** A request with a JSON body. `B` must be `@Serializable` (or a `JsonObject`). */
inline fun <reified T, reified B> send(
    method: HttpMethod,
    path: String,
    json: B,
    query: List<Pair<String, String>> = emptyList(),
    authenticated: Boolean = true,
    timeoutSeconds: Long? = null,
    keptAs: String? = null,
): Endpoint<T> = Endpoint(
    method, path, serializer(), query = query, keptAs = keptAs,
    body = FoundryJson.encodeToString(serializer<B>(), json).toByteArray(),
    authenticated = authenticated, timeoutSeconds = timeoutSeconds,
)

/** A file upload: one `multipart/form-data` part named [field], as the web's upload routes read it. */
inline fun <reified T> upload(method: HttpMethod, path: String, data: ByteArray, field: String, filename: String, mimeType: String): Endpoint<T> {
    val (body, type) = multipart(data, field, filename, mimeType)
    return Endpoint(method, path, serializer(), body = body, contentType = type, timeoutSeconds = 120)
}

fun multipart(data: ByteArray, field: String, filename: String, mimeType: String): Pair<ByteArray, String> {
    val boundary = "Foundry-${UUID.randomUUID()}"
    // A quote or a line break in a file's name would end the header early.
    val safeName = filename.replace(Regex("[\"\\r\\n]"), "_")
    val out = ByteArrayOutputStream()
    out.write("--$boundary\r\n".toByteArray())
    out.write("Content-Disposition: form-data; name=\"$field\"; filename=\"$safeName\"\r\n".toByteArray())
    out.write("Content-Type: $mimeType\r\n\r\n".toByteArray())
    out.write(data)
    out.write("\r\n--$boundary--\r\n".toByteArray())
    return out.toByteArray() to "multipart/form-data; boundary=$boundary"
}
