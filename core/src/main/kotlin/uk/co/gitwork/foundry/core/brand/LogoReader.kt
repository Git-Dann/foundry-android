package uk.co.gitwork.foundry.core.brand

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Colours read from a logo, as 0xAARRGGBB. */
data class LogoColours(
    /** The colour at its corners when they're solid: a filled square, which fills whatever shape it's shown in. */
    val background: Int?,
    /** The strongest colour that clearly isn't the background. */
    val accent: Int?,
)

/** A fraction of the picture, 0 to 1. */
data class Crop(val left: Double, val top: Double, val right: Double, val bottom: Double)

/**
 * Reads a small square copy of a logo ([side]² pixels, 0xAARRGGBB). Client logos arrive as filled
 * squares, badges in white frames, rounded badges on clear margins and bare wordmarks; this tells
 * them apart, so a badge fills its shape and only a bare mark gets a margin.
 */
class LogoReader(private val pixels: IntArray, private val side: Int) {
    private class Rgba(argb: Int) {
        val a = (argb ushr 24) / 255.0
        val r = (argb shr 16 and 255) / 255.0
        val g = (argb shr 8 and 255) / 255.0
        val b = (argb and 255) / 255.0
        fun distance(o: Rgba) = abs(r - o.r) + abs(g - o.g) + abs(b - o.b)
    }

    private fun at(x: Int, y: Int) = Rgba(pixels[y * side + x])
    private val corners = listOf(at(0, 0), at(side - 1, 0), at(0, side - 1), at(side - 1, side - 1))

    /** Where the badge is, when the logo is a filled badge inside a plain or clear frame; else null. */
    fun badge(): Crop? {
        val clear = corners.all { it.a < 0.95 }
        val solid = corners.all { it.a > 0.95 && it.distance(corners[0]) < 0.12 }
        if (!clear && !solid) return null
        val frame = corners[0]
        fun isFrame(p: Rgba) = if (clear) p.a < 0.9 else p.distance(frame) < 0.25

        var minX = side; var minY = side; var maxX = -1; var maxY = -1
        for (y in 0 until side) for (x in 0 until side) if (!isFrame(at(x, y))) {
            minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
        }
        val width = maxX - minX + 1
        val height = maxY - minY + 1
        if (maxX < 0 || width < side * 2 / 5 || height < side * 2 / 5) return null
        // A clear edge counts however thin: a rounded logo that nearly fills its picture has one.
        if (!clear && width >= side - 2 && height >= side - 2) return null
        if (width.toDouble() / height !in 0.8..1.25) return null

        // Solid just inside each corner: a badge, rounded or not. A mark or a circle shows the frame there.
        val dx = max(1, width / 8)
        val dy = max(1, height / 8)
        val inner = listOf(at(minX + dx, minY + dy), at(maxX - dx, minY + dy), at(minX + dx, maxY - dy), at(maxX - dx, maxY - dy))
        if (!inner.all { it.a > 0.95 && !isFrame(it) && (clear || it.distance(frame) > 0.3) }) return null

        // How far in along the diagonal the badge starts, so none of the frame is left at its corners.
        var step = 0
        while (step < min(width, height) / 6 && listOf(
                at(minX + step, minY + step), at(maxX - step, minY + step), at(minX + step, maxY - step), at(maxX - step, maxY - step),
            ).any(::isFrame)
        ) step += 1
        val trim = if (step == 0) 0.015 else (step + 1).toDouble() / min(width, height)
        val s = side.toDouble()
        return Crop(
            (minX + width * trim) / s, (minY + height * trim) / s,
            (maxX + 1 - width * trim) / s, (maxY + 1 - height * trim) / s,
        )
    }

    /** [ratio] is the real picture's width over its height: a wide one only fills on a single colour. */
    fun colours(ratio: Double): LogoColours {
        val opaque = corners.all { it.a > 0.95 }
        val agree = corners.all { it.distance(corners[0]) < 0.12 }
        val background = if (opaque && (agree || ratio in 0.8..1.25)) {
            argb(corners.sumOf { it.r } / 4, corners.sumOf { it.g } / 4, corners.sumOf { it.b } / 4)
        } else null

        var best: Rgba? = null
        var bestScore = 0.25
        for (y in 0 until side) for (x in 0 until side) {
            val p = at(x, y)
            if (p.a <= 0.9 || p.distance(corners[0]) <= 0.45 && opaque) continue
            val high = maxOf(p.r, p.g, p.b)
            val low = minOf(p.r, p.g, p.b)
            val score = (if (high == 0.0) 0.0 else (high - low) / high) * (0.4 + high)
            if (score > bestScore) { bestScore = score; best = p }
        }
        return LogoColours(background, best?.let { argb(it.r, it.g, it.b) })
    }

    private fun argb(r: Double, g: Double, b: Double) =
        0xFF shl 24 or ((r * 255).toInt() shl 16) or ((g * 255).toInt() shl 8) or (b * 255).toInt()
}

object BrandColours {
    const val GITWORK_BLUE = 0xFF1D4ED8.toInt()
    private const val GRAPHITE = 0xFF5C5E66.toInt()
    private val people = intArrayOf(0x1D4ED8, 0x0E7490, 0x7C3AED, 0xBE185D, 0xB45309, 0x15803D, 0x4338CA, 0x0F766E)

    /** `#RRGGBB` (or `RRGGBB`, or `#RGB`) as a colour. */
    fun parse(hex: String?): Int? {
        var digits = hex?.trim()?.removePrefix("#") ?: return null
        if (digits.length == 3) digits = digits.map { "$it$it" }.joinToString("")
        return digits.takeIf { it.length == 6 }?.toIntOrNull(16)?.let { 0xFF shl 24 or it }
    }

    /** Stable per name, so a person keeps their colour everywhere. */
    fun forName(name: String): Int {
        val hash = name.codePoints().toArray().fold(5381u) { sum, c -> sum * 33u + c.toUInt() }
        return 0xFF shl 24 or people[(hash % people.size.toUInt()).toInt()]
    }

    /**
     * The colour a client's pages are built from. The logo's own background leads; white or black
     * says nothing about the brand, so then its accent does; a grey logo gives graphite.
     */
    fun seed(logo: LogoColours?, brandHex: String?, name: String): Int = when {
        logo?.background != null && !isNeutral(logo.background) -> logo.background
        logo?.accent != null && !isNeutral(logo.accent) -> logo.accent
        else -> parse(brandHex)?.takeIf { !isNeutral(it) } ?: if (logo != null) GRAPHITE else forName(name)
    }

    fun isNeutral(colour: Int): Boolean {
        val channels = listOf(colour shr 16 and 255, colour shr 8 and 255, colour and 255)
        val high = channels.max() / 255.0
        val low = channels.min() / 255.0
        return high < 0.12 || (high - low) / high < 0.18
    }
}

/** Up to two initials, or "?" for no name at all. */
fun initials(name: String): String =
    name.split(Regex("[\\s@.]+")).filter { it.isNotEmpty() }.take(2)
        .joinToString("") { String(Character.toChars(it.codePointAt(0))).uppercase() }.ifEmpty { "?" }
