package uk.co.gitwork.foundry.core.api

import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonElement
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import uk.co.gitwork.foundry.core.credential.CredentialStore
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A file's bytes as Foundry served them. */
class DownloadedFile(val data: ByteArray, val mimeType: String?, val suggestedFilename: String?)

/**
 * The only way the app talks to Foundry: an [Endpoint] goes in, its typed response or an [ApiError]
 * comes out. It sends the signed-in person's own credential and nothing else; there is no fallback key.
 */
class ApiClient(
    val baseUrl: HttpUrl,
    val credentials: CredentialStore,
    val cache: ResponseCache,
    client: OkHttpClient = OkHttpClient(),
    /**
     * Set for a client signed in to their portal. This client then sends their wiki cookie and never
     * a token, and only reaches the wiki's own routes.
     */
    private val portal: PortalStore? = null,
) {
    // Redirects are never followed to another host with the token attached: OkHttp drops the
    // Authorization header on a host change.
    private val http = client.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val setups = MutableSharedFlow<String>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Foundry's sentence, whenever it won't answer until the person sets up two-factor sign-in. */
    val twoFactorSetupNeeded: SharedFlow<String> = setups

    suspend fun <T> send(endpoint: Endpoint<T>): T {
        val request = makeRequest(endpoint)
        val client = endpoint.timeoutSeconds?.let { http.newBuilder().readTimeout(it, TimeUnit.SECONDS).build() } ?: http
        val (code, body) = perform(client, request) { it.code to it.body.bytes() }
        if (code !in 200..299) throw refused(code, body, endpoint.authenticated)
        return withContext(Dispatchers.Default) {
            @Suppress("UNCHECKED_CAST")
            if (endpoint.serializer == Empty.serializer()) return@withContext Empty as T
            val decoded = decode(endpoint, body)
            // Kept only if the person who asked is still signed in: an answer that lands after
            // sign-out must not be shown to the next person.
            if (endpoint.isKept &&
                credential()?.let { (name, value) -> request.header(name) == value } == true
            ) cache.write(body, key(endpoint))
            decoded
        }
    }

    /**
     * [endpoint], put together now with the credential as it is now, to send once that has been cleared:
     * the last word of a sign-out. Whatever comes back changes nothing here. Null when nobody is signed in.
     */
    fun prepared(endpoint: Endpoint<*>): (suspend () -> Unit)? {
        val request = try { makeRequest(endpoint) } catch (_: ApiError) { return null }
        return { try { perform(http, request) { } } catch (_: ApiError) { } }
    }

    /** What proves who's asking, as the header it goes in. */
    private fun credential(): Pair<String, String>? =
        if (portal != null) portal.current()?.let { "Cookie" to it.header }
        else credentials.current()?.let { "Authorization" to "Bearer ${it.raw}" }

    /**
     * `POST /api/portal/login`: a client's email and password, as their portal takes them. The
     * answer's cookies are the session.
     */
    suspend fun portalSignIn(email: String, password: String): PortalSignIn {
        val endpoint: Endpoint<PortalLoginReply> =
            send(HttpMethod.POST, "api/portal/login", mapOf("email" to email, "password" to password), authenticated = false)
        val (code, headers, body) = perform(http, makeRequest(endpoint)) { Triple(it.code, it.headers, it.body.bytes()) }
        if (code == 429) throw ApiError.RateLimited
        if (code !in 200..299) throw failure(code, body, authenticated = false)
        val reply = decode(endpoint, body)
        if (reply.staff == true) return PortalSignIn.Staff
        return PortalSignIn.Client(
            PortalSession.of(email, reply, headers, baseUrl)
                ?: throw ApiError.Rejected("Foundry sent a sign-in this app can\u2019t use. Update the app and try again."),
        )
    }

    /** What this request returned last time, if it was kept. Never a network call. */
    suspend fun <T> cached(endpoint: Endpoint<T>): T? {
        if (!endpoint.isKept) return null
        return withContext(Dispatchers.IO) {
            cache.read(key(endpoint))?.let { runCatching { decode(endpoint, it) }.getOrNull() }
        }
    }

    /** When [cached] was read from Foundry. */
    suspend fun cachedAt(endpoint: Endpoint<*>): Instant? = withContext(Dispatchers.IO) { cache.date(key(endpoint)) }

    /** Drops what was kept, when Foundry says this person may no longer have it. */
    suspend fun forget(endpoint: Endpoint<*>) = withContext(Dispatchers.IO) { cache.remove(key(endpoint)) }

    private fun key(endpoint: Endpoint<*>) = cache.key(endpoint.keptAs ?: endpoint.path, endpoint.query)

    /** A file Foundry serves (a wiki resource, an invoice), with the app's token. */
    suspend fun download(path: String, vararg query: Pair<String, String?>): DownloadedFile {
        val endpoint = Endpoint(HttpMethod.GET, path, Empty.serializer(), query = query.mapNotNull { (k, v) -> v?.let { k to it } })
        val request = makeRequest(endpoint).newBuilder().header("Accept", "*/*").build()
        val client = http.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()
        return perform(client, request) { response ->
            val body = response.body.bytes()
            if (!response.isSuccessful) throw refused(response.code, body, true)
            DownloadedFile(body, response.header("Content-Type")?.substringBefore(';')?.trim(), filename(response.header("Content-Disposition")))
        }
    }

    /** A request whose answer is a stream of server-sent events. Cancelling the collector cancels it. */
    fun <T> events(endpoint: Endpoint<T>): Flow<ServerSentEvent> = channelFlow {
        val request = makeRequest(endpoint).newBuilder().header("Accept", "text/event-stream").build()
        // A Dispatch answer can pause while a tool runs; allow a long gap between bytes.
        val call = http.newBuilder().readTimeout(180, TimeUnit.SECONDS).build().newCall(request)
        val reading = launch(Dispatchers.IO) {
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) throw refused(response.code, response.body.bytes(), endpoint.authenticated)
                    val parser = ServerSentEventParser()
                    val source = response.body.source()
                    while (true) {
                        val line = source.readUtf8Line() ?: break
                        parser.feed(line)?.let { send(it) }
                    }
                    parser.finish()?.let { send(it) }
                }
            } catch (error: IOException) {
                if (call.isCanceled()) throw CancellationException("Cancelled")
                throw transport(error)
            }
            close()
        }
        awaitClose { call.cancel(); reading.cancel() }
    }.flowOn(Dispatchers.IO)

    /** A link from the server as a full address: avatars and the like come back relative. */
    fun absoluteUrl(link: String?): String? {
        if (link.isNullOrEmpty()) return null
        if (link.startsWith("http://") || link.startsWith("https://") || link.startsWith("data:")) return link
        return baseUrl.resolve(link)?.toString()
    }

    internal fun <T> makeRequest(endpoint: Endpoint<T>): Request {
        // Ids in a path are already escaped (`urlPathEncoded`), so an escape is never escaped again.
        val url = baseUrl.newBuilder().addEncodedPathSegments(endpoint.path.trimStart('/'))
            .apply { endpoint.query.forEach { (name, value) -> addQueryParameter(name, value) } }.build()
        val body = endpoint.body?.toRequestBody(endpoint.contentType.toMediaType())
            ?: if (endpoint.method == HttpMethod.GET || endpoint.method == HttpMethod.DELETE) null else ByteArray(0).toRequestBody()
        val builder = Request.Builder().url(url).method(endpoint.method.name, body).header("Accept", "application/json")
        endpoint.headers.forEach { (name, value) -> builder.header(name, value) }
        if (endpoint.authenticated) {
            // No credential means no request: a call must never go out with someone else's authority.
            val (name, value) = credential() ?: throw ApiError.SignedOut
            // A client's session only opens their wiki. A team route reached with it is a mistake in
            // the app, and must not go out at all.
            if (portal != null && !endpoint.path.startsWith("api/wiki/")) throw ApiError.Forbidden("That isn\u2019t part of your wiki.")
            builder.header(name, value)
        }
        return builder.build()
    }

    private fun <T> decode(endpoint: Endpoint<T>, body: ByteArray): T = try {
        FoundryJson.decodeFromString(endpoint.serializer, body.decodeToString())
    } catch (error: SerializationException) {
        throw ApiError.Undecodable("${endpoint.method} ${endpoint.path}: ${error.message}")
    } catch (error: IllegalArgumentException) {
        throw ApiError.Undecodable("${endpoint.method} ${endpoint.path}: ${error.message}")
    }

    private suspend fun <R> perform(client: OkHttpClient, request: Request, read: (Response) -> R): R =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isCancelled) continuation.resumeWithException(transport(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use(read) }
                    if (continuation.isCancelled) return
                    result.fold({ continuation.resume(it) }) {
                        continuation.resumeWithException(if (it is IOException) transport(it) else it)
                    }
                }
            })
        }

    private fun refused(code: Int, body: ByteArray, authenticated: Boolean): ApiError {
        val failure = failure(code, body, authenticated)
        // The server refused this credential: erase it, so the whole app returns to sign-in at once.
        if (failure == ApiError.SignedOut && authenticated) portal?.invalidate() ?: credentials.invalidate()
        // This one is still good, so it's kept, and the app says what to do.
        if (failure is ApiError.TwoFactorSetup && authenticated) setups.tryEmit(failure.text)
        return failure
    }

    companion object {
        /** [details] is whatever that refusal has to add: often a list, or nothing. */
        @Serializable private data class ServerError(val error: String, val details: JsonElement? = null) {
            val twoFactor: String? get() = ((details as? JsonObject)?.get("twoFactor") as? JsonPrimitive)?.contentOrNull
        }

        fun transport(error: IOException): ApiError = when (error) {
            is UnknownHostException, is NoRouteToHostException -> ApiError.Offline
            else -> ApiError.Unreachable
        }

        fun failure(status: Int, body: ByteArray, authenticated: Boolean = true): ApiError {
            val said = runCatching { FoundryJson.decodeFromString<ServerError>(body.decodeToString()) }.getOrNull()
            val message = said?.error ?: "Something went wrong on Foundry's side ($status)."
            // Two-factor sign-in says which kind of refusal this is, beside the sentence.
            if (status == 401 && !authenticated && said?.twoFactor == "code_required") return ApiError.CodeNeeded(message)
            if (status == 403 && said?.twoFactor == "setup_required") return ApiError.TwoFactorSetup(message)
            // On a sign-in endpoint a 401 means "those details didn't work", not "you've been signed out".
            if (!authenticated && (status == 401 || status == 429)) return ApiError.Rejected(message)
            return when (status) {
                401 -> ApiError.SignedOut
                402 -> ApiError.ReadOnly(message)
                403 -> ApiError.Forbidden(message)
                404 -> ApiError.NotFound
                400, 409, 422 -> ApiError.Rejected(message).also { it.status = status }
                429 -> ApiError.RateLimited
                else -> ApiError.Server(message)
            }
        }

        /** The name in a Content-Disposition header, without any folders. */
        fun filename(header: String?): String? {
            if (header == null) return null
            val encoded = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)
                ?.let { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }
            val plain = Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)
            return (encoded ?: plain)?.trim()?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotEmpty() && it != ".." }
        }
    }
}
