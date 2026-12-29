package uk.co.gitwork.foundry.core.model

import uk.co.gitwork.foundry.core.text.NaturalOrder
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The globe of Atlas: Atlas is in the middle, the clients it can answer about stand on the surface,
 * bigger with more open work, and what it reads from circles it. The same places every time for the
 * same clients, so people learn where things are. The iPhone app has the same sums.
 */
class AtlasGlobe(directory: AtlasDirectory) {
    /** A place on a ball one across from middle to edge: x to the right, y down, z towards you. */
    data class Point(val x: Double, val y: Double, val z: Double)

    sealed interface Kind {
        data class Source(val source: AtlasSource) : Kind
        data class Client(val client: AtlasDirectory.Client) : Kind
    }

    /**
     * [longitude] and [latitude] are how far round and how far up or down, in radians. [size] and
     * [flow] are its open work and its last 4 weeks against the fullest and the busiest, 0 to 1.
     */
    data class Body(val id: String, val kind: Kind, val longitude: Double, val latitude: Double, val size: Double, val flow: Double) {
        val at: Point get() = Point(cos(latitude) * sin(longitude), sin(latitude), cos(latitude) * cos(longitude))
        val label: String get() = when (kind) { is Kind.Source -> kind.source.label; is Kind.Client -> kind.client.name }
    }

    val sources: List<Body> = AtlasSource.read(directory.sources).let { read ->
        read.mapIndexed { index, source -> Body("source:${source.key}", Kind.Source(source), index.toDouble() / read.size * 2 * PI, 0.0, 0.0, 0.0) }
    }

    /** In name order, each a step further round than the last, so going through them turns the globe steadily one way. */
    val clients: List<Body> = directory.clients.sortedWith(compareBy(NaturalOrder) { it.name }).let { named ->
        val fullest = maxOf(1, named.maxOfOrNull { it.open } ?: 1).toDouble()
        val busiest = maxOf(1, named.maxOfOrNull { it.created + it.done } ?: 1).toDouble()
        named.mapIndexed { index, client ->
            // By area, not width: twice the work looks twice as big.
            Body("client:${client.slug}", Kind.Client(client), index.toDouble() / named.size * 2 * PI, latitude(index, named.size), sqrt(maxOf(0, client.open) / fullest), (client.created + client.done) / busiest)
        }
    }

    fun body(id: String?): Body? = clients.firstOrNull { it.id == id } ?: sources.firstOrNull { it.id == id }

    /**
     * Whether [body] stays lit while [selected] is chosen. Which client uses which source isn't
     * something Foundry says, except that a client has a Drive folder.
     */
    fun isLit(body: Body, selected: String?): Boolean {
        val chosen = body(selected) ?: return true
        if (chosen.id == body.id) return true
        val source = (chosen.kind as? Kind.Source ?: body.kind as? Kind.Source)?.source ?: return false
        val client = (chosen.kind as? Kind.Client ?: body.kind as? Kind.Client)?.client ?: return false
        return source != AtlasSource.DRIVE || client.linked
    }

    private companion object {
        // Above and below the band where Atlas and its sources are.
        const val ABOVE_FROM = -1.12
        const val ABOVE_TO = -0.72
        const val BELOW_FROM = 0.02
        const val BELOW_TO = 0.98
        const val ABOVE_SHARE = 0.36

        /**
         * Everyone has a height of their own, a good way from their neighbours', so logos and names
         * pass over and under each other as the globe turns. None passes right in front of Atlas.
         */
        fun latitude(index: Int, count: Int): Double {
            if (count <= 1) return 0.25
            // Steps round the heights that visit each once and are never small.
            var step = maxOf(1, (count * 0.382).roundToInt())
            while (gcd(step, count) > 1) step++
            val share = (index * step % count + 0.5) / count
            return if (share < ABOVE_SHARE) ABOVE_FROM + (ABOVE_TO - ABOVE_FROM) * share / ABOVE_SHARE
            else BELOW_FROM + (BELOW_TO - BELOW_FROM) * (share - ABOVE_SHARE) / (1 - ABOVE_SHARE)
        }

        tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    }
}

/**
 * How the globe is turned, and how it moves: it drifts on its own, follows a finger, coasts when let
 * go, and swings round to whatever is chosen.
 */
class AtlasSpin {
    /** Radians round. */
    var yaw = 0.0
        private set

    /** Radians tipped towards you. */
    var tip = RESTING_TIP
        private set

    /** 0 far away, 1 as usual, a little more with something chosen. */
    var zoom = 0.0
        private set

    // Starts small and spinning, and settles.
    private var yawSpeed = 3.2
    private var tipSpeed = 0.0
    private var zoomSpeed = 0.0
    private var target: Pair<Double, Double>? = null
    private var isHeld = false
    private var isClose = false
    private val restingZoom get() = if (isClose) 1.12 else 1.0

    /** Nothing left to do but drift. */
    val isSettled: Boolean
        get() {
            val arrived = target?.let { (toYaw, toTip) -> abs(toYaw - yaw) < 0.002 && abs(toTip - tip) < 0.002 } ?: true
            return arrived && !isHeld && abs(yawSpeed) <= DRIFT + 0.01 && abs(zoom - restingZoom) < 0.002
        }

    /** Brings [body] to the front, below Atlas rather than over it. Null lets go. */
    fun turnTo(body: AtlasGlobe.Body?) {
        isClose = body != null
        // The short way round.
        target = if (body?.kind is AtlasGlobe.Kind.Client) yaw + (-body.longitude - yaw).IEEErem(2 * PI) to 0.62 - body.latitude else null
    }

    fun drag(across: Double, down: Double) {
        isHeld = true
        target = null
        yaw += across
        tip = (tip + down).coerceIn(-FURTHEST_TIP, FURTHEST_TIP)
        yawSpeed = 0.0
        tipSpeed = 0.0
    }

    /** Let go, moving at these speeds in radians a second. */
    fun release(across: Double, down: Double) {
        isHeld = false
        yawSpeed = across.coerceIn(-9.0, 9.0)
        tipSpeed = down.coerceIn(-4.0, 4.0)
    }

    fun step(seconds: Double) {
        // After a pause it carries on from where it was, not from where it would have been.
        val dt = seconds.coerceIn(0.0, 1.0 / 20)
        zoomSpeed += (36 * (restingZoom - zoom) - 11 * zoomSpeed) * dt
        zoom += zoomSpeed * dt
        if (isHeld) return
        val target = target
        if (target != null) {
            yawSpeed += (30 * (target.first - yaw) - 10.5 * yawSpeed) * dt
            tipSpeed += (30 * (target.second - tip) - 10.5 * tipSpeed) * dt
        } else {
            // It stays put while something's chosen, so what you're reading about doesn't wander off.
            yawSpeed += ((if (isClose) 0.0 else DRIFT) - yawSpeed) * (1 - exp(-1.7 * dt))
            tipSpeed *= exp(-2.5 * dt)
            if (!isClose) tip += (RESTING_TIP - tip) * (1 - exp(-0.35 * dt))
        }
        yaw += yawSpeed * dt
        tip += tipSpeed * dt
        if (target == null) tip = tip.coerceIn(-FURTHEST_TIP, FURTHEST_TIP)
    }

    /** Straight to the end, for someone who has asked for less motion. */
    fun settle() {
        target?.let { yaw = it.first; tip = it.second }
        yawSpeed = 0.0
        tipSpeed = 0.0
        zoomSpeed = 0.0
        zoom = restingZoom
    }

    /**
     * Where a point on the globe is now. [lag] trails it, which bends the threads. The sources' ring
     * keeps its own [tip], steep enough that none ever crosses in front of Atlas.
     */
    fun turned(p: AtlasGlobe.Point, lag: Double = 0.0, tip: Double = this.tip): AtlasGlobe.Point {
        val sy = sin(yaw + lag)
        val cy = cos(yaw + lag)
        val x = p.x * cy + p.z * sy
        val z = p.z * cy - p.x * sy
        val st = sin(tip)
        val ct = cos(tip)
        return AtlasGlobe.Point(x, p.y * ct + z * st, z * ct - p.y * st)
    }

    companion object {
        private const val RESTING_TIP = 0.32
        private const val DRIFT = 0.09
        private const val FURTHEST_TIP = 1.8

        /** How much bigger something that near looks. */
        fun nearness(z: Double): Double = 2.6 / (2.6 - z)
    }
}

/**
 * Where an answer can come from, as a person would name it: the four tools, not the six kinds of
 * record. Wikis, tasks and documents are all kept in Foundry.
 */
enum class AtlasSource(val label: String, val covers: String, private vararg val types: String) {
    FOUNDRY("Foundry", "Each client\u2019s wiki, task board and documents.", "wiki", "page", "task", "document"),
    MEET("Google Meet", "What was said and agreed on calls.", "meeting"),
    SLACK("Slack", "Messages in each client\u2019s own channels.", "slack"),
    DRIVE("Google Drive", "Files in each client\u2019s Drive folder.", "drive");

    val key: String get() = name.lowercase()

    companion object {
        fun of(type: String): AtlasSource? = entries.firstOrNull { type in it.types }

        /** Foundry's list, in the app's order. A kind this version doesn't know is left off the picture. */
        fun read(types: List<String>): List<AtlasSource> = types.mapNotNull(::of).toSet().let { found -> entries.filter { it in found } }
    }
}
