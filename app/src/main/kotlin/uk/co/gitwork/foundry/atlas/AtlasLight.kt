package uk.co.gitwork.foundry.atlas

import android.animation.ValueAnimator
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Atlas's own mark: a dark globe with dawn along its horizon, the same as on the iPhone, where it's
 * a ball of the system's glass. Here the bending is worked out: near its edge a glass ball shows what
 * is further in, so the light runs round the rim. While Atlas is thinking its outline swells into one
 * of Material's scallops and back, as Material's loading indicator does. Grey and still while the Work Mac is away.
 */
class AtlasLight {
    private val outline = Path()
    private val grey = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    private val plain = android.graphics.Paint()

    private val points = FloatArray(SPOKES * RINGS * 2)
    private val colours = IntArray(SPOKES * RINGS)
    private val light = IntArray(SHADES)
    private val edges = DoubleArray(ACROSS + 1)
    private var lightIs: Color? = Color.Unspecified

    /** [turn] is in radians, and [tint] is the chosen client's colour, which the light takes on. */
    fun draw(scope: DrawScope, centre: Offset, diameter: Float, time: Double, turn: Double, isOnline: Boolean, tint: Color? = null, isThinking: Boolean = false) = with(scope) {
        if (diameter < 1f) return@with
        val r = diameter / 2
        val swell = if (isThinking) SCALLOP * (0.5 - 0.5 * cos(time)) else 0.0
        val spin = time * 0.35
        fun radius(angle: Double) = r * (1 - swell * (1 - cos(SCALLOPS * (angle - spin))) / 2).toFloat()
        outline.rewind()
        for (step in 0 until OUTLINE) {
            val angle = step * 2 * PI / OUTLINE
            val out = radius(angle)
            val x = centre.x + out * cos(angle).toFloat()
            val y = centre.y + out * sin(angle).toFloat()
            if (step == 0) outline.moveTo(x, y) else outline.lineTo(x, y)
        }
        outline.close()
        fun ball() = clipPath(outline) {
            dawn(centre, ::radius, time, turn, if (isOnline) 1.0 else 0.5, tint)
            lines(centre, r, turn)
            // The window it catches.
            withTransform({ translate(centre.x, centre.y - r * 0.62f); scale(1.3f, 0.5f, Offset.Zero) }) {
                drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = 0.22f), 1f to Color.Transparent, center = Offset.Zero, radius = r * 0.6f), r * 0.6f, Offset.Zero)
            }
        }
        if (isOnline) ball() else drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(centre, r * 1.2f), grey)
            ball()
            canvas.restore()
        }
        drawPath(
            outline, Brush.verticalGradient(0f to Color.White.copy(alpha = 0.20f), 0.55f to Color.White.copy(alpha = 0.55f), 1f to Color.White.copy(alpha = 0.30f), startY = centre.y - r, endY = centre.y + r),
            style = Stroke(maxOf(0.5f, diameter * 0.007f)),
        )
    }

    /** The horizon seen through the ball: a mesh of rings, each point taking the colour of where the glass sends the eye. */
    private fun DrawScope.dawn(centre: Offset, radius: (Double) -> Float, time: Double, turn: Double, strength: Double, tint: Color?) {
        if (tint != lightIs) shades(tint)
        for (index in 0..ACROSS) {
            val x = index / ACROSS.toDouble()
            // Arched, as a horizon is from high up, with a slow swell along it.
            edges[index] = 0.50 + 0.14 * (2 * x - 1).pow(2) + 0.05 * sin(x * 5.2 + 0.6 + turn + time * 0.4) + 0.012 * sin(x * 9 - time * 0.6)
        }
        for (ring in 0 until RINGS) {
            val out = RING[ring]
            // Straight through the middle; past the shoulder it folds back towards the centre, all the way at the rim.
            val folded = ((out - SHOULDER) / (1 - SHOULDER)).coerceIn(0.0, 1.0)
            val seen = if (out < SHOULDER) out else SHOULDER - (SHOULDER - DEEPEST) * folded * folded
            for (spoke in 0 until SPOKES) {
                val at = ring * SPOKES + spoke
                val angle = spoke * 2 * PI / (SPOKES - 1)
                val x = cos(angle)
                val y = sin(angle)
                val reach = radius(angle) * (out * 1.02).toFloat()
                points[at * 2] = centre.x + reach * x.toFloat()
                points[at * 2 + 1] = centre.y + reach * y.toFloat()
                colours[at] = shade(0.5 + x * seen / 2.2, 0.5 + y * seen / 2.2, strength)
            }
        }
        drawIntoCanvas {
            it.nativeCanvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, points.size, points, 0, null, 0, colours, 0, TRIANGLES, 0, TRIANGLES.size, plain)
        }
    }

    private fun shade(x: Double, y: Double, strength: Double): Int {
        val across = x * ACROSS
        val column = across.toInt().coerceIn(0, ACROSS - 1)
        val share = across - column
        val edge = edges[column] + (edges[column + 1] - edges[column]) * share
        val arch = ARCH[column] + (ARCH[column + 1] - ARCH[column]) * share
        val down = (y - edge) / if (y < edge) 0.7 else 0.35 + 0.65 * arch
        val index = ((down - BANDS.first()) / (BANDS.last() - BANDS.first()) * (SHADES - 1)).toInt()
        return if (index !in 0 until SHADES) INK.toArgb() else mix(INK.toArgb(), light[index], (GONE[column] * strength).toFloat())
    }

    /** Every colour from the crisp edge down to the dark, worked out once for each tint. */
    private fun shades(tint: Color?) {
        lightIs = tint
        val under = tint?.let { lerp(it, Color.White, 0.35f) } ?: CYAN
        val low = tint?.let { lerp(it, VIOLET, 0.5f) } ?: VIOLET
        val colours = listOf(
            INK, Color(0xFF6B3617), Color(0xFFFFF7D6), lerp(under, Color.White, 0.45f), lerp(under, INK, 0.05f), lerp(tint ?: BLUE, INK, 0.10f), lerp(low, INK, 0.40f), INK,
        )
        for (index in 0 until SHADES) {
            val down = BANDS.first() + (BANDS.last() - BANDS.first()) * index / (SHADES - 1)
            val band = BANDS.indexOfLast { it <= down }.coerceIn(0, BANDS.size - 2)
            val share = ((down - BANDS[band]) / (BANDS[band + 1] - BANDS[band])).toFloat()
            light[index] = lerp(colours[band], colours[band + 1], share * share * (3 - 2 * share)).toArgb()
        }
    }

    /** Meridians on the near side, faint, brightest where the horizon crosses them, and gone before the edge bends them. */
    private fun DrawScope.lines(centre: Offset, r: Float, turn: Double) = withTransform({ translate(centre.x, centre.y); rotate(-17f, Offset.Zero) }) {
        if (r < 20.dp.toPx()) return@withTransform
        for (index in 0 until 10) {
            val angle = (index / 10.0 * 2 * PI + turn).IEEErem(2 * PI)
            if (abs(angle) >= PI / 2) continue
            val near = cos(angle).toFloat()
            val wide = abs(sin(angle).toFloat()) * r * 0.92f
            val brush = Brush.verticalGradient(
                0.08f to Color.Transparent, 0.28f to Color.White.copy(alpha = 0.16f * near), 0.48f to Color.White.copy(alpha = 0.42f * near), 0.62f to Color.White.copy(alpha = 0.16f * near), 0.88f to Color.Transparent,
                startY = -r, endY = r,
            )
            drawArc(brush, if (angle < 0) 90f else -90f, 180f, false, Offset(-wide, -r), Size(maxOf(0.5f, wide * 2), r * 2), style = Stroke(maxOf(1f, r * 0.018f) * (0.6f + 0.5f * near)))
        }
    }

    companion object {
        private val INK = Color(0xFF1A1D26)
        val BLUE = Color(0xFF1F5CFF)
        val CYAN = Color(0xFF29DBFA)
        val VIOLET = Color(0xFF754DFF)

        /** How far below the edge each colour sits, close together where it's crisp and further apart where it melts. */
        private val BANDS = doubleArrayOf(-0.10, -0.035, 0.0, 0.04, 0.09, 0.17, 0.26, 0.40)
        private const val SHADES = 512
        private const val ACROSS = 128
        private val ARCH = DoubleArray(ACROSS + 1) { sin(it / ACROSS.toDouble() * PI).coerceAtLeast(0.0) }

        /** The light is gone before it reaches either side. */
        private val GONE = DoubleArray(ACROSS + 1) { ARCH[it].pow(0.7) }

        private const val SCALLOPS = 9
        private const val SCALLOP = 0.13
        private const val OUTLINE = 240

        /** Where the glass starts to fold, and how far in it sees from its very edge. */
        private const val SHOULDER = 0.76
        private const val DEEPEST = 0.14

        private const val SPOKES = 145
        private const val RINGS = 72

        /** Close together near the edge, where the light changes fastest. */
        private val RING = DoubleArray(RINGS) { 1 - (1 - it / (RINGS - 1.0)).pow(1.4) }
        private val TRIANGLES = ShortArray((SPOKES - 1) * (RINGS - 1) * 6).also { all ->
            var next = 0
            for (ring in 0 until RINGS - 1) for (spoke in 0 until SPOKES - 1) {
                val a = ring * SPOKES + spoke
                for (corner in intArrayOf(a, a + 1, a + SPOKES, a + 1, a + SPOKES + 1, a + SPOKES)) all[next++] = corner.toShort()
            }
        }

        private fun mix(from: Int, to: Int, share: Float): Int {
            fun part(shift: Int): Int {
                val a = from ushr shift and 0xFF
                return (a + ((to ushr shift and 0xFF) - a) * share).toInt() shl shift
            }
            return 0xFF shl 24 or part(16) or part(8) or part(0)
        }

        /** The light it throws on the page behind it: soft, and gone before anything has an edge. */
        fun glow(scope: DrawScope, centre: Offset, diameter: Float, isDark: Boolean, tint: Color?) = with(scope) {
            val strength = if (isDark) 0.26f else 0.13f
            listOf(Triple(-0.55f, 0.35f, tint ?: CYAN), Triple(0f, 0.55f, tint ?: BLUE), Triple(0.6f, 0.25f, tint?.let { lerp(it, VIOLET, 0.4f) } ?: VIOLET)).forEach { (x, y, colour) ->
                val at = centre + Offset(x, y) * diameter
                val radius = diameter * 1.7f
                drawCircle(Brush.radialGradient(0f to colour.copy(alpha = strength), 0.4f to colour.copy(alpha = strength * 0.4f), 1f to colour.copy(alpha = 0f), center = at, radius = radius), radius, at)
            }
        }
    }
}

/** Off when the phone's own animations are. */
internal fun hasMotion() = ValueAnimator.areAnimatorsEnabled()

/** The mark at the size of an icon. [isLive] while it thinks, where a spinner would be. */
@Composable
fun AtlasMark(modifier: Modifier = Modifier, size: Dp = 24.dp, isLive: Boolean = false, isOnline: Boolean = true) {
    val light = remember { AtlasLight() }
    var time by remember { mutableDoubleStateOf(0.0) }
    if (isLive && remember { hasMotion() }) LaunchedEffect(Unit) {
        val start = withInfiniteAnimationFrameNanos { it }
        // Quicker than on the globe, as it stands for something being done.
        while (true) withInfiniteAnimationFrameNanos { time = (it - start) / 1e9 * 3 }
    }
    Canvas(modifier.size(size)) { light.draw(this, center, this.size.minDimension, time, time * 0.6, isOnline, isThinking = isLive) }
}
