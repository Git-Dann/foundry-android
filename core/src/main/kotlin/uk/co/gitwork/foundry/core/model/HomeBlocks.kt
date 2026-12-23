package uk.co.gitwork.foundry.core.model

/**
 * One block of the person's Home, as the web's HQ names it (`src/lib/hq-layout.ts`).
 *
 * `GET /api/me` sends `home.blocks` already arranged for the person and filtered to what their role
 * may see. The app draws them in that order. An id the app doesn't know is dropped, so the web can
 * add a block without breaking an older build.
 */
enum class HomeBlock(val key: String) {
    TODAY("today"),
    NEEDS_YOU("needs-you"),
    DESK("desk"),
    STANDUPS("standups"),
    MY_DAY("my-day"),
    AGENTIC("agentic"),
    CLIENTS("clients"),
    MAIL("mail"),
    CALENDAR("calendar"),
    PULSE("pulse"),
    CARE("care"),
    DOCS("docs"),
    LAUNCHPAD("launchpad"),
    TEAM_LEAVE("team-leave"),
    EXPENSES("expenses"),
    HR("hr");

    /**
     * Blocks the app draws from its own data. The rest are shown as a link to the web page that has
     * them, because the API can't give them to the app yet.
     */
    val isNative: Boolean get() = when (this) {
        TODAY, NEEDS_YOU, DESK, STANDUPS, MY_DAY, PULSE, TEAM_LEAVE, EXPENSES, CALENDAR, HR, CLIENTS -> true
        AGENTIC, MAIL, CARE, DOCS, LAUNCHPAD -> false
    }

    /** Care's screens are hidden on the web; its block is never shown. */
    val isHidden: Boolean get() = this == CARE

    /** Where the web shows it, for blocks the app links out to. */
    val webPath: String get() = when (this) {
        DOCS -> "/app/docs"
        LAUNCHPAD, CLIENTS -> "/app/portal"
        HR -> "/app/staff"
        TEAM_LEAVE, EXPENSES -> "/app/backstage"
        PULSE -> "/app/pulse"
        else -> "/app"
    }

    companion object {
        /** The ids in order, unknown ones and repeats dropped. */
        fun parse(ids: List<String>): List<HomeBlock> = ids.mapNotNull { id -> entries.firstOrNull { it.key == id } }.distinct()
    }
}
