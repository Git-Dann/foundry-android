package uk.co.gitwork.foundry.core.model

import uk.co.gitwork.foundry.core.text.CaselessOrder
import uk.co.gitwork.foundry.core.text.NaturalOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where everything goes on the picture of Atlas: Atlas in the middle, what it reads from round it,
 * and the clients it can answer about round those. The same picture every time for the same answer,
 * so people learn where things are. The iPhone app has the same sums.
 */
class AtlasMap private constructor(val nodes: List<Node>, /** Clients there wasn't room for. */ val left: Int) {
    sealed interface Kind {
        data object Atlas : Kind
        data class Source(val source: AtlasSource) : Kind
        data class Client(val client: AtlasDirectory.Client) : Kind
    }

    /** [x] and [y] are its centre, from the top left. [flow] is how much its line has carried in 4 weeks, 0 to 1, against the busiest. */
    data class Node(val id: String, val kind: Kind, val x: Double, val y: Double, val diameter: Double, val flow: Double)

    val atlas: Node get() = nodes.first()

    /**
     * Whether [node] stays lit while [selected] is chosen. Which client uses which source isn't
     * something Foundry says, except that a client has a Drive folder.
     */
    fun isJoined(node: Node, selected: String?): Boolean {
        val chosen = nodes.firstOrNull { it.id == selected } ?: return true
        if (node == chosen || node.kind == Kind.Atlas || chosen.kind == Kind.Atlas) return true
        val source = (node.kind as? Kind.Source ?: chosen.kind as? Kind.Source)?.source ?: return false
        val client = (node.kind as? Kind.Client ?: chosen.kind as? Kind.Client)?.client ?: return false
        return source != AtlasSource.DRIVE || client.linked
    }

    companion object {
        /** [spacing] is how far apart two clients' centres must be. */
        fun of(directory: AtlasDirectory, width: Double, height: Double, spacing: Double = 72.0, margin: Double = 42.0): AtlasMap {
            val cx = width / 2
            val cy = height / 2
            val scale = minOf(1.0, spacing / 72)
            val outerX = maxOf(1.0, cx - margin)
            val outerY = maxOf(1.0, cy - margin)
            // Never so close, in a short space, that a source sits on Atlas itself.
            val clear = (76 + 40) / 2 * scale + 6

            // The busiest get the places, then sit in name order, so one busy week doesn't reshuffle them.
            val room = maxOf(1, (around(outerX, outerY) / spacing).toInt())
            val shown = directory.clients
                .sortedWith(compareByDescending<AtlasDirectory.Client> { it.open + it.created + it.done }.thenBy(CaselessOrder) { it.name })
                .take(room).sortedWith(compareBy(NaturalOrder) { it.name })
            val busiest = maxOf(1, shown.maxOfOrNull { it.created + it.done } ?: 1).toDouble()
            val fullest = maxOf(1, shown.maxOfOrNull { it.open } ?: 1).toDouble()

            val nodes = buildList {
                add(Node("atlas", Kind.Atlas, cx, cy, 76 * scale, 1.0))
                val sources = AtlasSource.read(directory.sources)
                sources.zip(ring(sources.size, maxOf(clear, outerX * 0.5), maxOf(clear, outerY * 0.44))).forEach { (source, at) ->
                    val (x, y) = at
                    add(Node("source:${source.key}", Kind.Source(source), cx + x, cy + y, 40 * scale, 0.5))
                }
                // Half a step on, so the clients' lines pass between the sources, not through them.
                shown.zip(ring(shown.size, outerX, outerY, from = 0.5)).forEach { (client, at) ->
                    val (x, y) = at
                    // By area, not width: twice the work looks twice as big.
                    val size = 30 + 20 * sqrt(client.open / fullest)
                    add(Node("client:${client.slug}", Kind.Client(client), cx + x, cy + y, size * scale, (client.created + client.done) / busiest))
                }
            }
            return AtlasMap(nodes, directory.clients.size - shown.size)
        }

        /** [count] points an equal walk apart round an ellipse, clockwise from the top; [from] starts part of a step on. */
        internal fun ring(count: Int, rx: Double, ry: Double, from: Double = 0.0): List<Pair<Double, Double>> {
            val steps = 720
            fun point(step: Int): Pair<Double, Double> {
                val angle = step.toDouble() / steps * 2 * PI - PI / 2
                return cos(angle) * rx to sin(angle) * ry
            }
            val whole = around(rx, ry)
            var walked = 0.0
            return buildList {
                for (step in 0 until steps) {
                    if (size == count) break
                    val here = point(step)
                    val next = point(step + 1)
                    if (walked >= whole * (size + from) / count - 0.000_001) add(here)
                    walked += hypot(next.first - here.first, next.second - here.second)
                }
            }
        }

        private fun around(rx: Double, ry: Double): Double {
            val h = (rx - ry).pow(2) / (rx + ry).pow(2)
            return PI * (rx + ry) * (1 + 3 * h / (10 + sqrt(4 - 3 * h)))
        }
    }
}

/** What an answer can be drawn from, as Foundry names it. */
enum class AtlasSource(val label: String, val covers: String) {
    MEETING("Calls", "What was said and agreed on calls."),
    WIKI("Wiki", "Each client\u2019s wiki and its pages."),
    TASK("Tasks", "The task boards and what\u2019s on them."),
    DOCUMENT("Docs", "Proposals, contracts and other documents."),
    SLACK("Slack", "Messages in each client\u2019s own channels."),
    DRIVE("Drive", "Files in each client\u2019s Drive folder.");

    val key: String get() = name.lowercase()

    companion object {
        /**
         * Foundry's list, in the app's order. A wiki's text pages are part of the wiki to a reader,
         * and a source this version doesn't know is left off the picture.
         */
        fun read(names: List<String>): List<AtlasSource> = entries.filter { it.key in names || (it == WIKI && "page" in names) }
    }
}
