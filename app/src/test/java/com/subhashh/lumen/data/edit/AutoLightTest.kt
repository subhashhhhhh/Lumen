package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

/** Light's Auto (db226e7): settings from the photo's own histogram. Plain JVM. */
class AutoLightTest {

    private fun at(vararg binCount: Pair<Int, Int>) = IntArray(256).also { h -> for ((bin, n) in binCount) h[bin] += n }

    private fun assertHundredths(out: Map<Adjustment, Float>) {
        for ((a, v) in out) {
            assertTrue("$a = $v isn't whole hundredths", abs(v * 100 - (v * 100).roundToInt()) < 1e-3)
            assertTrue("$a = 0 kept", v != 0f)
            assertTrue("$a = $v out of range", v in a.min..1f)
        }
    }

    @Test
    fun anEmptyHistogramChangesNothing() {
        assertEquals(emptyMap<Adjustment, Float>(), AutoLight.of(IntArray(256)))
    }

    @Test
    fun aDarkPhotoIsBrightenedAndABrightOneDarkened() {
        val dark = AutoLight.of(at(40 to 1000, 120 to 50))
        assertTrue("$dark", dark.getValue(Adjustment.Exposure) > 0f)
        val bright = AutoLight.of(at(220 to 1000, 90 to 50))
        assertTrue("$bright", bright.getValue(Adjustment.Exposure) < 0f)
        assertHundredths(dark)
        assertHundredths(bright)
    }

    @Test
    fun aPhotoAlreadyAtMidGreyKeepsItsExposure() {
        val out = AutoLight.of(at(0 to 10, 118 to 980, 255 to 10))
        assertEquals(0f, out[Adjustment.Exposure] ?: 0f, 0.02f)
    }

    @Test
    fun clippedHighlightsArePulledBackAndCrushedShadowsOpened() {
        val clipped = AutoLight.of(at(128 to 900, 255 to 100))
        assertTrue("$clipped", clipped.getValue(Adjustment.Highlights) < 0f)
        val crushed = AutoLight.of(at(0 to 100, 128 to 900))
        assertTrue("$crushed", crushed.getValue(Adjustment.Shadows) > 0f)
        assertHundredths(clipped)
        assertHundredths(crushed)
    }

    @Test
    fun aFlatPhotoIsStretchedToItsEnds() {
        val flat = AutoLight.of(IntArray(256).also { h -> for (i in 100..150) h[i] = 20 })
        assertTrue("$flat", flat.getValue(Adjustment.Whites) > 0f)
        assertTrue("$flat", flat.getValue(Adjustment.Blacks) < 0f)
        assertHundredths(flat)
    }

    @Test
    fun exposureIsCapped() {
        val black = AutoLight.of(at(0 to 1000))
        assertEquals(0.75f, black.getValue(Adjustment.Exposure), 1e-6f)
        val white = AutoLight.of(at(255 to 1000))
        assertTrue(white.getValue(Adjustment.Exposure) >= -0.75f)
        assertHundredths(black)
        assertHundredths(white)
    }

    @Test
    fun theHistogramSkipsTransparentPixelsAndBinsByLuminance() {
        val h = AutoLight.histogram(intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0x00FFFFFF, 0x00000000, 0xFF00FF00.toInt(), 0x80808080.toInt()))
        assertEquals(4, h.sum())
        assertEquals(1, h[255])
        assertEquals(1, h[0])
        assertEquals(1, h[182]) // pure green: 0.7152 × 255
        assertEquals(1, h[128]) // half-transparent still counts
        assertEquals(256, h.size)
    }
}
