package uk.co.gitwork.foundry.core.credential

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import uk.co.gitwork.foundry.core.api.FoundryJson
import java.time.Instant
import java.util.Base64

/** The one place a secret is written to or read from. The app's is encrypted by the Android Keystore. */
interface SecretStore {
    /** Throws if the secret couldn't be saved. */
    fun set(key: String, value: String)
    fun get(key: String): String?
    fun remove(key: String)
}

/** In memory, for tests and previews. */
class InMemorySecretStore(initial: Map<String, String> = emptyMap()) : SecretStore {
    private val items = java.util.concurrent.ConcurrentHashMap(initial)
    override fun set(key: String, value: String) { items[key] = value }
    override fun get(key: String): String? = items[key]
    override fun remove(key: String) { items.remove(key) }
}

/**
 * A Foundry mobile JWT, checked for its *kind* before it is ever sent.
 *
 * The app signs in as a person, never as the business. The signature isn't checked here (that needs
 * a secret that must never be on a phone); the server decides if it's genuine. This rules out the
 * wrong kind of credential.
 */
data class MobileToken(val raw: String, val subject: String, val email: String?, val expiresAt: Instant?) {
    enum class Rejection { NOT_A_TOKEN, NOT_A_MOBILE_TOKEN, EXPIRED }

    sealed interface Check {
        data class Valid(val token: MobileToken) : Check
        data class Refused(val reason: Rejection) : Check
    }

    companion object {
        const val ISSUER = "foundry-by-gitwork"

        /** The only thing separating a mobile token from a web session token. */
        const val AUDIENCE = "foundry-mobile"

        /** Phone and server clocks disagree. */
        const val CLOCK_LEEWAY_SECONDS = 60L

        fun check(value: String, now: Instant = Instant.now()): Check {
            val raw = value.trim()
            val segments = raw.split(".")
            val payload = segments.takeIf { it.size == 3 && it.all(String::isNotEmpty) }?.let {
                runCatching { FoundryJson.parseToJsonElement(String(Base64.getUrlDecoder().decode(it[1]))) as? JsonObject }.getOrNull()
            } ?: return Check.Refused(Rejection.NOT_A_TOKEN)

            val subject = payload.string("sub")
            if (payload.string("iss") != ISSUER || AUDIENCE !in payload.audiences() || subject.isNullOrEmpty()) {
                return Check.Refused(Rejection.NOT_A_MOBILE_TOKEN)
            }
            val expires = (payload["exp"] as? JsonPrimitive)?.doubleOrNull?.let { Instant.ofEpochSecond(it.toLong()) }
            if (expires != null && expires.plusSeconds(CLOCK_LEEWAY_SECONDS) < now) return Check.Refused(Rejection.EXPIRED)
            return Check.Valid(MobileToken(raw, subject, payload.string("email"), expires))
        }

        private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        private fun JsonObject.audiences(): List<String> = when (val aud = this["aud"]) {
            is JsonPrimitive -> listOfNotNull(aud.contentOrNull)
            is JsonArray -> aud.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            else -> emptyList()
        }
    }
}

/**
 * Holds the signed-in person's token; every request reads it through [current]. A stored value that
 * fails the check is erased before null comes back, and [invalidated] tells the app to return to
 * sign-in as a whole.
 */
class CredentialStore(private val secrets: SecretStore, private val key: String = "session.token.v1") {
    private val events = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val invalidated: SharedFlow<Unit> = events

    fun current(now: Instant = Instant.now()): MobileToken? {
        val stored = secrets.get(key)?.takeIf { it.isNotBlank() } ?: return null
        return when (val check = MobileToken.check(stored, now)) {
            is MobileToken.Check.Valid -> check.token
            is MobileToken.Check.Refused -> { invalidate(); null }
        }
    }

    class Refused(val reason: MobileToken.Rejection) : Exception("The sign-in token was refused: $reason")

    /** Stores a new token, refusing anything that would itself be refused when read. */
    fun store(raw: String): MobileToken = when (val check = MobileToken.check(raw)) {
        is MobileToken.Check.Valid -> check.token.also { secrets.set(key, it.raw) }
        is MobileToken.Check.Refused -> throw Refused(check.reason)
    }

    fun clear() = secrets.remove(key)

    fun invalidate() { clear(); events.tryEmit(Unit) }
}
