package com.subhashh.lumen.data.edit

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Point curves: a smooth line through the points that never turns back on itself (monotone cubic,
 * Fritsch–Carlson), flat beyond the first and last point. Sampled into a table ([lut]) that the
 * shader and [EditColor] both read with the same linear interpolation.
 */
object ToneCurve {
    val Straight = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))

    /** Size of each table: one entry per 8-bit value. */
    const val Size = 256

    /**
     * Whether [points] are the untouched curve: just its two ends, where they started. Points
     * added on the line are kept, even though the line is still straight: they're handles to
     * drag next.
     */
    fun isStraight(points: List<CurvePoint>): Boolean = points == Straight

    /** [points] (sorted by x) as a table of [Size] outputs for inputs 0, 1/255 … 1. */
    fun lut(points: List<CurvePoint>): FloatArray {
        val p = points.sortedBy { it.x }.distinctBy { it.x }
        if (p.size < 2) return FloatArray(Size) { i -> p.firstOrNull()?.y ?: (i / (Size - 1f)) }
        val n = p.size
        val dx = FloatArray(n - 1) { p[it + 1].x - p[it].x }
        val slope = FloatArray(n - 1) { (p[it + 1].y - p[it].y) / dx[it] }
        val tangent = FloatArray(n) { i ->
            when (i) {
                0 -> slope[0]
                n - 1 -> slope[n - 2]
                else -> if (slope[i - 1] * slope[i] <= 0f) 0f else (slope[i - 1] + slope[i]) / 2f
            }
        }
        // Fritsch–Carlson: limit the tangents so each piece stays monotone.
        for (i in 0 until n - 1) {
            if (slope[i] == 0f) {
                tangent[i] = 0f
                tangent[i + 1] = 0f
                continue
            }
            val a = tangent[i] / slope[i]
            val b = tangent[i + 1] / slope[i]
            val h = a * a + b * b
            if (h > 9f) {
                val t = 3f / sqrt(h)
                tangent[i] = t * a * slope[i]
                tangent[i + 1] = t * b * slope[i]
            }
        }
        return FloatArray(Size) { k ->
            val x = k / (Size - 1f)
            when {
                x <= p.first().x -> p.first().y
                x >= p.last().x -> p.last().y
                else -> {
                    var i = 0
                    while (i < n - 2 && x > p[i + 1].x) i++
                    val h = dx[i]
                    val t = (x - p[i].x) / h
                    val t2 = t * t
                    val t3 = t2 * t
                    val y = (2 * t3 - 3 * t2 + 1) * p[i].y + (t3 - 2 * t2 + t) * h * tangent[i] +
                        (-2 * t3 + 3 * t2) * p[i + 1].y + (t3 - t2) * h * tangent[i + 1]
                    min(1f, max(0f, y))
                }
            }
        }
    }

    /** [lut] at [x] (0 to 1), interpolated between entries the way the GPU's linear filter does. */
    fun read(lut: FloatArray, x: Float): Float {
        val f = min(1f, max(0f, x)) * (lut.size - 1)
        val i = min(lut.size - 2, f.toInt())
        val t = f - i
        return lut[i] + (lut[i + 1] - lut[i]) * t
    }

    /**
     * The three tables the shader uses, one per colour: the Rgb curve, then that colour's own.
     * Null when every curve is straight.
     */
    fun tables(edit: PhotoEdit): Array<FloatArray>? {
        if (edit.curves.isEmpty()) return null
        val master = lut(edit.curve(CurveChannel.Rgb))
        return arrayOf(CurveChannel.Red, CurveChannel.Green, CurveChannel.Blue).map { channel ->
            val own = lut(edit.curve(channel))
            FloatArray(Size) { k -> read(own, master[k]) }
        }.toTypedArray()
    }
}
