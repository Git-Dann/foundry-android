package uk.co.gitwork.foundry.core.api

/**
 * What went wrong with a request, in terms the UI can act on.
 *
 * Foundry's refusals are `{ "error": "<sentence>" }`, written for the person, so cases that carry a
 * message carry the server's own words and the UI shows them as they are.
 */
sealed class ApiError(override val message: String) : Exception(message) {
    /** No usable credential, or the server refused it (401). The app goes back to sign-in. */
    data object SignedOut : ApiError("You've been signed out. Sign in again to carry on.") { private fun readResolve(): Any = SignedOut }

    /** 403. Includes a suspended business: its own message says so. */
    data class Forbidden(val text: String) : ApiError(text)

    /** 402: the business is read-only until it pays. Plain text, never a link to a payment page. */
    data class ReadOnly(val text: String) : ApiError(text)

    data object NotFound : ApiError("This isn't here any more.") { private fun readResolve(): Any = NotFound }

    /** 400/409/422: understood and refused. */
    data class Rejected(val text: String) : ApiError(text) {
        /** Which of the three it was, where it matters (an upload's 409 means "not that way round"). */
        var status: Int = 0
            internal set
    }

    data object RateLimited : ApiError("That's a lot at once. Try again in a minute.") { private fun readResolve(): Any = RateLimited }

    data class Server(val text: String) : ApiError(text)

    data object Offline : ApiError("You're offline. This will load when you're back.") { private fun readResolve(): Any = Offline }

    /** The response didn't match the model: a contract drift between app and server. */
    data class Undecodable(val detail: String) :
        ApiError("Foundry sent something this version of the app doesn't understand. Update the app.")

    data class Transport(val text: String) : ApiError(text)
}
