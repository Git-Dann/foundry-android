package uk.co.gitwork.foundry.core.api

/**
 * What went wrong with a request, in terms the UI can act on.
 *
 * Foundry's refusals are `{ "error": "<sentence>" }`, written for the person, so cases that carry a
 * message carry the server's own words and the UI shows them as they are.
 */
sealed class ApiError(override val message: String) : Exception(message) {
    /** No usable credential, or the server refused it (401). The app goes back to sign-in. */
    data object SignedOut : ApiError("You\u2019ve been signed out. Sign in again to carry on.") { private fun readResolve(): Any = SignedOut }

    /** 403. Includes a suspended business: its own message says so. */
    data class Forbidden(val text: String) : ApiError(text)

    /**
     * On password sign-in only: the password was right, and a code from their authenticator app (or a
     * recovery code) is needed, or the one sent didn't work. Foundry's own words say which.
     */
    data class CodeNeeded(val text: String) : ApiError(text)

    /**
     * 403: their business requires two-factor sign-in and they haven't set it up. That's done on the
     * web. They stay signed in: everything works again as soon as it's set up.
     */
    data class TwoFactorSetup(val text: String) : ApiError(text)

    /** Nothing was refused: it never got there, or no answer came back. Worth trying again by itself. */
    val isConnection: Boolean get() = this == Offline || this == Unreachable

    /** 402: the business is read-only until it pays. Plain text, never a link to a payment page. */
    data class ReadOnly(val text: String) : ApiError(text)

    data object NotFound : ApiError("This isn\u2019t here any more.") { private fun readResolve(): Any = NotFound }

    /** 400/409/422: understood and refused. */
    data class Rejected(val text: String) : ApiError(text) {
        /** Which of the three it was, where it matters (an upload's 409 means "not that way round"). */
        var status: Int = 0
            internal set
    }

    data object RateLimited : ApiError("That\u2019s a lot at once. Try again in a minute.") { private fun readResolve(): Any = RateLimited }

    data class Server(val text: String) : ApiError(text)

    /** No way to Foundry from here. */
    data object Offline : ApiError("You\u2019re offline. Check your connection and try again.") { private fun readResolve(): Any = Offline }

    /** There's a connection, but Foundry didn't answer over it. */
    data object Unreachable : ApiError("Couldn\u2019t reach Foundry. Try again in a moment.") { private fun readResolve(): Any = Unreachable }

    /** The response didn't match the model: a contract drift between app and server. */
    data class Undecodable(val detail: String) :
        ApiError("Foundry sent something this version of the app doesn\u2019t understand. Update the app.")

    data class Transport(val text: String) : ApiError(text)
}
