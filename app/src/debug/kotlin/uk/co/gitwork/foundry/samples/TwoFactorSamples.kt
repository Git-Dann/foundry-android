package uk.co.gitwork.foundry.samples

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import uk.co.gitwork.foundry.core.api.FoundryJson
import java.util.concurrent.ConcurrentHashMap

/** Every address here ends in this. It can't be anyone's. */
const val TWO_FACTOR_DOMAIN = "@twofactor.example"

const val SETUP_LATER =
    """{"error":"Your business asks everyone who signs in with a password to set up two-factor sign-in. Set it up to carry on.","details":{"twoFactor":"setup_required"}}"""

private val spent: MutableSet<String> = ConcurrentHashMap.newKeySet()

/** Codes can be used again: for the next test. */
fun forgetSpentCodes() = spent.clear()

/**
 * Signing in with a password, in the shapes Foundry answers in. The password is always "sample".
 *
 * - `plain@`: no two-factor. `coded@`: a code, `123456` or the recovery code `ab3de-fg7hk`, each once.
 * - `setup@`: their business requires two-factor and they haven't set it up.
 */
fun twoFactorSamples(request: SampleRequest, token: String): Pair<Int, String> {
    val said = FoundryJson.parseToJsonElement(request.body) as JsonObject
    fun said(key: String) = (said[key] as? JsonPrimitive)?.content
    val name = said("email").orEmpty().substringBefore('@')
    // Someone asked for a code must never be sent on to the client sign-in.
    if (request.path == "api/portal/login") return if (name == "coded") 500 to """{"error":"The client sign-in was asked too."}""" else 401 to """{"error":"No workspace found."}"""
    if (name !in setOf("plain", "coded", "setup") || said("password") != "sample") return 401 to """{"error":"That email and password didn't match an account."}"""
    if (name == "setup") return 403 to """{"error":"Your business requires two-factor sign-in. Sign in on the web once to set it up, then try again.","details":{"twoFactor":"setup_required"}}"""
    if (name == "coded") {
        val code = said("code") ?: return 401 to """{"error":"Enter the code from your authenticator app.","details":{"twoFactor":"code_required"}}"""
        if (code !in setOf("123456", "ab3de-fg7hk") || !spent.add(code)) {
            return 401 to """{"error":"That code didn't work. Try the newest one, or a recovery code.","details":{"twoFactor":"code_required"}}"""
        }
    }
    return 200 to """{"token":"$token","user":{"id":"me","email":"$name$TWO_FACTOR_DOMAIN","name":"Dana Reed","role":"ADMIN","permissions":["clients"]}}"""
}
