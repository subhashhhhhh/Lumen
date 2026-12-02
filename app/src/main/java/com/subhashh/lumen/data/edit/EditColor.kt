package com.subhashh.lumen.data.edit

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * What the sliders, curves and Colour Mixer do to one pixel, in plain Kotlin. The GPU shader
 * (gl/EditProgram) does exactly this, with the same constants; this copy is for tests and for
 * the CPU fallback. Local effects (Clarity, Texture, Sharpen, Noise Reduction, Grain) and the
 * vignette depend on neighbours or position, so they're only in the shader.
 *
 * Order: white balance and exposure in linear light; tone (highlights, shadows, whites, blacks,
 * contrast, brilliance) on luminance, keeping each colour's hue; then on sRGB-encoded values:
 * curves, vibrance and saturation, the Colour Mixer, and the look's colour matrix.
 */
object EditColor {

    /** The numbers [pixel] works from, made once per edit. */
    class Params(
        /** Linear gains for red, green and blue: white balance and exposure together. */
        val gain: FloatArray,
        val highlights: Float,
        val shadows: Float,
        val whites: Float,
        val blacks: Float,
        val contrast: Float,
        val brilliance: Float,
        val vibrance: Float,
        val saturation: Float,
        /** Per band (see [ColorBand]): hue shift, saturation and luminance, -1 to 1; 24 values. */
        val mixer: FloatArray,
        /** Red, green and blue curve tables ([ToneCurve.tables]), or null. */
        val curves: Array<FloatArray>?,
        /** The older Brightness slider's 4×5 matrix ([PhotoEdit.colorMatrix]), or null. */
        val matrix: FloatArray?,
        /** The filter's colour table ([Looks.table]), or null. */
        val look: FloatArray? = null,
        /** How much of the filter, 0 to 1. */
        val lookStrength: Float = 1f,
    ) {
        val hasTone get() = highlights != 0f || shadows != 0f || whites != 0f || blacks != 0f || contrast != 0f || brilliance != 0f
        val hasMixer get() = mixer.any { it != 0f }
    }

    fun params(edit: PhotoEdit): Params {
        val exposure = 2f.pow(2f * edit.level(Adjustment.Exposure))
        val warmth = edit.level(Adjustment.Warmth)
        val tint = edit.level(Adjustment.Tint)
        val gain = floatArrayOf(
            exposure * 2f.pow(WarmthStops * warmth + TintStops / 2 * tint),
            exposure * 2f.pow(-TintStops * tint),
            exposure * 2f.pow(-WarmthStops * warmth + TintStops / 2 * tint),
        )
        val mixer = FloatArray(ColorBand.entries.size * 3)
        for (band in ColorBand.entries) {
            for (channel in MixerChannel.entries) {
                mixer[band.ordinal * 3 + channel.ordinal] = edit.level(MixerKey(band, channel))
            }
        }
        return Params(
            gain = gain,
            highlights = edit.level(Adjustment.Highlights),
            shadows = edit.level(Adjustment.Shadows),
            whites = edit.level(Adjustment.Whites),
            blacks = edit.level(Adjustment.Blacks),
            contrast = edit.level(Adjustment.Contrast),
            brilliance = edit.level(Adjustment.Brilliance),
            vibrance = edit.level(Adjustment.Vibrance),
            saturation = edit.level(Adjustment.Saturation),
            mixer = mixer,
            curves = ToneCurve.tables(edit),
            matrix = edit.colorMatrix(),
            look = Looks.table(edit.filter)?.takeIf { edit.filterStrength > 0f },
            lookStrength = edit.filterStrength,
        )
    }

    /**
     * One pixel: [r], [g], [b] in linear light (0 to 1, unpremultiplied) in; sRGB-encoded red,
     * green and blue (0 to 1) out.
     */
    fun pixel(p: Params, r: Float, g: Float, b: Float): FloatArray {
        var lr = r * p.gain[0]
        var lg = g * p.gain[1]
        var lb = b * p.gain[2]

        if (p.hasTone) {
            val luminance = Rec709R * lr + Rec709G * lg + Rec709B * lb
            val toned = toLinear(tone(toSrgb(max(0f, luminance)), p))
            if (luminance > 1e-5f) {
                val k = toned / luminance
                lr *= k; lg *= k; lb *= k
            } else {
                lr = toned; lg = toned; lb = toned
            }
        }

        var sr = toSrgb(clamp(lr))
        var sg = toSrgb(clamp(lg))
        var sb = toSrgb(clamp(lb))

        p.curves?.let { tables ->
            sr = ToneCurve.read(tables[0], sr)
            sg = ToneCurve.read(tables[1], sg)
            sb = ToneCurve.read(tables[2], sb)
        }

        if (p.vibrance != 0f || p.saturation != 0f) {
            val l = Rec709R * sr + Rec709G * sg + Rec709B * sb
            val chroma = max(sr, max(sg, sb)) - min(sr, min(sg, sb))
            // Vibrance does more to dull colours than to strong ones.
            val amount = (1f + p.saturation) * (1f + p.vibrance * (1f - chroma))
            sr = clamp(l + (sr - l) * amount)
            sg = clamp(l + (sg - l) * amount)
            sb = clamp(l + (sb - l) * amount)
        }

        if (p.hasMixer) {
            val hsv = toHsv(sr, sg, sb)
            val weights = bandWeights(hsv[0])
            var hue = 0f
            var sat = 0f
            var lum = 0f
            for (i in weights.indices) {
                val w = weights[i]
                if (w == 0f) continue
                hue += w * p.mixer[i * 3]
                sat += w * p.mixer[i * 3 + 1]
                lum += w * p.mixer[i * 3 + 2]
            }
            val h = (hsv[0] + hue * MixerHueDegrees).mod(360f)
            val s = clamp(hsv[1] * (1f + sat))
            // Greys have no band: luminance moves only as much as the colour is saturated.
            val v = clamp(hsv[2] * (1f + MixerLuminance * lum * hsv[1]))
            val rgb = fromHsv(h, s, v)
            sr = rgb[0]; sg = rgb[1]; sb = rgb[2]
        }

        p.matrix?.let { m ->
            val nr = m[0] * sr + m[1] * sg + m[2] * sb + m[4] / 255f
            val ng = m[5] * sr + m[6] * sg + m[7] * sb + m[9] / 255f
            val nb = m[10] * sr + m[11] * sg + m[12] * sb + m[14] / 255f
            sr = nr; sg = ng; sb = nb
        }
        p.look?.let { table ->
            val looked = FloatArray(3)
            Looks.sample(table, clamp(sr), clamp(sg), clamp(sb), looked)
            val t = p.lookStrength
            sr = clamp(sr) + (looked[0] - clamp(sr)) * t
            sg = clamp(sg) + (looked[1] - clamp(sg)) * t
            sb = clamp(sb) + (looked[2] - clamp(sb)) * t
        }
        return floatArrayOf(clamp(sr), clamp(sg), clamp(sb))
    }

    /**
     * The tone curve on an sRGB-encoded luminance [x] (0 to 1): shadows and highlights lift or
     * darken their end, whites and blacks move the very ends, contrast bends around mid grey.
     * Brilliance is lifted shadows with eased highlights.
     */
    fun tone(x0: Float, p: Params): Float {
        var x = x0
        val shadows = p.shadows + 0.5f * p.brilliance
        val highlights = p.highlights - 0.35f * p.brilliance
        val shadowWeight = 1f - smoothstep(0f, 0.6f, x)
        val highlightWeight = smoothstep(0.4f, 1f, x)
        x += shadows * 0.3f * shadowWeight * (if (shadows > 0f) 1f - x else x)
        x += highlights * 0.3f * highlightWeight * (if (highlights > 0f) 1f - x else x)
        x += p.whites * 0.12f * x * x * x
        val dark = 1f - x
        x += p.blacks * 0.12f * dark * dark * dark
        x = clamp(x)
        x = if (p.contrast >= 0f) mix(x, x * x * (3f - 2f * x), p.contrast * 0.7f)
        else mix(x, 0.5f + (x - 0.5f) * 0.55f, -p.contrast * 0.8f)
        return clamp(x)
    }

    /**
     * How much each band (in [ColorBand] order) claims a [hue] in degrees: the two bands either
     * side share it, by distance; the weights add up to 1.
     */
    fun bandWeights(hue: Float): FloatArray {
        val bands = ColorBand.entries
        val out = FloatArray(bands.size)
        val h = hue.mod(360f)
        for (i in bands.indices) {
            val from = bands[i].hue
            val to = if (i + 1 < bands.size) bands[i + 1].hue else 360f
            if (h >= from && h < to) {
                val t = (h - from) / (to - from)
                out[i] = 1f - t
                out[(i + 1) % bands.size] += t
                break
            }
        }
        return out
    }

    fun toSrgb(c: Float): Float = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f
    fun toLinear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    /** Hue in degrees, saturation and value, 0 to 1. */
    fun toHsv(r: Float, g: Float, b: Float): FloatArray {
        val max = max(r, max(g, b))
        val min = min(r, min(g, b))
        val d = max - min
        val h = when {
            d == 0f -> 0f
            max == r -> 60f * ((g - b) / d).mod(6f)
            max == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf(h, if (max == 0f) 0f else d / max, max)
    }

    fun fromHsv(h: Float, s: Float, v: Float): FloatArray {
        val c = v * s
        val x = c * (1f - abs((h / 60f).mod(2f) - 1f))
        val m = v - c
        val (r, g, b) = when ((h / 60f).toInt().coerceIn(0, 5)) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return floatArrayOf(r + m, g + m, b + m)
    }

    private fun clamp(x: Float) = min(1f, max(0f, x))
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = clamp((x - edge0) / (edge1 - edge0))
        return t * t * (3f - 2f * t)
    }

    const val Rec709R = 0.2126f
    const val Rec709G = 0.7152f
    const val Rec709B = 0.0722f
    /** Temperature at ±1 moves red and blue this many stops apart each way. */
    const val WarmthStops = 0.25f
    /** Tint at ±1 moves green this many stops (red and blue half as much the other way). */
    const val TintStops = 0.15f
    const val MixerHueDegrees = 30f
    const val MixerLuminance = 0.5f
}
