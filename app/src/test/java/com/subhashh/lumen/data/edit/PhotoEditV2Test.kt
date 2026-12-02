package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Colour Mixer and curves in an edit, and the edit's text form, version 2 (db226e7). Plain JVM. */
class PhotoEditV2Test {

    private val redHue = MixerKey(ColorBand.Red, MixerChannel.Hue)

    @Test
    fun mixerValuesAreClampedAndZeroIsForgotten() {
        assertEquals(1f, PhotoEdit().with(redHue, 3f).level(redHue), 0f)
        assertEquals(-1f, PhotoEdit().with(redHue, -3f).level(redHue), 0f)
        val moved = PhotoEdit().with(redHue, 0.4f)
        assertEquals(0.4f, moved.level(redHue), 0f)
        assertEquals(PhotoEdit(), moved.with(redHue, 0f))
        assertTrue(PhotoEdit().with(redHue, 0f).isUnchanged)
    }

    @Test
    fun curvesAreSortedClampedAndAStraightLineIsForgotten() {
        val edit = PhotoEdit().with(CurveChannel.Green, listOf(CurvePoint(1.5f, 1f), CurvePoint(0.5f, -0.2f), CurvePoint(0f, 0.1f)))
        assertEquals(listOf(CurvePoint(0f, 0.1f), CurvePoint(0.5f, 0f), CurvePoint(1f, 1f)), edit.curve(CurveChannel.Green))
        assertEquals(ToneCurve.Straight, edit.curve(CurveChannel.Red))
        val back = edit.with(CurveChannel.Green, listOf(CurvePoint(1f, 1f), CurvePoint(0f, 0f)))
        assertEquals(PhotoEdit(), back)
        assertEquals(PhotoEdit(), PhotoEdit().with(CurveChannel.Rgb, ToneCurve.Straight))
    }

    @Test
    fun aPointTappedOntoTheLineIsKept() {
        // b69c081: it used to vanish at once, so a curve never got past two points.
        val points = listOf(CurvePoint(0f, 0f), CurvePoint(0.3f, 0.3f), CurvePoint(1f, 1f))
        val edit = PhotoEdit().with(CurveChannel.Rgb, points)
        assertEquals(points, edit.curve(CurveChannel.Rgb))
        assertEquals(edit, PhotoEdit.decode(edit.encode()))
        val tables = ToneCurve.tables(edit)!!
        for (t in tables) for (k in t.indices) assertEquals("a straight line through a point changes nothing at $k", k / 255f, t[k], 1e-5f)
        // Dragging it on afterwards works from there.
        val dragged = edit.with(CurveChannel.Rgb, listOf(CurvePoint(0f, 0f), CurvePoint(0.3f, 0.45f), CurvePoint(1f, 1f)))
        assertTrue(ToneCurve.tables(dragged)!![0][77] > 77 / 255f)
    }

    @Test
    fun aFullEditComesBackWhole() {
        var edit = PhotoEdit(quarterTurns = 1, flipped = true, straighten = -3.25f, crop = CropRect(0.1f, 0.2f, 0.9f, 0.95f), filter = PhotoFilter.Fade, filterStrength = 0.45f)
        for (a in Adjustment.entries) edit = edit.with(a, if (a.min < 0f) -0.37f else 0.61f)
        for (band in ColorBand.entries) for (ch in MixerChannel.entries) edit = edit.with(MixerKey(band, ch), (band.ordinal - 3.5f) / 4f + ch.ordinal * 0.01f)
        edit = edit.with(redHue, 1e-5f) // written as 1.0E-5
        edit = edit.with(CurveChannel.Rgb, listOf(CurvePoint(0f, 0.05f), CurvePoint(0.25f, 0.2f), CurvePoint(0.75f, 0.85f), CurvePoint(1f, 0.97f)))
        edit = edit.with(CurveChannel.Blue, listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.45f), CurvePoint(1f, 1f)))
        val text = edit.encode()
        assertTrue(text.startsWith("7|"))
        assertEquals(edit, PhotoEdit.decode(text))
        assertEquals(PhotoEdit(), PhotoEdit.decode(PhotoEdit().encode()))
        val mixerOnly = PhotoEdit().with(redHue, -0.5f)
        assertEquals(mixerOnly, PhotoEdit.decode(mixerOnly.encode()))
        val curveOnly = PhotoEdit().with(CurveChannel.Red, listOf(CurvePoint(0f, 0.2f), CurvePoint(1f, 1f)))
        assertEquals(curveOnly, PhotoEdit.decode(curveOnly.encode()))
    }

    @Test
    fun editsFromBeforeTheNewToolsStillOpen() {
        // Saved by 69d07c2 and earlier (recipes, screens kept across a restart).
        val old = PhotoEdit.decode("1|1|0|2.5|0.0,0.0,1.0,1.0|Vivid|Brightness=0.3,Contrast=-0.2,Warmth=0.5")!!
        assertEquals(1, old.quarterTurns)
        assertEquals(PhotoFilter.Vivid, old.filter)
        assertEquals(0.3f, old.level(Adjustment.Brightness), 0f)
        assertEquals(-0.2f, old.level(Adjustment.Contrast), 0f)
        assertEquals(emptyMap<MixerKey, Float>(), old.mixer)
        assertEquals(emptyMap<CurveChannel, List<CurvePoint>>(), old.curves)
        assertEquals(PhotoEdit(), PhotoEdit.decode("1|0|0|0.0|0.0,0.0,1.0,1.0|None|"))
    }

    @Test
    fun brokenVersionTwoTextDecodesToNothing() {
        val good = PhotoEdit().with(redHue, 0.5f).with(CurveChannel.Red, listOf(CurvePoint(0f, 0.2f), CurvePoint(1f, 1f))).encode()
        for (text in listOf(
            good.replace("Red.Hue", "Teal.Hue"),
            good.replace("Red.Hue", "Red.Glow"),
            good.replace("Red:", "Alpha:"),
            good.replace("0.0,0.2", "0.0;0.2"),
            good.substringBeforeLast("|"),
            "$good|extra",
            "2|0|0|0|0,0,1,1|None|",
        ) + wrongLabels(good)) assertNull("\"$text\" decoded", PhotoEdit.decode(text))
    }

    /**
     * Every body length a recipe has had (version 1: 7 parts … version 7: 14), each labelled with
     * every other version: none of them may decode.
     */
    private fun wrongLabels(good: String): List<String> {
        val sizes = mapOf("1" to 7, "2" to 9, "3" to 10, "4" to 11, "5" to 12, "6" to 13, "7" to 14)
        val parts = good.split("|")
        assertEquals(sizes.getValue(parts[0]), parts.size)
        return sizes.flatMap { (_, n) ->
            val body = parts.drop(1).take(n - 1).let { it + List(maxOf(0, n - 1 - it.size)) { "" } }
            sizes.keys.filter { sizes[it] != n }.map { label -> (listOf(label) + body).joinToString("|") }
        }
    }

    @Test
    fun decodedValuesAreWithinLimits() {
        val edit = PhotoEdit.decode("2|0|0|0|0,0,1,1|None||Red.Hue=5,Blue.Luminance=-9|Rgb:0.5,1.5 -0.2,0.3")!!
        assertEquals(1f, edit.level(redHue), 0f)
        assertEquals(-1f, edit.level(MixerKey(ColorBand.Blue, MixerChannel.Luminance)), 0f)
        assertEquals("sorted and clamped", listOf(CurvePoint(0f, 0.3f), CurvePoint(0.5f, 1f)), edit.curve(CurveChannel.Rgb))
    }

    @Test
    fun onlyBrightnessAndFiltersAreInTheMatrix() {
        assertEquals(listOf(Adjustment.Brightness), Adjustment.entries.filter { it.inMatrix })
        for (a in Adjustment.entries.filter { !it.inMatrix }) assertNull("$a in the matrix", PhotoEdit().with(a, 0.5f).colorMatrix())
        assertNull(PhotoEdit().with(redHue, 1f).colorMatrix())
    }

    @Test
    fun everySliderIsInExactlyOneGroupExceptTheOldBrightness() {
        val grouped = AdjustGroup.entries.flatMap { it.adjustments }
        assertEquals(grouped.size, grouped.toSet().size)
        assertEquals(Adjustment.entries.toSet() - Adjustment.Brightness, grouped.toSet())
    }
}
