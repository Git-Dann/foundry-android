package uk.co.gitwork.foundry.samples

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import uk.co.gitwork.foundry.core.credential.MobileToken
import uk.co.gitwork.foundry.session.AppModel
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

/** What the pretend server says to a request. The first area that answers wins; null passes it on. */
typealias SampleAnswer = (SampleRequest) -> String?

class SampleRequest(val method: String, val path: String, val query: Map<String, String>, val body: String) {
    /** The parts of the path if it has this shape: `match("api/clients/{}/tasks")` gives the slug. */
    fun match(shape: String, method: String = "GET"): List<String>? {
        val want = shape.split("/")
        val have = path.split("/")
        if (method != this.method || want.size != have.size) return null
        return want.zip(have).mapNotNull { (w, h) -> if (w == "{}") h else if (w == h) null else return null }
    }
}

/**
 * A pretend Foundry for development builds, so every screen can be walked and photographed with no
 * account and no network. It answers only while the pretend person is signed in; real sign-ins go
 * to the real server. Every client and person in it is invented.
 */
object Samples {
    private const val TEAM_SIGN_IN = "/api/auth/mobile-password"

    // Shaped so the app's own checks accept it. It has no signature, so no server ever would.
    private val token = listOf("""{"alg":"none"}""", """{"sub":"me","iss":"${MobileToken.ISSUER}","aud":"${MobileToken.AUDIENCE}"}""", "sample")
        .joinToString(".") { Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray()) }

    @Volatile private var isOn = false

    /** Paths that fail, for pictures of a page that couldn't be read. */
    @Volatile var failing: Set<String> = emptySet()

    /** Foundry won't answer until they set up two-factor, as when a business starts requiring it. */
    @Volatile var needsTwoFactor = false

    /** Signed in as someone in HR, who has Backstage and no Portal. */
    @Volatile var asHr = false

    /** Each area adds its own answers here. */
    private val answers: List<SampleAnswer> =
        listOf(::clientSamples, ::shellSamples, ::homeSamples, ::backstageSamples, ::dispatchSamples, ::documentSamples, ::pulseSamples, ::workSamples, ::wikiSamples, ::noteSamples, ::atlasSamples)

    /** Sees each request before it's answered, so a test can hold one back. */
    @Volatile var onRequest: (SampleRequest) -> Unit = {}

    /** How many requests have come in, and how many have been answered, so a test can wait for both to agree. */
    val asked = AtomicInteger()
    val answered = AtomicInteger()

    val signIn: (suspend (AppModel) -> Unit)? = { it.signIn(token) }

    /** Signed in as the sample client instead, with one wiki or two. */
    val clientSignIn: (suspend (AppModel) -> Unit)? = { it.signIn(PORTAL_EMAIL, "sample") }

    val interceptor: Interceptor? = Interceptor { chain ->
        val request = chain.request()
        if (request.isTwoFactorSample) {
            asked.incrementAndGet()
            val (code, answer) = twoFactorSamples(read(request).also { onRequest(it) }, token)
            return@Interceptor Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("Sample")
                .body(body(answer)).build().also { answered.incrementAndGet() }
        }
        // No server has these addresses, so they can't stand in for anyone's own wiki.
        if (request.isPortalSample) {
            asked.incrementAndGet()
            val sample = read(request).also { onRequest(it) }
            val answer = portalSamples(sample)
            val signsIn = sample.path == "api/portal/login"
            return@Interceptor Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if ("/${sample.path}" == TEAM_SIGN_IN) 401 else if (sample.path in failing) 500 else if (answer == null) 404 else 200).message("Sample")
                .apply { if (signsIn) addHeader("Set-Cookie", "wiki_access_sample=sample; Path=/; HttpOnly; Secure") }
                .body(body(answer ?: """{"error":"No sample for ${sample.path}"}""")).build().also { answered.incrementAndGet() }
        }
        // Pictures are given the token further down the chain, so they arrive here without one.
        val auth = request.header("Authorization")
        if (auth != null) isOn = auth == "Bearer $token"
        val isPicture = auth == null && request.method == "GET" && "/attachments/" in request.url.encodedPath
        if (!isOn || (auth == null && !isPicture)) return@Interceptor chain.proceed(request)
        asked.incrementAndGet()
        val sample = read(request).also { onRequest(it) }
        if (needsTwoFactor) return@Interceptor Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(403).message("Sample")
            .body(body(SETUP_LATER)).build().also { answered.incrementAndGet() }
        val answer = answers.firstNotNullOfOrNull { it(sample) } ?: if (sample.method == "GET") null else "{}"
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(if (sample.path in failing) 500 else if (answer == null) 404 else 200).message("Sample")
            .body(body(answer ?: """{"error":"No sample for ${sample.path}"}""")).build().also { answered.incrementAndGet() }
    }

    /** A `data:…;base64,` address is a file; anything else is text (a live stream's lines start with `data:` too). */
    private fun body(answer: String) =
        if (!answer.startsWith("data:") || ";base64," !in answer.take(80)) answer.toResponseBody("application/json".toMediaType())
        else Base64.getDecoder().decode(answer.substringAfter(',')).toResponseBody(answer.substringAfter("data:").substringBefore(';').toMediaType())

    /** The client's own sample wikis, and signing in to them. */
    private val Request.isPortalSample: Boolean get() = when {
        url.encodedPath.startsWith("/api/wiki/$PORTAL_TOKEN") -> true
        // The team's sign-in is asked first, so it's answered here as well: neither ever reaches Foundry.
        url.encodedPath == "/api/portal/login" || url.encodedPath == TEAM_SIGN_IN -> PORTAL_EMAIL in read(this).body
        else -> false
    }

    /** Password sign-in with two-factor (`TwoFactorSamples.kt`), and the portal sign-in it must never reach. */
    private val Request.isTwoFactorSample: Boolean get() =
        (url.encodedPath == "/api/portal/login" || url.encodedPath == TEAM_SIGN_IN) && TWO_FACTOR_DOMAIN in read(this).body

    private fun read(request: Request) = SampleRequest(
        request.method, request.url.encodedPath.trim('/'),
        request.url.queryParameterNames.associateWith { request.url.queryParameter(it).orEmpty() },
        request.body?.takeIf { it.contentLength() in 0..100_000 }?.let { body -> Buffer().also(body::writeTo).readUtf8() }.orEmpty(),
    )
}
