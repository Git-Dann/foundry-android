package uk.co.gitwork.foundry.lock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.suspendCancellableCoroutine
import uk.co.gitwork.foundry.core.lock.LockAfter
import uk.co.gitwork.foundry.core.lock.LockTimer
import uk.co.gitwork.foundry.session.Prefs
import kotlin.coroutines.resume

/**
 * Locks Foundry behind whatever unlocks the phone: a fingerprint, a face or an iris, or else its
 * PIN, pattern or password. Android asks and checks; the app only hears whether it was them.
 */
class AppLock(private val prefs: Prefs, private val now: () -> Long = SystemClock::elapsedRealtime) {
    var isOn by mutableStateOf(false)
        private set
    var after by mutableStateOf(LockAfter.IMMEDIATELY)
        private set
    var isLocked by mutableStateOf(false)
        private set
    /** Why the last try didn't unlock it, when there's something to say. */
    var refusal by mutableStateOf<Answer?>(null)
        private set
    var isAsking by mutableStateOf(false)
        private set

    private val timer = LockTimer()
    /** It asks once by itself. Someone who closed that uses the button. */
    private var hasAsked = false

    /** Stands in for the phone's own prompt in tests. */
    var prompt: suspend (Activity, String) -> Answer = ::askThePhone

    sealed interface Answer {
        data object Yes : Answer
        data object Closed : Answer
        /** The phone has no PIN, pattern or password, so there's nothing to check against. */
        data object NoScreenLock : Answer
        data class Failed(val why: String) : Answer
    }

    /** The app has just started. [isSignedIn]: there's something to lock. */
    suspend fun open(isSignedIn: Boolean) {
        after = LockAfter.named(prefs.get(Prefs.LOCK_AFTER))
        isOn = prefs.get(Prefs.LOCK) == true
        isLocked = isOn && isSignedIn
    }

    /** On or off, once they've shown it's them. */
    suspend fun set(on: Boolean, activity: Activity) {
        if (on == isOn || ask(activity, if (on) "Lock Foundry" else "Turn off the lock") != Answer.Yes) return
        prefs.set(Prefs.LOCK, on)
        isOn = on
    }

    suspend fun lockAfter(choice: LockAfter) {
        after = choice
        prefs.set(Prefs.LOCK_AFTER, choice.name)
    }

    fun left() {
        timer.left(now())
        if (!isAsking) hasAsked = false
    }

    /** Some phones check the PIN on a page of their own, so coming back from that isn't coming back to the app. */
    fun returned() {
        if (timer.returned(now(), after) && isOn && !isAsking) { isLocked = true; refusal = null }
    }

    fun expectAnswer() = timer.expectAnswer()

    suspend fun unlock(activity: Activity, byItself: Boolean = false) {
        if (!isLocked || byItself && hasAsked) return
        hasAsked = true
        if (ask(activity, "Unlock Foundry") == Answer.Yes) isLocked = false
    }

    /** Signed out: there's nothing left to lock. The choice stays with the phone. */
    fun clear() { isLocked = false; refusal = null }

    private suspend fun ask(activity: Activity, title: String): Answer {
        if (isAsking) return Answer.Closed
        isAsking = true
        refusal = null
        return try { prompt(activity, title).also { if (it != Answer.Yes && it != Answer.Closed) refusal = it } } finally { isAsking = false }
    }

    companion object {
        /** Any biometric the phone has, and its screen lock when that doesn't work. */
        private const val ANY = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

        fun canLock(context: Context): Boolean =
            context.getSystemService(BiometricManager::class.java)?.canAuthenticate(ANY) == BiometricManager.BIOMETRIC_SUCCESS

        /** Android's own words for what this phone uses, such as "Use fingerprint or screen lock". */
        fun means(context: Context): String? =
            runCatching { context.getSystemService(BiometricManager::class.java)?.getStrings(ANY)?.settingName?.toString() }.getOrNull()?.ifBlank { null }

        /** Where the phone sets one up. */
        fun setUp(): Intent = Intent(Settings.ACTION_BIOMETRIC_ENROLL).putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, ANY)

        private suspend fun askThePhone(activity: Activity, title: String): Answer {
            if (!canLock(activity)) return Answer.NoScreenLock
            return suspendCancellableCoroutine { waiting ->
                val cancel = CancellationSignal()
                waiting.invokeOnCancellation { cancel.cancel() }
                fun answer(with: Answer) { if (waiting.isActive) waiting.resume(with) }
                BiometricPrompt.Builder(activity).setTitle(title).setAllowedAuthenticators(ANY)
                    // A face is enough: no button to press after it.
                    .setConfirmationRequired(false).build()
                    .authenticate(cancel, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = answer(Answer.Yes)
                        override fun onAuthenticationError(code: Int, words: CharSequence) = answer(
                            when (code) {
                                BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_CANCELED -> Answer.Closed
                                BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL -> Answer.NoScreenLock
                                else -> Answer.Failed(words.toString())
                            },
                        )
                    })
            }
        }
    }
}
