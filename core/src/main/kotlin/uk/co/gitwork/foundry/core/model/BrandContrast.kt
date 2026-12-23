package uk.co.gitwork.foundry.core.model

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Keeps a business's colour legible as text: mixes it towards black (light mode) or white (dark
 * mode) in small steps until it reaches WCAG's 4.5:1 against the background. A colour that's
 * already legible comes back unchanged. Colours are `0xRRGGBB`.
 */
object BrandContrast {
    fun legible(rgb: Int, onDark: Boolean): Int {
        var mix = 0.0
        var candidate = rgb
        while (mix <= 1) {
            candidate = blend(rgb, with = if (onDark) 0xFFFFFF else 0x000000, amount = mix)
            val luminance = luminance(candidate)
            val ratio = if (onDark) (luminance + 0.05) / 0.05 else 1.05 / (luminance + 0.05)
            if (ratio >= 4.5) return candidate
            mix += 0.05
        }
        return candidate
    }

    internal fun blend(a: Int, with: Int, amount: Double): Int {
        fun channel(shift: Int): Int {
            val x = ((a shr shift) and 0xFF).toDouble()
            val y = ((with shr shift) and 0xFF).toDouble()
            return (x + (y - x) * amount).roundToInt() shl shift
        }
        return channel(16) or channel(8) or channel(0)
    }

    fun luminance(rgb: Int): Double {
        fun linear(shift: Int): Double {
            val c = ((rgb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }
}
