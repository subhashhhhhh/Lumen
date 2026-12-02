package com.subhashh.lumen.data.edit

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The filters' colour tables. Each [PhotoFilter] is a recipe of simple colour steps on
 * sRGB-encoded values ([look]); it's baked once into a [Size]³ table, which the GPU shader reads as
 * a 3D texture and the CPU copy ([sample]) reads the same way, so both give the same picture.
 */
object Looks {

    /** Points along each side of a table. */
    const val Size = 33

    private val tables = HashMap<PhotoFilter, FloatArray>()

    /**
     * [filter]'s table: red, green, blue per entry, red changing fastest, then green, then blue
     * (the layout of a 3D texture [Size] wide, high and deep). Null for [PhotoFilter.None].
     */
    fun table(filter: PhotoFilter): FloatArray? {
        if (filter == PhotoFilter.None) return null
        synchronized(tables) {
            return tables.getOrPut(filter) {
                val out = FloatArray(Size * Size * Size * 3)
                val rgb = FloatArray(3)
                for (b in 0 until Size) for (g in 0 until Size) for (r in 0 until Size) {
                    rgb[0] = r / (Size - 1f); rgb[1] = g / (Size - 1f); rgb[2] = b / (Size - 1f)
                    look(filter, rgb)
                    val k = ((b * Size + g) * Size + r) * 3
                    out[k] = rgb[0].coerceIn(0f, 1f); out[k + 1] = rgb[1].coerceIn(0f, 1f); out[k + 2] = rgb[2].coerceIn(0f, 1f)
                }
                out
            }
        }
    }

    /** [table] at an sRGB colour, interpolated between its entries (as the GPU's linear filtering), into [out]. */
    fun sample(table: FloatArray, r: Float, g: Float, b: Float, out: FloatArray) {
        val fr = r.coerceIn(0f, 1f) * (Size - 1)
        val fg = g.coerceIn(0f, 1f) * (Size - 1)
        val fb = b.coerceIn(0f, 1f) * (Size - 1)
        val r0 = min(fr.toInt(), Size - 2); val g0 = min(fg.toInt(), Size - 2); val b0 = min(fb.toInt(), Size - 2)
        val tr = fr - r0; val tg = fg - g0; val tb = fb - b0
        out[0] = 0f; out[1] = 0f; out[2] = 0f
        for (db in 0..1) for (dg in 0..1) for (dr in 0..1) {
            val w = (if (dr == 1) tr else 1 - tr) * (if (dg == 1) tg else 1 - tg) * (if (db == 1) tb else 1 - tb)
            if (w == 0f) continue
            val k = (((b0 + db) * Size + (g0 + dg)) * Size + (r0 + dr)) * 3
            out[0] += w * table[k]; out[1] += w * table[k + 1]; out[2] += w * table[k + 2]
        }
    }

    /** [filter]'s recipe on one sRGB colour, in place. */
    fun look(filter: PhotoFilter, c: FloatArray) {
        when (filter) {
            PhotoFilter.None -> Unit
            PhotoFilter.Vivid -> { contrast(c, 0.18f); saturate(c, 1.3f) }
            PhotoFilter.VividWarm -> { contrast(c, 0.18f); saturate(c, 1.25f); tint(c, 1.05f, 1.0f, 0.9f) }
            PhotoFilter.VividCool -> { contrast(c, 0.18f); saturate(c, 1.25f); tint(c, 0.92f, 0.99f, 1.07f) }
            PhotoFilter.Dramatic -> { gamma(c, 1.15f); contrast(c, 0.35f); saturate(c, 0.8f) }
            PhotoFilter.Film -> {
                contrast(c, 0.1f)
                fade(c, 0.05f, 0.95f)
                split(c, shadow = floatArrayOf(-0.01f, 0.015f, 0.01f), highlight = floatArrayOf(0.035f, 0.015f, -0.03f))
                saturate(c, 0.9f)
            }
            PhotoFilter.Portrait -> {
                fade(c, 0.025f, 0.97f)
                gamma(c, 0.95f)
                tint(c, 1.03f, 1.0f, 0.96f)
                saturate(c, 0.95f)
            }
            PhotoFilter.Cinema -> {
                contrast(c, 0.15f)
                split(c, shadow = floatArrayOf(-0.04f, 0.02f, 0.05f), highlight = floatArrayOf(0.05f, 0.015f, -0.04f))
                saturate(c, 1.05f)
            }
            PhotoFilter.Fade -> { contrast(c, -0.15f); fade(c, 0.12f, 0.94f); saturate(c, 0.75f) }
            PhotoFilter.Golden -> {
                fade(c, 0.02f, 1f)
                split(c, shadow = floatArrayOf(0.02f, 0.005f, -0.02f), highlight = floatArrayOf(0.06f, 0.025f, -0.07f))
                tint(c, 1.04f, 1.01f, 0.9f)
                saturate(c, 1.1f)
            }
            PhotoFilter.Mono -> { mono(c); contrast(c, 0.05f) }
            PhotoFilter.Noir -> { mono(c); gamma(c, 1.1f); contrast(c, 0.55f) }
            PhotoFilter.Sepia -> {
                mono(c)
                contrast(c, 0.05f)
                val l = c[0]
                c[0] = l * 1.07f + 0.02f; c[1] = l * 0.95f + 0.01f; c[2] = l * 0.76f
            }
        }
    }

    private fun luma(c: FloatArray) = EditColor.Rec709R * c[0] + EditColor.Rec709G * c[1] + EditColor.Rec709B * c[2]

    /** An S-curve around mid grey; negative flattens. */
    private fun contrast(c: FloatArray, amount: Float) {
        for (i in 0 until 3) {
            val x = c[i].coerceIn(0f, 1f)
            val s = x * x * (3f - 2f * x)
            c[i] = if (amount >= 0f) x + (s - x) * amount * 1.6f else x + (0.5f - x) * -amount
        }
    }

    private fun saturate(c: FloatArray, amount: Float) {
        val l = luma(c)
        for (i in 0 until 3) c[i] = l + (c[i] - l) * amount
    }

    /** Blacks lifted to [black], whites brought down to [white]. */
    private fun fade(c: FloatArray, black: Float, white: Float) {
        for (i in 0 until 3) c[i] = black + c[i].coerceIn(0f, 1f) * (white - black)
    }

    private fun gamma(c: FloatArray, g: Float) {
        for (i in 0 until 3) c[i] = max(0f, c[i]).pow(g)
    }

    private fun tint(c: FloatArray, r: Float, g: Float, b: Float) {
        c[0] *= r; c[1] *= g; c[2] *= b
    }

    /** Shadows pushed by [shadow], highlights by [highlight], each by how dark or bright the colour is. */
    private fun split(c: FloatArray, shadow: FloatArray, highlight: FloatArray) {
        val l = luma(c).coerceIn(0f, 1f)
        val dark = (1f - l) * (1f - l)
        val bright = l * l
        for (i in 0 until 3) c[i] += shadow[i] * dark * 2f + highlight[i] * bright * 2f
    }

    /** Black and white, a little more red and green than plain brightness, as film reads them. */
    private fun mono(c: FloatArray) {
        val l = 0.3f * c[0] + 0.59f * c[1] + 0.11f * c[2]
        c[0] = l; c[1] = l; c[2] = l
    }
}
