package uk.co.gitwork.foundry.core.lock

/** How long the app can be left before it locks. */
enum class LockAfter(val millis: Long, val label: String) {
    IMMEDIATELY(0, "Immediately"),
    MINUTE(60_000, "After 1 minute"),
    QUARTER_HOUR(15 * 60_000, "After 15 minutes"),
    HOUR(60 * 60_000, "After 1 hour");

    companion object { fun named(name: String?): LockAfter = entries.firstOrNull { it.name == name } ?: IMMEDIATELY }
}

/** When the app was left. Times are the phone's time since it started, which nobody can change. */
class LockTimer {
    private var leftAt: Long? = null
    private var forAnAnswer = false

    /** The app is opening something and waiting for what it brings back: a photo, a file, the camera. */
    fun expectAnswer() { forAnAnswer = true }

    fun left(now: Long) { leftAt = now }

    /** Whether to lock, now they're back. */
    fun returned(now: Long, after: LockAfter): Boolean {
        val left = leftAt ?: return false
        val allowed = if (forAnAnswer) maxOf(after.millis, ANSWER) else after.millis
        leftAt = null
        forAnAnswer = false
        return now - left >= allowed || now < left
    }

    private companion object {
        /** Long enough to choose a photo or take one of a receipt. */
        const val ANSWER = 5 * 60_000L
    }
}
