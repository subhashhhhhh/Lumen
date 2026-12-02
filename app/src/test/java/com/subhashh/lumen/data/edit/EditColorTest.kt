package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * What the new sliders, Colour Mixer and curves do to one pixel (db226e7). The GPU shader does the
 * same maths; ShaderMatchesEditColorTest checks its constants. Plain JVM.
 */
class EditColorTest {

    private fun lin(v: Float) = EditColor.toLinear(v)
    /** [edit] on an sRGB colour, out as sRGB. */
    private fun apply(edit: PhotoEdit, r: Float, g: Float, b: Float) = EditColor.pixel(EditColor.params(edit), lin(r), lin(g), lin(b))

    private fun randomEdit(random: Random): PhotoEdit {
        var e = PhotoEdit()
        for (a in Adjustment.entries) if (random.nextBoolean()) e = e.with(a, random.nextFloat() * (1f - a.min) + a.min)
        for (band in ColorBand.entries) for (ch in MixerChannel.entries) if (random.nextInt(4) == 0) e = e.with(MixerKey(band, ch), random.nextFloat() * 2 - 1)
        if (random.nextBoolean()) e = e.with(CurveChannel.entries.random(random), listOf(CurvePoint(0f, random.nextFloat() * 0.3f), CurvePoint(random.nextFloat(), random.nextFloat()), CurvePoint(1f, 0.7f + random.nextFloat() * 0.3f)))
        if (random.nextBoolean()) e = e.copy(filter = PhotoFilter.entries.random(random))
        return e
    }

    @Test
    fun noEditChangesNothing() {
        val p = EditColor.params(PhotoEdit())
        assertFalse(p.hasTone)
        assertFalse(p.hasMixer)
        assertNull(p.curves)
        assertNull(p.matrix)
        for (r in 0..255 step 5) for (g in 0..255 step 15) {
            val b = (r * 7 + g) % 256
            val out = EditColor.pixel(p, lin(r / 255f), lin(g / 255f), lin(b / 255f))
            assertEquals("r of $r,$g,$b", r / 255f, out[0], 1e-4f)
            assertEquals("g of $r,$g,$b", g / 255f, out[1], 1e-4f)
            assertEquals("b of $r,$g,$b", b / 255f, out[2], 1e-4f)
        }
    }

    @Test
    fun srgbAndLinearRoundTrip() {
        for (i in 0..1000) {
            val v = i / 1000f
            assertEquals(v, EditColor.toSrgb(EditColor.toLinear(v)), 1e-5f)
        }
        assertEquals(0f, EditColor.toLinear(0f), 0f)
        assertEquals(1f, EditColor.toLinear(1f), 1e-6f)
    }

    @Test
    fun everyEditKeepsEveryPixelInRange() {
        val random = Random(3)
        val corners = listOf(0f, 1f)
        repeat(400) {
            val p = EditColor.params(randomEdit(random))
            val inputs = corners.flatMap { r -> corners.flatMap { g -> corners.map { b -> floatArrayOf(r, g, b) } } } +
                List(20) { floatArrayOf(random.nextFloat(), random.nextFloat(), random.nextFloat()) }
            for (c in inputs) {
                val out = EditColor.pixel(p, c[0], c[1], c[2])
                for (v in out) assertTrue("${c.toList()} → ${out.toList()}", !v.isNaN() && v in 0f..1f)
            }
        }
    }

    @Test
    fun exposureIsTwoStopsInLinearLight() {
        val up = apply(PhotoEdit().with(Adjustment.Exposure, 1f), EditColor.toSrgb(0.05f), EditColor.toSrgb(0.05f), EditColor.toSrgb(0.05f))
        assertEquals(EditColor.toSrgb(0.2f), up[0], 1e-4f)
        val half = EditColor.pixel(EditColor.params(PhotoEdit().with(Adjustment.Exposure, 0.5f)), 0.1f, 0.1f, 0.1f)
        assertEquals("one stop", EditColor.toSrgb(0.2f), half[1], 1e-4f)
        val down = EditColor.pixel(EditColor.params(PhotoEdit().with(Adjustment.Exposure, -1f)), 0.8f, 0.8f, 0.8f)
        assertEquals(EditColor.toSrgb(0.2f), down[2], 1e-4f)
    }

    @Test
    fun temperatureAndTintMoveGreyTheRightWay() {
        val warm = apply(PhotoEdit().with(Adjustment.Warmth, 1f), 0.5f, 0.5f, 0.5f)
        assertTrue("warm grey ${warm.toList()}", warm[0] > warm[1] && warm[1] > warm[2])
        assertEquals("green untouched by temperature", 0.5f, warm[1], 1e-4f)
        val cool = apply(PhotoEdit().with(Adjustment.Warmth, -1f), 0.5f, 0.5f, 0.5f)
        assertTrue("cool grey ${cool.toList()}", cool[2] > cool[1] && cool[1] > cool[0])
        val magenta = apply(PhotoEdit().with(Adjustment.Tint, 1f), 0.5f, 0.5f, 0.5f)
        assertEquals(magenta[0], magenta[2], 1e-6f)
        assertTrue("tint + is less green ${magenta.toList()}", magenta[1] < 0.5f && magenta[0] > 0.5f)
        val green = apply(PhotoEdit().with(Adjustment.Tint, -1f), 0.5f, 0.5f, 0.5f)
        assertTrue(green[1] > 0.5f && green[0] < 0.5f)
        // The stops, as the shader uses them.
        val g = EditColor.params(PhotoEdit().with(Adjustment.Warmth, 1f)).gain
        assertEquals(Math.pow(2.0, 0.25).toFloat(), g[0], 1e-6f)
        assertEquals(Math.pow(2.0, -0.25).toFloat(), g[2], 1e-6f)
    }

    @Test
    fun greysStayGreyThroughVibranceSaturationAndTheMixer() {
        val random = Random(11)
        repeat(100) {
            var e = PhotoEdit().with(Adjustment.Vibrance, random.nextFloat() * 2 - 1).with(Adjustment.Saturation, random.nextFloat() * 2 - 1)
            for (band in ColorBand.entries) for (ch in MixerChannel.entries) e = e.with(MixerKey(band, ch), random.nextFloat() * 2 - 1)
            for (v in listOf(0f, 0.1f, 0.5f, 0.93f, 1f)) {
                val out = apply(e, v, v, v)
                for (c in out) assertEquals("grey $v through $e", v, c, 1e-4f)
            }
        }
    }

    @Test
    fun saturationMinusOneIsGreyAndPlusIsStronger() {
        val grey = apply(PhotoEdit().with(Adjustment.Saturation, -1f), 0.8f, 0.3f, 0.2f)
        assertEquals(grey[0], grey[1], 1e-5f)
        assertEquals(grey[1], grey[2], 1e-5f)
        val strong = apply(PhotoEdit().with(Adjustment.Saturation, 0.5f), 0.6f, 0.4f, 0.4f)
        assertTrue(strong[0] - strong[1] > 0.2f)
        // Vibrance does more to a dull colour than to a strong one.
        val vib = PhotoEdit().with(Adjustment.Vibrance, 1f)
        val dull = apply(vib, 0.55f, 0.45f, 0.45f)
        val vivid = apply(vib, 0.9f, 0.1f, 0.1f)
        assertTrue((dull[0] - dull[1]) / 0.1f > (vivid[0] - vivid[1]).coerceAtMost(1f) / 0.8f)
    }

    @Test
    fun theMixerMovesOnlyItsOwnBand() {
        val red = floatArrayOf(0.8f, 0.2f, 0.2f)
        fun hueOf(c: FloatArray) = EditColor.toHsv(c[0], c[1], c[2])[0]
        // Red's hue +1 turns red 30° towards orange.
        val turned = apply(PhotoEdit().with(MixerKey(ColorBand.Red, MixerChannel.Hue), 1f), red[0], red[1], red[2])
        assertEquals(EditColor.MixerHueDegrees, hueOf(turned), 0.5f)
        // Red's saturation -1 makes it grey.
        val grey = apply(PhotoEdit().with(MixerKey(ColorBand.Red, MixerChannel.Saturation), -1f), red[0], red[1], red[2])
        assertEquals(grey[0], grey[1], 1e-5f)
        assertEquals(grey[0], grey[2], 1e-5f)
        // Red's luminance + brightens it; Blue's does nothing to it.
        val bright = apply(PhotoEdit().with(MixerKey(ColorBand.Red, MixerChannel.Luminance), 1f), red[0], red[1], red[2])
        assertTrue(bright[0] > red[0])
        val blue = PhotoEdit().with(MixerKey(ColorBand.Blue, MixerChannel.Luminance), 1f)
            .with(MixerKey(ColorBand.Blue, MixerChannel.Hue), 1f).with(MixerKey(ColorBand.Blue, MixerChannel.Saturation), -1f)
        val same = apply(blue, red[0], red[1], red[2])
        for (i in 0..2) assertEquals("red moved by Blue", red[i], same[i], 1e-4f)
    }

    @Test
    fun bandWeightsAddUpToOneAndPeakAtTheirCentres() {
        var h = -360f
        while (h <= 720f) {
            val w = EditColor.bandWeights(h)
            assertEquals("hue $h", 1f, w.sum(), 1e-5f)
            assertTrue("hue $h", w.all { it in 0f..1f })
            assertTrue("hue $h has more than two bands", w.count { it > 0f } <= 2)
            h += 0.25f
        }
        for (band in ColorBand.entries) assertEquals(band.name, 1f, EditColor.bandWeights(band.hue)[band.ordinal], 1e-6f)
        fun weights(hue: Float) = EditColor.bandWeights(hue).let { w -> ColorBand.entries.associateWith { w[it.ordinal] }.filterValues { it > 0f } }
        assertEquals(mapOf(ColorBand.Yellow to 0.5f, ColorBand.Green to 0.5f), weights(90f))
        assertEquals(mapOf(ColorBand.Magenta to 0.5f, ColorBand.Red to 0.5f), weights(330f))
        assertEquals(mapOf(ColorBand.Blue to 0.5f, ColorBand.Purple to 0.5f), weights(255f))
        assertEquals(mapOf(ColorBand.Red to 1f), weights(360f))
        assertEquals(weights(10f), weights(370f))
    }

    @Test
    fun hsvRoundTrips() {
        val random = Random(5)
        repeat(5000) {
            val c = floatArrayOf(random.nextFloat(), random.nextFloat(), random.nextFloat())
            val hsv = EditColor.toHsv(c[0], c[1], c[2])
            assertTrue(hsv[0] in 0f..360f && hsv[1] in 0f..1f && hsv[2] in 0f..1f)
            val back = EditColor.fromHsv(hsv[0], hsv[1], hsv[2])
            for (i in 0..2) assertEquals("${c.toList()}", c[i], back[i], 1e-5f)
        }
        assertEquals(0f, EditColor.toHsv(1f, 0f, 0f)[0], 0f)
        assertEquals(120f, EditColor.toHsv(0f, 1f, 0f)[0], 1e-4f)
        assertEquals(240f, EditColor.toHsv(0f, 0f, 1f)[0], 1e-4f)
    }

    // ---- Tone ----

    private fun toneParams(h: Float = 0f, s: Float = 0f, w: Float = 0f, b: Float = 0f, c: Float = 0f, br: Float = 0f) = EditColor.params(
        PhotoEdit().with(Adjustment.Highlights, h).with(Adjustment.Shadows, s).with(Adjustment.Whites, w)
            .with(Adjustment.Blacks, b).with(Adjustment.Contrast, c).with(Adjustment.Brilliance, br),
    )

    @Test
    fun neutralToneIsIdentity() {
        val p = toneParams()
        for (i in 0..100) assertEquals(i / 100f, EditColor.tone(i / 100f, p), 0f)
    }

    @Test
    fun toneIsMonotoneAndInRangeForModerateSettings() {
        val random = Random(9)
        repeat(500) {
            fun r() = random.nextFloat() - 0.5f
            val p = toneParams(r(), r(), r(), r(), r(), r())
            var last = -1f
            for (i in 0..1000) {
                val y = EditColor.tone(i / 1000f, p)
                assertTrue("out of range at ${i / 1000f}", y in 0f..1f)
                assertTrue("turns back at ${i / 1000f}: $last → $y", y >= last - 1e-6f)
                last = y
            }
        }
    }

    @Test
    fun eachToneSliderMovesItsOwnPart() {
        assertTrue(EditColor.tone(0.15f, toneParams(s = 1f)) > 0.2f)
        assertEquals("shadows leave whites", 0.98f, EditColor.tone(0.98f, toneParams(s = 1f)), 0.005f)
        assertTrue(EditColor.tone(0.85f, toneParams(h = -1f)) < 0.8f)
        assertEquals("highlights leave blacks", 0.03f, EditColor.tone(0.03f, toneParams(h = -1f)), 0.005f)
        val c = toneParams(c = 1f)
        assertTrue(EditColor.tone(0.25f, c) < 0.25f && EditColor.tone(0.75f, c) > 0.75f)
        assertEquals(0.5f, EditColor.tone(0.5f, c), 1e-6f)
        val flat = toneParams(c = -1f)
        assertTrue(EditColor.tone(0.1f, flat) > 0.1f && EditColor.tone(0.9f, flat) < 0.9f)
        assertTrue(EditColor.tone(0.9f, toneParams(w = 1f)) > 0.9f)
        assertTrue(EditColor.tone(0.1f, toneParams(b = -1f)) < 0.1f)
        assertTrue("brilliance lifts shadows", EditColor.tone(0.15f, toneParams(br = 1f)) > 0.15f)
        assertTrue("brilliance eases highlights", EditColor.tone(0.9f, toneParams(br = 1f)) < 0.9f)
    }

    @Test
    fun toneKeepsAColoursHue() {
        val p = toneParams(s = 0.8f, h = -0.6f, c = 0.4f)
        val c = floatArrayOf(lin(0.7f), lin(0.4f), lin(0.2f))
        val out = EditColor.pixel(p, c[0], c[1], c[2])
        assertEquals(EditColor.toHsv(0.7f, 0.4f, 0.2f)[0], EditColor.toHsv(out[0], out[1], out[2])[0], 1f)
    }

    @Test
    fun curvesAndFiltersStillApply() {
        val lifted = PhotoEdit().with(CurveChannel.Rgb, listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.75f), CurvePoint(1f, 1f)))
        val out = apply(lifted, 0.5f, 0.5f, 0.5f)
        for (v in out) assertEquals(0.75f, v, 0.004f)
        val mono = apply(PhotoEdit(filter = PhotoFilter.Mono), 0.9f, 0.2f, 0.1f)
        assertEquals(mono[0], mono[1], 1e-4f)
        assertEquals(mono[1], mono[2], 1e-4f)
        // Brightness (from the first editor) is still in the matrix, so old edits open as they were.
        assertTrue(apply(PhotoEdit().with(Adjustment.Brightness, 0.5f), 0.5f, 0.5f, 0.5f)[0] > 0.6f)
    }
}
