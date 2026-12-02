package com.subhashh.lumen.data.edit

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Light's Auto: settings from the photo's own brightness. Brings the middle of the histogram to
 * mid grey, pulls back highlights that are about to clip, opens up crushed shadows, and stretches
 * a flat photo out to its ends. Plain Kotlin; the histogram comes from [histogram].
 */
object AutoLight {

    /** Light's sliders for a photo with luminance [histogram] (256 bins, sRGB-encoded). */
    fun of(histogram: IntArray): Map<Adjustment, Float> {
        val total = histogram.sum()
        if (total == 0) return emptyMap()
        fun percentile(q: Double): Float {
            val target = q * total
            var seen = 0L
            for (i in histogram.indices) {
                seen += histogram[i]
                if (seen >= target) return i / 255f
            }
            return 1f
        }
        val low = percentile(0.01)
        val middle = percentile(0.5)
        val high = percentile(0.99)

        // Exposure: two stops at ±1, so stops / 2.
        val stops = log2(EditColor.toLinear(MidGrey) / max(EditColor.toLinear(middle), 1e-3f)).coerceIn(-1.5f, 1.5f)
        val out = mutableMapOf(Adjustment.Exposure to stops / 2f)
        if (high > 0.95f) out[Adjustment.Highlights] = -min(0.6f, (high - 0.9f) * 4f)
        if (low < 0.05f) out[Adjustment.Shadows] = min(0.5f, (0.08f - low) * 5f)
        if (high < 0.9f) out[Adjustment.Whites] = min(0.5f, (0.95f - high) * 2f)
        if (low > 0.06f) out[Adjustment.Blacks] = -min(0.5f, (low - 0.02f) * 3f)
        // Whole hundredths, like the sliders show; anything that rounds to 0 is left alone.
        return out.mapValues { (it.value * 100f).roundToInt() / 100f }.filterValues { it != 0f }
    }

    /** Luminance histogram (256 bins of sRGB-encoded luminance) of opaque ARGB [pixels]. */
    fun histogram(pixels: IntArray): IntArray {
        val bins = IntArray(256)
        for (c in pixels) {
            if (c ushr 24 == 0) continue
            val l = EditColor.Rec709R * ((c shr 16) and 0xFF) + EditColor.Rec709G * ((c shr 8) and 0xFF) + EditColor.Rec709B * (c and 0xFF)
            bins[min(255, max(0, l.roundToInt()))]++
        }
        return bins
    }

    private fun log2(x: Float) = (ln(x.toDouble()) / ln(2.0)).toFloat()

    private const val MidGrey = 0.46f
}
