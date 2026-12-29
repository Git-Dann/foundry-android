package uk.co.gitwork.foundry.core.model

import java.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uk.co.gitwork.foundry.core.api.ApiClient
import uk.co.gitwork.foundry.core.api.Empty
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.ForgivingEnumSerializer
import uk.co.gitwork.foundry.core.api.FoundryJson
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.ServerSentEvent
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.readOrNull
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.api.send
import uk.co.gitwork.foundry.core.text.NaturalOrder
import uk.co.gitwork.foundry.core.text.looselyContains
import kotlin.math.roundToInt

// Pulse: production-readiness scans (web `/app/pulse`, `src/types/pulse.ts`).
// Statuses are read leniently: a word this version doesn't know is "couldn't check", never a pass.

@Serializable
enum class PulseScanState { RUNNING, COMPLETED, FAILED }

@Serializable
enum class PulseScanInput {
    URL,
    @SerialName("GITHUB_REPO") REPO,
    @SerialName("FREE_TEXT") TEXT,
}

/** One scan as the list shows it: `GET /api/pulse/scans`. */
@Serializable
data class PulseScanSummary(
    val id: String,
    val projectName: String,
    val clientName: String? = null,
    val inputType: PulseScanInput,
    val inputUrl: String? = null,
    val inputGithubRepo: String? = null,
    val status: PulseScanState,
    /** 0 to 100; null until a scan has one. */
    val healthScore: Int? = null,
    val isShared: Boolean,
    val createdAt: Timestamp,
) {
    /** The site or repository, as people say it: no scheme, no `www.`, no trailing slash. */
    val target: String? get() = PulseTarget.label(inputUrl, inputGithubRepo)

    fun matches(search: String): Boolean {
        val words = search.trim()
        return words.isEmpty() || listOfNotNull(projectName, clientName, target).any { it.looselyContains(words) }
    }
}

@Serializable
data class PulseScanList(val scans: List<PulseScanSummary>)

/** Which of the report's five lists a check belongs in. */
enum class PulseCheckKind { FIX, WORTH_FIXING, UNCHECKED, PASSING, NOT_APPLICABLE }

/** What one check came back with, in the web's words (`src/lib/pulse-status-words.ts`). */
@Serializable(with = PulseCheckStatusSerializer::class)
enum class PulseCheckStatus(val label: String, val kind: PulseCheckKind) {
    PASS("Passing", PulseCheckKind.PASSING),
    WARN("Worth fixing", PulseCheckKind.WORTH_FIXING),
    FAIL("Fix", PulseCheckKind.FIX),
    SKIPPED("Doesn’t apply", PulseCheckKind.NOT_APPLICABLE),
    NOT_APPLICABLE("Doesn’t apply", PulseCheckKind.NOT_APPLICABLE),
    INCONCLUSIVE("Couldn’t check", PulseCheckKind.UNCHECKED),
    ERROR("Couldn’t check", PulseCheckKind.UNCHECKED),
    NOT_TESTED("Couldn’t check", PulseCheckKind.UNCHECKED),
    EVIDENCE_REQUIRED("Needs evidence", PulseCheckKind.UNCHECKED),
    /** A status newer than this app. */
    UNKNOWN("Couldn’t check", PulseCheckKind.UNCHECKED),
}

internal object PulseCheckStatusSerializer :
    ForgivingEnumSerializer<PulseCheckStatus>("PulseCheckStatus", PulseCheckStatus.entries, PulseCheckStatus.UNKNOWN)

@Serializable
data class PulseCheck(
    val id: String,
    val checkKey: String,
    val category: String,
    val label: String,
    val status: PulseCheckStatus,
    val detail: String? = null,
    val evidence: String? = null,
    /** CRITICAL · HIGH · MEDIUM · LOW · INFO */
    val severity: String? = null,
    /** HIGH · MEDIUM · LOW */
    val confidence: String? = null,
    val confidenceReason: String? = null,
) {
    data class Explanation(val found: String?, val fix: String?)

    internal val severityRank: Int get() = severities[severity] ?: 2

    /**
     * Failing or warning. A `standards_` row that fails only restates another check that already
     * did, so it's never a finding of its own (the web's `isDerivedRestatement`).
     */
    val isFinding: Boolean get() = (status == PulseCheckStatus.FAIL || status == PulseCheckStatus.WARN) && !checkKey.startsWith("standards_")

    /**
     * What Pulse found, and what to do about it where the check says so separately. Most checks say
     * both in one paragraph, and then `fix` is null.
     */
    val explanation: Explanation
        get() {
            if (detail.isNullOrEmpty()) return Explanation(null, null)
            val split = detail.indexOf(REMEDIATION)
            if (split < 0) return Explanation(detail, null)
            return Explanation(
                found = detail.substring(0, split).trim().ifEmpty { null },
                fix = detail.substring(split + REMEDIATION.length).trim().ifEmpty { null },
            )
        }

    /**
     * A short, stable fingerprint of what was found, the web's `findingFingerprint`: numbers,
     * spacing and case are ignored, so the same finding with a new count is still the same one.
     */
    internal val fingerprint: String
        get() {
            val text = "${detail.orEmpty()}\n${evidence.orEmpty()}".lowercase().replace(numbers, "#").replace(spacing, " ").trim()
            var hash = 0x811c9dc5u
            for (unit in text) hash = (hash xor unit.code.toUInt()) * 0x01000193u
            return hash.toString(16).padStart(8, '0')
        }

    companion object {
        private const val REMEDIATION = "Remediation:"
        private val severities = mapOf("CRITICAL" to 0, "HIGH" to 1, "MEDIUM" to 2, "LOW" to 3, "INFO" to 4)
        private val numbers = Regex("[0-9]+")
        // JavaScript's \s spelled out: Java's leaves out the no-break space, and Android's differs again.
        private val spacing = Regex("[\\u0009-\\u000D\\uFEFF\\p{Z}]+")
    }
}

/** How the score was made, stored with the scan. */
@Serializable(with = PulseScoreBreakdownSerializer::class)
data class PulseScoreBreakdown(
    val byCategory: List<Category>,
    val capsApplied: List<Cap> = emptyList(),
    /** How much of what applies Pulse could look at, 0 to 100. Missing on old scans. */
    val completeness: Double? = null,
    val collectors: Collectors? = null,
    val gate: Gate? = null,
) {
    @Serializable
    data class Category(val category: String, val pass: Int, val warn: Int, val fail: Int, val earned: Double, val possible: Double) {
        /** Null when nothing in it could be scored, which isn't the same as nought. */
        val score: Int? get() = if (possible > 0) (earned / possible * 100).roundToInt() else null
    }

    @Serializable
    data class Cap(val cap: Double, val reason: String)

    /** The parts of the scan that ran, and the ones that couldn't. */
    @Serializable
    data class Collectors(val failed: Int, val failedNames: List<String>, val unavailable: List<Unavailable>) {
        @Serializable
        data class Unavailable(val name: String, val reason: String)

        /** One sentence each; several parts often share one reason. */
        val gaps: List<String>
            get() {
                val names = if (failedNames.isEmpty()) "" else " (${failedNames.joinToString(", ")})"
                val broken = "$failed ${if (failed == 1) "part" else "parts"} of the scan failed$names. " +
                    "What ${if (failed == 1) "it checks" else "they check"} is unknown, not passing."
                return (listOfNotNull(broken.takeIf { failed > 0 }) + unavailable.map { it.reason }).distinct()
            }
    }

    /** Whether it can ship, decided from the checks alone. */
    @Serializable
    data class Gate(
        /** READY · CONDITIONAL · BLOCKED · INCONCLUSIVE */
        val decision: String,
        val blocking: List<Reason>,
        val conditional: List<Reason>,
        val unverified: List<Reason>,
    ) {
        @Serializable
        data class Reason(val code: String, val summary: String)

        val label: String
            get() = when (decision) {
                "READY" -> "Ready to ship"
                "CONDITIONAL" -> "Ship with reservations"
                "BLOCKED" -> "Blocked"
                else -> "Not enough evidence"
            }

        /** Why, and always what it couldn't verify: a "ready" that hides that says too much. */
        val reasons: List<Reason>
            get() = when (decision) {
                "BLOCKED" -> blocking
                "CONDITIONAL" -> conditional
                else -> emptyList()
            } + unverified
    }
}

/**
 * Stored with the scan as it was worked out then, so an old one can be missing any part. Each is
 * read on its own: a part that can't be read isn't shown, and never costs the whole report.
 */
internal object PulseScoreBreakdownSerializer : KSerializer<PulseScoreBreakdown> {
    override val descriptor = buildClassSerialDescriptor("PulseScoreBreakdown")

    override fun serialize(encoder: Encoder, value: PulseScoreBreakdown): Nothing = throw SerializationException("A score is only ever read.")

    override fun deserialize(decoder: Decoder): PulseScoreBreakdown {
        val stored = (decoder as JsonDecoder).decodeJsonElement().jsonObject
        fun <T : Any> part(name: String, reader: KSerializer<T>): T? = stored[name]?.let { FoundryJson.readOrNull(reader, it) }
        return PulseScoreBreakdown(
            byCategory = part("byCategory", ListSerializer(PulseScoreBreakdown.Category.serializer())).orEmpty(),
            capsApplied = part("capsApplied", ListSerializer(PulseScoreBreakdown.Cap.serializer())).orEmpty(),
            completeness = part("completeness", Double.serializer()),
            collectors = part("collectors", PulseScoreBreakdown.Collectors.serializer()),
            gate = part("gate", PulseScoreBreakdown.Gate.serializer()),
        )
    }
}

/** The part of the AI write-up the app shows. Everything else in the report comes from the checks. */
@Serializable
data class PulseWriteUp(val executiveSummary: String? = null)

/** One scan's whole report: `GET /api/pulse/scans/[id]`. */
@Serializable
data class PulseScan(
    val id: String,
    val projectName: String,
    val clientName: String? = null,
    val inputType: PulseScanInput,
    val inputUrl: String? = null,
    val inputGithubRepo: String? = null,
    val status: PulseScanState,
    val startedAt: Timestamp,
    val completedAt: Timestamp? = null,
    val healthScore: Int? = null,
    val previousHealthScore: Int? = null,
    val llmAnalysis: PulseWriteUp? = null,
    val aiError: String? = null,
    val scoreBreakdown: PulseScoreBreakdown? = null,
    val shareToken: String? = null,
    val isShared: Boolean,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val checks: List<PulseCheck>,
    /** This and the two below are kept to scan the same thing again. */
    val clientId: String? = null,
    val inputDescription: String? = null,
    val platform: String? = null,
) {
    val target: String? get() = PulseTarget.label(inputUrl, inputGithubRepo)

    /** The write-up's summary, or null when it didn't run or came back empty. */
    val summary: String? get() = llmAnalysis?.executiveSummary?.trim()?.ifEmpty { null }

    /** The scan as the list shows it. */
    val listItem: PulseScanSummary
        get() = PulseScanSummary(
            id = id, projectName = projectName, clientName = clientName, inputType = inputType, inputUrl = inputUrl,
            inputGithubRepo = inputGithubRepo, status = status, healthScore = healthScore, isShared = isShared, createdAt = startedAt,
        )

    /** The checks of one kind. Failing and warning ones leave out restatements of another check. */
    fun checks(kind: PulseCheckKind): List<PulseCheck> =
        checks.filter { it.status.kind == kind && (kind != PulseCheckKind.FIX && kind != PulseCheckKind.WORTH_FIXING || it.isFinding) }
}

/** Checks under the area they belong to, worst area first, and within it the most serious first. */
data class PulseCheckGroup(val category: String, val checks: List<PulseCheck>) {
    companion object {
        fun groups(checks: List<PulseCheck>): List<PulseCheckGroup> =
            checks.groupBy { it.category }
                .map { (category, found) ->
                    PulseCheckGroup(category, found.sortedWith(compareBy<PulseCheck> { it.severityRank }.thenBy(NaturalOrder) { it.label }))
                }
                .sortedWith(
                    compareBy<PulseCheckGroup> { it.checks.first().severityRank }
                        .thenByDescending { it.checks.size }
                        .thenBy(NaturalOrder) { it.category },
                )
    }
}

@Serializable
internal data class PulseScanReply(val scan: PulseScan)

/**
 * What the team decided about this project's findings: `GET /api/pulse/scans/[id]/findings`.
 * A decision carries from one scan of the project to the next.
 */
@Serializable
data class PulseDecisions(
    val states: List<State>,
    /** The client whose board a finding can go on; null until the scan is linked to one. */
    val clientId: String? = null,
) {
    @Serializable
    data class State(
        val checkKey: String,
        /** ACCEPTED_RISK · FALSE_POSITIVE, or null when a finding was only sent to the board. */
        val decision: String? = null,
        val note: String? = null,
        val decidedByName: String? = null,
        val fingerprint: String? = null,
        val decisionStatus: String? = null,
        val passedSinceDecision: Boolean? = null,
        /** When an accepted risk is due another look, if whoever accepted it asked for one. */
        val reviewAt: Timestamp? = null,
        /** The board task it was sent to. */
        val taskId: String? = null,
    ) {
        /** "Risk accepted by Leo Grant" */
        val label: String
            get() = (if (decision == "ACCEPTED_RISK") "Risk accepted" else "Marked not a real issue") + decidedByName?.let { " by $it" }.orEmpty()

        /**
         * Whether the decision still covers what this scan found (the web's `staleDecision`): not when
         * it was fixed and came back, got worse, is due another look, or, for "not a real issue",
         * says something new.
         */
        internal fun covers(check: PulseCheck, now: Instant = Instant.now()): Boolean = when {
            decision == null || !check.isFinding || passedSinceDecision == true -> false
            decisionStatus == "WARN" && check.status == PulseCheckStatus.FAIL -> false
            reviewAt != null && reviewAt <= now -> false
            decision == "FALSE_POSITIVE" && fingerprint != null && fingerprint != check.fingerprint -> false
            else -> true
        }
    }

    fun isOnBoard(check: PulseCheck): Boolean = states.any { it.checkKey == check.checkKey && it.taskId != null }

    /** The decision that covers this check, if one still does. */
    fun decision(check: PulseCheck): State? = states.firstOrNull { it.checkKey == check.checkKey && it.covers(check) }
}

/** Named as the server names them: FALSE_POSITIVE is "not a real issue". */
enum class PulseDecisionChoice { ACCEPTED_RISK, FALSE_POSITIVE }

/**
 * One message of a running scan's stream: `GET /api/pulse/scans/[id]/stream`. The checks themselves
 * are left on the wire; the finished report is read once, whole, when it says `complete`.
 */
sealed interface PulseScanProgress {
    /** How many checks have come back, and whether only the write-up is left. */
    data class Checking(val count: Int, val writingUp: Boolean) : PulseScanProgress
    data object Finished : PulseScanProgress

    companion object {
        /** Null for a message that says nothing about how far it's got. */
        fun of(event: ServerSentEvent): PulseScanProgress? {
            val message = try {
                FoundryJson.decodeFromString<PulseStreamMessage>(event.data)
            } catch (_: IllegalArgumentException) {
                return null
            }
            return when (message.type) {
                "complete" -> Finished
                "meta" -> if (message.scan?.status == "RUNNING") Checking(message.totalChecks ?: 0, message.scan.checksCompletedAt != null) else Finished
                else -> null
            }
        }
    }
}

@Serializable
internal data class PulseStreamMessage(val type: String, val scan: Scan? = null, val totalChecks: Int? = null) {
    @Serializable
    data class Scan(val status: String, val checksCompletedAt: String? = null)
}

@Serializable
data class PulseShare(val isShared: Boolean, val shareToken: String? = null)

/** What kind of product a scan looks at; it decides which checks apply. Named as the server names them. */
@Serializable
enum class PulsePlatform(val label: String) {
    WEB_APP("Web app"),
    SAAS("SaaS"),
    MARKETING_SITE("Marketing site"),
    IOS_APP("iOS app"),
    ANDROID_APP("Android app"),
    CROSS_PLATFORM_MOBILE("Cross-platform mobile"),
    DESKTOP_APP("Desktop app"),
    CHROME_EXTENSION("Chrome extension"),
    API_BACKEND("API or back end"),
    CLI_TOOL("CLI tool"),
    OTHER("Other"),
}

/** What a person typed to scan, read as the web's New Scan form reads it: a site or a repository. */
data class PulseTarget(
    val inputType: PulseScanInput,
    /** The full address, or `owner/repo`. */
    val value: String,
    /** A name for it when the person gives none. */
    val name: String,
    /** A store link names its own platform. */
    val platform: PulsePlatform? = null,
) {
    companion object {
        private val github = Regex("^(?:https?://)?(?:www\\.)?github\\.com/([\\w.\\-]+)/([\\w.\\-]+)", RegexOption.IGNORE_CASE)
        private val shorthand = Regex("([\\w\\-]+)/([\\w.\\-]+)")

        /** Null when it's neither. */
        fun of(typed: String): PulseTarget? {
            val text = typed.trim()
            if (text.isEmpty() || text.any(Char::isWhitespace)) return null
            repo(text)?.let { return PulseTarget(PulseScanInput.REPO, it, name = it.substringAfterLast('/')) }
            val hasScheme = text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)
            val address = if (hasScheme) text else "https://$text"
            // OkHttp skips extra slashes to find a host; an address without one isn't a site.
            if (address.substringAfter("://").startsWith("/")) return null
            val url = address.toHttpUrlOrNull() ?: return null
            val host = url.host
            val dot = host.lastIndexOf('.')
            if (dot < 0 || host.startsWith('.') || host.length - dot <= 2) return null
            val (platform, name) = when {
                host == "apps.apple.com" || host == "itunes.apple.com" -> PulsePlatform.IOS_APP to "App Store app"
                host == "play.google.com" && url.encodedPath.startsWith("/store/apps", ignoreCase = true) -> PulsePlatform.ANDROID_APP to "Google Play app"
                host == "chromewebstore.google.com" -> PulsePlatform.CHROME_EXTENSION to "Chrome extension"
                else -> null to host.removePrefix("www.")
            }
            return PulseTarget(PulseScanInput.URL, address, name, platform)
        }

        /** `owner/repo` from a GitHub link or that shorthand. */
        internal fun repo(text: String): String? {
            github.find(text)?.destructured?.let { (owner, repo) -> return "$owner/${repo.removeSuffix(".git")}" }
            // "example.com/about" has a dot in its first part, which a GitHub owner can't.
            return text.takeIf(shorthand::matches)
        }

        internal fun label(url: String?, repo: String?): String? {
            if (!repo.isNullOrEmpty()) return repo(repo) ?: repo
            if (url.isNullOrEmpty()) return null
            return listOf("https://", "http://", "www.")
                .fold(url) { text, prefix -> if (text.startsWith(prefix, ignoreCase = true)) text.drop(prefix.length) else text }
                .removeSuffix("/")
        }
    }
}

/** A scan to start: `POST /api/pulse/scans`. What's left out takes the business's own default. */
@Serializable
data class PulseScanDraft(
    val projectName: String,
    val inputType: PulseScanInput,
    val inputUrl: String? = null,
    val inputGithubRepo: String? = null,
    val inputDescription: String? = null,
    val platform: PulsePlatform,
    val clientId: String? = null,
) {
    companion object {
        /** The server's limit. */
        const val LONGEST_DESCRIPTION = 10_000

        fun of(target: PulseTarget, name: String = "", platform: PulsePlatform = PulsePlatform.WEB_APP, clientId: String? = null) = PulseScanDraft(
            projectName = name.trim().ifEmpty { target.name }.take(200),
            inputType = target.inputType,
            inputUrl = target.value.takeIf { target.inputType == PulseScanInput.URL },
            inputGithubRepo = target.value.takeIf { target.inputType == PulseScanInput.REPO },
            platform = target.platform ?: platform,
            clientId = clientId,
        )

        /**
         * Something with no address: an app that isn't out yet, an internal tool. Its first six words
         * name it when nothing else does, as on the web.
         */
        fun describing(description: String, name: String = "", platform: PulsePlatform = PulsePlatform.WEB_APP, clientId: String? = null): PulseScanDraft {
            val text = description.trim()
            return PulseScanDraft(
                projectName = name.trim().ifEmpty { nameFrom(text) }.take(200),
                inputType = PulseScanInput.TEXT,
                inputDescription = text,
                platform = platform,
                clientId = clientId,
            )
        }

        fun nameFrom(description: String): String = description.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(6).joinToString(" ")
    }
}

/** The same scan again, as the web's Re-scan sends it, with the kind of product it was scanned as. */
@Serializable
data class PulseRescan(
    val projectName: String,
    val inputType: PulseScanInput,
    val inputUrl: String?,
    val inputGithubRepo: String?,
    val inputDescription: String?,
    val platform: String?,
    val clientId: String?,
) {
    constructor(scan: PulseScan) : this(
        scan.projectName, scan.inputType, scan.inputUrl, scan.inputGithubRepo, scan.inputDescription, scan.platform, scan.clientId,
    )
}

/** What moved between a scan and the one before it of the same target. */
@Serializable
data class PulseScanChanges(
    val previousCompletedAt: Timestamp? = null,
    /** One plain sentence. */
    val summary: String,
    val fixed: List<Item>,
    val regressed: List<Item>,
    val newIssues: List<Item>,
    /** Was a problem, and this scan can't tell whether it still is. Never counted as fixed. */
    val unverified: List<Item>,
) {
    @Serializable
    data class Item(
        val checkKey: String,
        val label: String,
        val category: String,
        /** Why this scan can't say, for something it couldn't check again. */
        val detail: String? = null,
    )

    val isEmpty: Boolean get() = fixed.isEmpty() && regressed.isEmpty() && newIssues.isEmpty() && unverified.isEmpty()
}

@Serializable
data class PulseScanChangesReply(val diff: PulseScanChanges? = null)

/** Starting a scan answers with the new row; only its id is needed. */
@Serializable
data class PulseScanStarted(val scan: Scan) {
    @Serializable
    data class Scan(val id: String)
}

/** Sharing, starting and stopping scans. */
val Me.canManagePulse: Boolean get() = hasProduct("pulse") && can("pulse.manage")

/** Starting a scan spends AI too, so the server asks for both (`POST /api/pulse/scans`). */
val Me.canRunPulseScans: Boolean get() = canManagePulse && (isAdmin || can("ai.generate"))

/** The public report a share link opens, on [ApiClient.baseUrl]. */
fun HttpUrl.pulseReportUrl(token: String): HttpUrl = newBuilder().addPathSegment("report").addPathSegment(token).build()

object PulseApi {
    /** Newest first; the server leaves out what the person can't see. */
    fun scans(): Endpoint<PulseScanList> = get("api/pulse/scans")

    internal fun scan(id: String): Endpoint<PulseScanReply> = get("api/pulse/scans/$id")

    /** `diff` is null for a target's first scan. */
    fun changes(id: String): Endpoint<PulseScanChangesReply> = get("api/pulse/scans/$id/diff")

    fun start(draft: PulseScanDraft): Endpoint<PulseScanStarted> = send(HttpMethod.POST, "api/pulse/scans", draft)
    fun rescan(again: PulseRescan): Endpoint<PulseScanStarted> = send(HttpMethod.POST, "api/pulse/scans", again)

    /** Runs a failed scan again where it is. The server refuses any other. */
    fun retry(id: String): Endpoint<PulseScanStarted> = request(HttpMethod.POST, "api/pulse/scans/$id/retry")

    fun decisions(scanId: String): Endpoint<PulseDecisions> = get("api/pulse/scans/$scanId/findings")

    /** Puts one finding on the linked client's board. Asking twice gives the same task. */
    fun sendFinding(scanId: String, checkKey: String): Endpoint<PulseDecisions> =
        send(HttpMethod.POST, "api/pulse/scans/$scanId/findings/task", mapOf("checkKey" to checkKey))

    /**
     * Accepts a finding's risk, sets it aside as not a real issue, or (null) opens it again. The
     * null has to be written rather than left out.
     */
    fun decideFinding(scanId: String, checkKey: String, choice: PulseDecisionChoice?, note: String?): Endpoint<PulseDecisions> =
        send(HttpMethod.PUT, "api/pulse/scans/$scanId/findings", buildJsonObject {
            put("checkKey", checkKey)
            put("decision", choice?.name)
            put("note", if (choice == null) null else note)
        })

    /** ⚠️ Turning it on always makes a new link, so any earlier one stops working. */
    fun share(id: String, on: Boolean): Endpoint<PulseShare> =
        request(if (on) HttpMethod.POST else HttpMethod.DELETE, "api/pulse/scans/$id/share")

    fun rename(id: String, name: String): Endpoint<Empty> = send(HttpMethod.PATCH, "api/pulse/scans/$id", mapOf("projectName" to name))

    /** ⚠️ For good, with its report and its public link. */
    fun delete(id: String): Endpoint<Empty> = request(HttpMethod.DELETE, "api/pulse/scans/$id")

    fun cancel(id: String): Endpoint<Empty> = request(HttpMethod.POST, "api/pulse/scans/$id/cancel")

    /** A stream: read it with [ApiClient.events], through [PulseScanProgress.of]. */
    fun stream(id: String): Endpoint<Empty> = get("api/pulse/scans/$id/stream")
}

suspend fun ApiClient.pulseScan(id: String): PulseScan = send(PulseApi.scan(id)).scan
suspend fun ApiClient.cachedPulseScan(id: String): PulseScan? = cached(PulseApi.scan(id))?.scan
