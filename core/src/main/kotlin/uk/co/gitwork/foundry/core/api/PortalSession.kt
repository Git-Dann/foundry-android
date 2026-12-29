package uk.co.gitwork.foundry.core.api

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.serialization.Serializable
import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl
import uk.co.gitwork.foundry.core.credential.SecretStore
import java.net.URLDecoder
import java.security.MessageDigest

/**
 * Which way into a client's wiki a request goes. The team's copy is by the client's slug, with the
 * person's own token. A client's copy is by the wiki's share token, with the cookie their email and
 * password earned (`src/app/api/wiki/[token]`). The two are separate routes on the server, each with
 * its own rules, so the door is chosen once and every path follows from it.
 */
sealed interface WikiDoor {
    data class Team(val slug: String) : WikiDoor
    data class Client(val token: String) : WikiDoor

    val isClient: Boolean get() = this is Client

    /** The wiki itself, for a client's door; the team's is under the client. */
    val root: String
        get() = when (this) {
            is Team -> "api/clients/${slug.urlPathEncoded}/wiki"
            is Client -> "api/wiki/${token.urlPathEncoded}"
        }

    /** Plan cards are `cards` to the team's routes and `tasks` to the client's. */
    val cards: String get() = if (isClient) "board/tasks" else "board/cards"

    fun path(rest: String): String = "$root/$rest"
}

/**
 * A client signed in to their portal: the wikis their email opens, and the proof for each.
 *
 * ⚠️ [cookies] is the credential. It opens every wiki in the list until the password changes or the
 * person is removed, so it is kept encrypted by the Android Keystore and nowhere else, and is only
 * ever sent to Foundry ([ApiClient.makeRequest]).
 */
@Serializable
data class PortalSession(
    val email: String,
    val wikis: List<Wiki>,
    private val cookies: List<Proof>,
    /** The wiki on show, by token. Null until one is picked from several. */
    val chosen: String? = wikis.singleOrNull()?.token,
) {
    /** [token] is the share token in the wiki's address. */
    @Serializable
    data class Wiki(val name: String, val slug: String, val token: String) {
        val door: WikiDoor get() = WikiDoor.Client(token)
    }

    @Serializable
    data class Proof(val name: String, val value: String) {
        override fun toString() = "Proof"
    }

    val wiki: Wiki? get() = wikis.firstOrNull { it.token == chosen }
    internal val isUsable: Boolean get() = wikis.isNotEmpty() && cookies.isNotEmpty()

    /** As a browser sends it: the server picks out the wiki's own by name. */
    internal val header: String get() = cookies.joinToString("; ") { "${it.name}=${it.value}" }

    /** The same sign-in for a web view's cookie jar, for the pages the app opens from the web. */
    val webCookies: List<String> get() = cookies.map { "${it.name}=${it.value}; Path=/; Secure; HttpOnly; SameSite=Lax" }

    /** Who this is, without saying so: for keeping one person's saved answers apart from another's. */
    val fingerprint: String
        get() = MessageDigest.getInstance("SHA-256").digest(header.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    companion object {
        /** Foundry's cookies are `wiki_access_<wiki>`. Anything else in an answer isn't kept. */
        private const val COOKIE = "wiki_access_"

        /** Nothing in a name or value that could break out of the header it goes in. */
        private val safe = Regex("[A-Za-z0-9._\\-=~+/%]+")

        internal fun of(email: String, reply: PortalLoginReply, headers: Headers, base: HttpUrl): PortalSession? {
            val cookies = Cookie.parseAll(base, headers)
                .filter { it.name.startsWith(COOKIE) && safe.matches(it.name) && safe.matches(it.value) }
                .map { Proof(it.name, it.value) }
            val wikis = reply.wikis.mapNotNull { wiki ->
                // "/wiki/<slug>/<token>"
                val parts = wiki.url.substringBefore('?').split('/').filter(String::isNotEmpty)
                if (parts.size != 3 || parts[0] != "wiki") return@mapNotNull null
                Wiki(wiki.clientName ?: wiki.slug, wiki.slug, URLDecoder.decode(parts[2].replace("+", "%2B"), "UTF-8"))
            }
            return PortalSession(email, wikis, cookies).takeIf { it.isUsable }
        }
    }
}

/** Where the client's session is kept. */
class PortalStore(private val secrets: SecretStore, private val key: String = "session.portal.v1") {
    private val events = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Foundry refused the session: the app goes back to sign-in. */
    val invalidated: SharedFlow<Unit> = events

    fun current(): PortalSession? = secrets.get(key)
        ?.let { runCatching { FoundryJson.decodeFromString<PortalSession>(it) }.getOrNull() }?.takeIf { it.isUsable }

    fun store(session: PortalSession) = secrets.set(key, FoundryJson.encodeToString(PortalSession.serializer(), session))
    fun clear() = secrets.remove(key)
    internal fun invalidate() { clear(); events.tryEmit(Unit) }

    /**
     * The session, for a picture in the wiki. ⚠️ Only for Foundry's own host and only under
     * `/api/wiki/`: a picture's address comes from content, and the cookie must never follow it
     * anywhere else.
     */
    fun cookieFor(url: HttpUrl, base: HttpUrl): String? {
        // OkHttp has already worked out any "..", so the segments are where it really goes.
        val inWiki = url.pathSegments.take(2) == listOf("api", "wiki") && url.pathSegments.size > 2
        if (!url.isHttps || url.host != base.host || url.port != base.port || !inWiki) return null
        return current()?.header
    }
}

/** How a portal sign-in went. */
sealed interface PortalSignIn {
    data class Client(val session: PortalSession) : PortalSignIn

    /** A Gitwork address: they sign in as the team, not here. */
    data object Staff : PortalSignIn
}

@Serializable
internal data class PortalLoginReply(val staff: Boolean? = null, val wikis: List<Wiki> = emptyList()) {
    @Serializable
    data class Wiki(val clientName: String? = null, val slug: String, val url: String)
}
