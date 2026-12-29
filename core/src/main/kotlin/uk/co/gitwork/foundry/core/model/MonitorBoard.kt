package uk.co.gitwork.foundry.core.model

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uk.co.gitwork.foundry.core.api.Endpoint
import uk.co.gitwork.foundry.core.api.HttpMethod
import uk.co.gitwork.foundry.core.api.Timestamp
import uk.co.gitwork.foundry.core.api.get
import uk.co.gitwork.foundry.core.api.request
import uk.co.gitwork.foundry.core.text.CaselessOrder

/** Every client's uptime monitors on one page (web `/app/monitors`, `src/lib/monitor-board.ts`). */
@Serializable
data class MonitorBoard(
    val clients: List<Client>,
    val incidents: List<Incident>,
    val readAt: Timestamp,
    /** Clients this person can open; null means all of them. Seeing a status isn't access to the client. */
    val openableClientIds: List<String>? = null,
) {
    /** Listed mildest first, so the worst of several is the greatest. */
    enum class State { UP, PENDING, SLOW, STALE, FLAKY, DOWN }

    @Serializable
    data class Monitor(
        val id: String,
        val name: String,
        val target: String,
        val environment: String,
        val status: String,
        /** Not checked recently enough to trust [status]. */
        val stale: Boolean,
        /** "flaky" while the unstable alert is open. */
        val alertKind: String? = null,
        val latencyMs: Int? = null,
        val statusCode: Int? = null,
        val error: String? = null,
        val checkedAt: Timestamp? = null,
        val downSince: Timestamp? = null,
        val uptime24h: Double? = null,
    ) {
        /** ⚠️ A monitor that isn't being checked is never shown as its last result. */
        val state: State
            get() = when {
                stale -> State.STALE
                status == "DOWN" -> State.DOWN
                alertKind == "flaky" -> State.FLAKY
                status == "DEGRADED" -> State.SLOW
                status == "UP" -> State.UP
                else -> State.PENDING
            }

        val isProduction: Boolean get() = environment == "production"

        /**
         * It says production, but the address it checks is a development or staging one, so a failure
         * says nothing about the live service.
         */
        val checksTestAddress: Boolean
            get() {
                val host = target.toHttpUrlOrNull()?.host?.takeIf { isProduction } ?: return false
                return host == "localhost" || host.split('.', '-').dropLast(1).any { it in testLabels }
            }
        val environmentLabel: String
            get() = when (environment) {
                "production" -> "Production"
                "staging" -> "Staging"
                "development" -> "Development"
                "testing" -> "Testing"
                else -> "Unknown environment"
            }
    }

    @Serializable
    data class Client(val clientId: String, val slug: String, val name: String, val monitors: List<Monitor>) {
        val worst: State? get() = monitors.maxOfOrNull { it.state }
    }

    @Serializable
    data class Incident(
        val id: String,
        val monitorName: String,
        val kind: String,
        val title: String,
        val startedAt: Timestamp,
        val acknowledgedAt: Timestamp? = null,
        val acknowledgedByName: String? = null,
        val clientSlug: String,
        val clientName: String,
    )

    /** What the page says first; no state when there are no monitors. */
    data class Headline(val state: State?, val text: String)

    fun canOpen(clientSlug: String): Boolean {
        val openable = openableClientIds ?: return true
        return clients.any { it.slug == clientSlug && it.clientId in openable }
    }

    /** Gitwork's own services first, then whatever is worst, then by name. */
    val monitored: List<Client>
        get() = clients.filter { it.monitors.isNotEmpty() }.sortedWith(
            compareByDescending<Client> { it.slug == "gitwork" }
                .thenByDescending { it.worst ?: State.UP }
                .thenBy(CaselessOrder) { it.name },
        )

    val unmonitored: List<Client> get() = clients.filter { it.monitors.isEmpty() }.sortedWith(compareBy(CaselessOrder) { it.name })

    /** Production first, and only the environments on the board. */
    val environments: List<String>
        get() = clients.flatMap { client -> client.monitors.map { it.environment } }.distinct()
            .sortedWith(compareByDescending<String> { it == "production" }.thenBy { it })

    /** A client keeps its place only while it has a monitor in that environment. */
    fun filtered(environment: String?): MonitorBoard {
        if (environment == null) return this
        return copy(
            clients = clients.map { client -> client.copy(monitors = client.monitors.filter { it.environment == environment }) }
                .filter { it.monitors.isNotEmpty() },
        )
    }

    /** Down beats everything; "all up" only when every one was checked and answered. */
    val headline: Headline
        get() {
            val states = clients.flatMap { client -> client.monitors.map { it.state } }
            fun services(vararg wanted: State) = states.count { it in wanted }
            fun say(count: Int, what: String) = "$count ${if (count == 1) "service" else "services"} $what"
            val down = services(State.DOWN)
            val poor = services(State.SLOW, State.FLAKY)
            val unchecked = services(State.STALE, State.PENDING)
            return when {
                states.isEmpty() -> Headline(null, "No monitors yet")
                down > 0 -> Headline(State.DOWN, say(down, "down"))
                poor > 0 -> Headline(State.SLOW, say(poor, "degraded"))
                unchecked > 0 -> Headline(State.STALE, say(unchecked, "not being checked"))
                else -> Headline(State.UP, "All systems operational")
            }
        }

    val upCount: Int get() = clients.sumOf { client -> client.monitors.count { it.state == State.UP } }
    val total: Int get() = clients.sumOf { it.monitors.size }
}

private val testLabels = setOf("dev", "develop", "development", "staging", "stage", "stg", "test", "testing", "qa", "uat", "sandbox", "preview")

/** Whether Refresh began a run of the overdue checks, or found one already going. */
@Serializable
data class MonitorRefresh(val started: Boolean, val alreadyRunning: Boolean)

object MonitorsApi {
    fun board(): Endpoint<MonitorBoard> = get("api/monitors")

    /** Runs the checks that are due. The answer comes back before they finish. */
    fun refresh(): Endpoint<MonitorRefresh> = request(HttpMethod.POST, "api/monitors")
}
