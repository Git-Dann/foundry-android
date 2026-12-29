package uk.co.gitwork.foundry.atlas

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import uk.co.gitwork.foundry.core.model.AtlasGlobe
import uk.co.gitwork.foundry.core.model.AtlasSpin
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What everything on the globe is drawn with, kept from one picture to the next. */
class AtlasInk(
    /** The page's own colour, which things further back fade into. */
    val page: Color,
    val words: Color,
    val line: Color,
    val isDark: Boolean,
    val tints: Map<String, Color>,
    /** Each logo as it was last drawn, and each name once measured. */
    val pictures: Map<String, GraphicsLayer>,
    val names: Map<String, TextLayoutResult>,
)

/**
 * One picture of the globe: where everything has got to, and how it's drawn. Things behind Atlas go
 * down first, then Atlas, then things in front. Everything is in pixels.
 */
class AtlasPicture(
    private val globe: AtlasGlobe,
    private val spin: AtlasSpin,
    size: Size,
    private val selected: String?,
    private val isPreview: Boolean,
    density: Density,
) {
    private class Spot(val at: Offset, val z: Double, val near: Double)

    private val dp = density.density
    private val scale = dp * if (isPreview) 0.62f else 1f
    private val page = Rect(Offset.Zero, size)
    val centre = page.center + Offset(0f, if (isPreview) 10 * dp else -6 * dp)
    private val across = (minOf(page.width / 2 - (if (isPreview) 40 else 54) * dp, page.height / 2 - 24 * dp, 230 * dp).coerceAtLeast(1f) * spin.zoom).toFloat()

    // Taller than it's wide on a phone, so the page is used.
    private val down = maxOf(across, minOf(across * 1.42f, (page.height / 2 - 84 * dp) * spin.zoom.toFloat()))
    val core = 92 * scale * spin.zoom.coerceAtLeast(0.01).toFloat()

    private fun spot(point: AtlasGlobe.Point, out: Double = 1.0, lag: Double = 0.0, tip: Double = spin.tip): Spot {
        val turned = spin.turned(point, lag, tip)
        val near = AtlasSpin.nearness(turned.z * out)
        return Spot(centre + Offset((turned.x * out * near).toFloat() * across, (turned.y * out * near).toFloat() * down), turned.z, near)
    }

    private fun spot(body: AtlasGlobe.Body) = if (body.kind is AtlasGlobe.Kind.Client) spot(body.at) else spot(body.at, INNER, tip = RING_TIP)

    private fun diameter(body: AtlasGlobe.Body, spot: Spot): Float {
        // More clients, a little smaller, so they don't stand in front of one another.
        val base = if (body.kind is AtlasGlobe.Kind.Client) (34 + 28 * body.size) * (if (globe.clients.size > 24) 0.62 else if (globe.clients.size > 12) 0.76 else 1.0) else 38.0
        return (base * spot.near * if (body.id == selected) 1.18 else 1.0).toFloat() * scale
    }

    private val shown = (spin.zoom * 1.2).coerceIn(0.0, 1.0).toFloat()

    /** Dim at the back, clear at the front, and out of the way when something else is chosen. */
    private fun strength(body: AtlasGlobe.Body, spot: Spot): Float =
        ((0.3 + 0.7 * ((spot.z + 0.9) / 1.3).coerceIn(0.0, 1.0)) * if (globe.isLit(body, selected)) 1.0 else 0.42).toFloat() * shown

    private fun square(centre: Offset, side: Float) = Rect(centre - Offset(side / 2, side / 2), Size(side, side))

    private fun outline(body: AtlasGlobe.Body, box: Rect) = Path().apply {
        if (body.kind is AtlasGlobe.Kind.Client) addOval(box) else addRoundRect(RoundRect(box, CornerRadius(box.width * 0.27f)))
    }

    private fun nameSize(body: AtlasGlobe.Body, spot: Spot) = if (body.kind is AtlasGlobe.Kind.Client) (11.5 + 1.5 * spot.near).toFloat() / NAME_SIZE else 11f / NAME_SIZE

    /** Where a name goes: under its picture, and kept whole at the edge of the page. */
    private fun nameBox(body: AtlasGlobe.Body, spot: Spot, name: TextLayoutResult): Rect {
        val grown = nameSize(body, spot)
        val width = name.size.width * grown
        val half = width / 2 + 8 * dp
        val x = if (half * 2 > page.width) page.center.x else spot.at.x.coerceIn(page.left + half, page.right - half)
        return Rect(Offset(x - width / 2, spot.at.y + diameter(body, spot) / 2 + (if (body.id == selected) 8 else 4) * dp), Size(width, name.size.height * grown))
    }

    /** The names with room to be read, nearest first. A name gives way to a nearer name or picture. */
    fun readable(names: Map<String, TextLayoutResult>): Set<String> {
        if (isPreview) return emptySet()
        val all = (globe.clients + globe.sources).map { it to spot(it) }.sortedByDescending { if (it.first.id == selected) 9.0 else it.second.z }
        val pictures = all.filter { it.second.z > -0.95 }.map { (body, spot) -> body.id to square(spot.at, diameter(body, spot)) }
        val taken = mutableListOf(square(centre, core))
        return buildSet {
            for ((body, spot) in all) {
                val name = names[body.id] ?: continue
                if (body.id != selected && spot.z <= if (body.kind is AtlasGlobe.Kind.Client) 0.05 else 0.3) continue
                val box = nameBox(body, spot, name).inflate(3 * dp)
                if (taken.any(box::overlaps) || pictures.any { it.first != body.id && it.second.overlaps(box) }) continue
                add(body.id)
                taken += box
            }
        }
    }

    /** What's under a finger, the nearest to you first. */
    fun bodyAt(point: Offset): String? = (globe.clients + globe.sources).map { it to spot(it) }
        .filter { (body, spot) -> spot.z > -0.45 && (point - spot.at).getDistance() < maxOf(26 * dp, diameter(body, spot) / 2 + 8 * dp) }
        .maxByOrNull { it.second.z }?.first?.id

    /** [names] is how clearly each one shows, 0 to 1. */
    fun draw(scope: DrawScope, ink: AtlasInk, names: Map<String, Float>, front: Boolean) = with(scope) {
        ring(front, ink)
        fun part(bodies: List<AtlasGlobe.Body>) = bodies.map { it to spot(it) }.filter { (it.second.z >= 0) == front }.sortedBy { it.second.z }
        val clients = part(globe.clients)
        clients.forEach { (body, spot) -> thread(body, spot, ink) }
        (part(globe.sources) + clients).forEach { (body, spot) -> place(body, spot, ink, names[body.id] ?: 0f) }
    }

    /** The path the sources take. */
    private fun DrawScope.ring(front: Boolean, ink: AtlasInk) {
        if (globe.sources.isEmpty()) return
        val path = Path()
        var isDrawing = false
        for (step in 0..120) {
            val angle = step / 120.0 * 2 * PI
            val spot = spot(AtlasGlobe.Point(sin(angle), 0.0, cos(angle)), INNER, tip = RING_TIP)
            if ((spot.z >= 0) != front) { isDrawing = false; continue }
            if (isDrawing) path.lineTo(spot.at.x, spot.at.y) else path.moveTo(spot.at.x, spot.at.y)
            isDrawing = true
        }
        drawPath(path, ink.line.copy(alpha = (if (front) 0.6f else 0.3f) * shown), style = Stroke(dp))
    }

    /** From Atlas out to a client, bent as if by the turn, and heavier the more has happened lately. */
    private fun DrawScope.thread(body: AtlasGlobe.Body, end: Spot, ink: AtlasInk) {
        val tint = ink.tints[body.id] ?: ink.line
        val isChosen = body.id == selected
        val bend = spot(body.at, 0.62, -0.5).at
        val path = Path().apply { moveTo(centre.x, centre.y); quadraticTo(bend.x, bend.y, end.at.x, end.at.y) }
        drawPath(
            path, Brush.linearGradient(listOf(tint.copy(alpha = 0f), tint.copy(alpha = (if (isChosen) 1f else 0.55f) * strength(body, end))), centre, end.at),
            style = Stroke(((1 + 2 * body.flow) * if (isChosen) 1.5 else 1.0).toFloat() * scale, cap = StrokeCap.Round),
        )
    }

    /** Its picture, faded into the page by how far back it is, but solid: nothing shows through it. */
    private fun DrawScope.place(body: AtlasGlobe.Body, spot: Spot, ink: AtlasInk, name: Float) {
        val side = diameter(body, spot)
        val box = square(spot.at, side)
        val strength = strength(body, spot)
        // A soft shadow on the ones in front.
        if (spot.z > -0.2) {
            val under = spot.at + Offset(0f, side * 0.07f)
            val reach = side * 0.66f
            drawCircle(Brush.radialGradient(0.62f to Color.Black.copy(alpha = 0.22f * strength), 1f to Color.Transparent, center = under, radius = reach), reach, under)
        }
        drawPath(outline(body, box), ink.page.copy(alpha = shown))
        ink.pictures[body.id]?.takeIf { it.size.width > 0 }?.let { picture ->
            val grown = side / picture.size.width
            picture.alpha = strength
            // Out of focus at the back, as a camera would see it.
            val blur = if (spot.z < -0.3 && !isPreview) ((-0.3 - spot.z) * 2.2 * dp / grown).toFloat() else 0f
            picture.renderEffect = if (blur > 0.5f) BlurEffect(blur, blur, TileMode.Decal) else null
            withTransform({ translate(box.left, box.top); scale(grown, grown, Offset.Zero) }) { drawLayer(picture) }
        }
        if (body.id == selected) drawPath(outline(body, box.inflate(4 * dp)), ink.tints[body.id] ?: ink.words, style = Stroke(2.5f * dp))
        val words = ink.names[body.id]
        if (words != null && name * strength > 0.02f) {
            val at = nameBox(body, spot, words)
            val grown = nameSize(body, spot)
            withTransform({ translate(at.left, at.top); scale(grown, grown, Offset.Zero) }) { drawText(words, ink.words, alpha = name * strength) }
        }
    }

    companion object {
        /** Where the sources circle, against the clients' 1. */
        private const val INNER = 0.6
        private const val RING_TIP = 0.48

        /** Names are measured once at this, and grow with how near they are. */
        const val NAME_SIZE = 13f
        val pictureSize = 88.dp
    }
}
