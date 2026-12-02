package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Point curves (db226e7): smooth, never turning back, flat past the ends. Plain JVM. */
class ToneCurveTest {

    private fun pts(vararg xy: Float) = xy.toList().chunked(2).map { CurvePoint(it[0], it[1]) }

    @Test
    fun aStraightLineChangesNothing() {
        val lut = ToneCurve.lut(ToneCurve.Straight)
        assertEquals(ToneCurve.Size, lut.size)
        for (k in lut.indices) assertEquals(k / 255f, lut[k], 1e-6f)
        for (i in 0..1000) assertEquals(i / 1000f, ToneCurve.read(lut, i / 1000f), 1e-5f)
    }

    @Test
    fun theCurvePassesThroughItsPoints() {
        val lut = ToneCurve.lut(pts(0f, 0f, 64 / 255f, 100 / 255f, 192 / 255f, 200 / 255f, 1f, 1f))
        assertEquals(100 / 255f, lut[64], 1e-5f)
        assertEquals(200 / 255f, lut[192], 1e-5f)
        assertEquals(0f, lut[0], 0f)
        assertEquals(1f, lut[255], 1e-6f)
    }

    @Test
    fun monotonePointsGiveAMonotoneCurveWithoutOvershoot() {
        val random = Random(17)
        repeat(1000) {
            val n = 2 + random.nextInt(6)
            val xs = (List(n) { random.nextFloat() }).sorted().distinct()
            val ys = (List(xs.size) { random.nextFloat() }).sorted()
            val points = xs.zip(ys) { x, y -> CurvePoint(x, y) }.shuffled(random) // unsorted on purpose
            val lut = ToneCurve.lut(points)
            for (k in 1 until lut.size) assertTrue("$points turns back at $k", lut[k] >= lut[k - 1] - 1e-6f)
            val sorted = points.sortedBy { it.x }
            for (k in lut.indices) {
                val x = k / 255f
                val i = sorted.indexOfLast { it.x <= x }
                if (i < 0 || i == sorted.size - 1) continue
                val lo = sorted[i].y
                val hi = sorted[i + 1].y
                assertTrue("$points overshoots at $k: ${lut[k]} not in $lo..$hi", lut[k] >= lo - 1e-5f && lut[k] <= hi + 1e-5f)
            }
        }
    }

    @Test
    fun anInvertedCurveFallsAllTheWay() {
        val lut = ToneCurve.lut(pts(0f, 1f, 1f, 0f))
        assertEquals(1f, lut[0], 1e-6f)
        assertEquals(0f, lut[255], 1e-6f)
        for (k in 1 until lut.size) assertTrue(lut[k] <= lut[k - 1] + 1e-6f)
    }

    @Test
    fun theCurveIsFlatBeyondItsEnds() {
        val lut = ToneCurve.lut(pts(0.2f, 0.3f, 0.8f, 0.6f))
        for (k in 0..51) assertEquals("at $k", 0.3f, lut[k], 1e-6f)
        for (k in 204..255) assertEquals("at $k", 0.6f, lut[k], 1e-6f)
    }

    @Test
    fun oddPointListsDontBreak() {
        assertEquals(0.4f, ToneCurve.lut(pts(0.5f, 0.4f)).distinct().single(), 0f)
        val empty = ToneCurve.lut(emptyList())
        assertEquals(1f, empty[255], 1e-6f)
        val twice = ToneCurve.lut(pts(0f, 0f, 0.5f, 0.2f, 0.5f, 0.9f, 1f, 1f))
        assertTrue(twice.none { it.isNaN() || it < 0f || it > 1f })
        val nonMonotone = ToneCurve.lut(pts(0f, 0f, 0.3f, 0.9f, 0.6f, 0.1f, 1f, 1f))
        assertTrue(nonMonotone.none { it.isNaN() || it < 0f || it > 1f })
    }

    @Test
    fun readInterpolatesAndClamps() {
        val lut = FloatArray(ToneCurve.Size) { (it * it) / (255f * 255f) }
        assertEquals((lut[10] + lut[11]) / 2, ToneCurve.read(lut, 10.5f / 255f), 1e-6f)
        assertEquals(lut[0], ToneCurve.read(lut, -3f), 0f)
        assertEquals(lut[255], ToneCurve.read(lut, 7f), 0f)
        assertEquals(lut[255], ToneCurve.read(lut, 1f), 1e-6f)
    }

    @Test
    fun tablesAreRgbThenEachColour() {
        assertNull(ToneCurve.tables(PhotoEdit()))
        val rgb = pts(0f, 0.1f, 0.5f, 0.6f, 1f, 0.9f)
        val red = pts(0f, 0f, 0.4f, 0.2f, 1f, 1f)
        val edit = PhotoEdit().with(CurveChannel.Rgb, rgb).with(CurveChannel.Red, red)
        val tables = ToneCurve.tables(edit)!!
        assertEquals(3, tables.size)
        val master = ToneCurve.lut(rgb)
        val own = ToneCurve.lut(red)
        for (k in 0 until ToneCurve.Size) {
            assertEquals("red at $k", ToneCurve.read(own, master[k]), tables[0][k], 1e-6f)
            assertEquals("green at $k", master[k], tables[1][k], 1e-6f)
            assertEquals("blue at $k", master[k], tables[2][k], 1e-6f)
        }
        // Only one colour's curve: the others are straight.
        val blueOnly = ToneCurve.tables(PhotoEdit().with(CurveChannel.Blue, red))!!
        for (k in 0 until ToneCurve.Size) assertEquals(k / 255f, blueOnly[0][k], 1e-6f)
    }

    @Test
    fun whatCountsAsStraight() {
        assertTrue(ToneCurve.isStraight(ToneCurve.Straight))
        // b69c081: a point tapped onto the line is kept, so only the untouched line counts.
        assertFalse(ToneCurve.isStraight(pts(0f, 0f, 0.5f, 0.5f, 1f, 1f)))
        assertTrue(ToneCurve.isStraight(pts(0f, 0f, 1f, 1f)))
        assertFalse(ToneCurve.isStraight(pts(0f, 0.1f, 1f, 1f)))
        assertFalse(ToneCurve.isStraight(pts(0.1f, 0.1f, 1f, 1f)))
        assertFalse(ToneCurve.isStraight(pts(0f, 0f, 0.9f, 0.9f)))
        assertFalse(ToneCurve.isStraight(emptyList()))
    }
}
