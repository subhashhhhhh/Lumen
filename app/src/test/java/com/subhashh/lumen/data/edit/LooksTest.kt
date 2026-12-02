package com.subhashh.lumen.data.edit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** Batch 5 step 1 (d5a3be4): filters as 33³ colour tables with a Strength slider. */
class LooksTest {

    private val n = Looks.Size

    private fun looked(filter: PhotoFilter, r: Float, g: Float, b: Float) = FloatArray(3).also { Looks.sample(Looks.table(filter)!!, r, g, b, it) }

    // --- The tables ---

    @Test
    fun everyFilterButNoneHasATableMadeOnce() {
        assertNull(Looks.table(PhotoFilter.None))
        for (filter in PhotoFilter.entries - PhotoFilter.None) {
            val table = Looks.table(filter)!!
            assertEquals(n * n * n * 3, table.size)
            assertTrue("$filter leaves 0 to 1", table.all { it in 0f..1f })
            assertSame("$filter baked twice", table, Looks.table(filter))
        }
    }

    @Test
    fun theTableIsLaidOutRedFastestThenGreenThenBlue() {
        // Each entry is the recipe at its own colour.
        val table = Looks.table(PhotoFilter.Cinema)!!
        val random = Random(4)
        repeat(50) {
            val (r, g, b) = Triple(random.nextInt(n), random.nextInt(n), random.nextInt(n))
            val c = floatArrayOf(r / (n - 1f), g / (n - 1f), b / (n - 1f))
            Looks.look(PhotoFilter.Cinema, c)
            val k = ((b * n + g) * n + r) * 3
            assertArrayEquals("entry $r,$g,$b", FloatArray(3) { c[it].coerceIn(0f, 1f) }, table.copyOfRange(k, k + 3), 1e-6f)
        }
    }

    @Test
    fun samplingHitsEntriesExactlyAndBlendsBetweenThem() {
        // An identity table: trilinear sampling of it gives the colour back anywhere, edges included.
        val identity = FloatArray(n * n * n * 3)
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val k = ((b * n + g) * n + r) * 3
            identity[k] = r / (n - 1f); identity[k + 1] = g / (n - 1f); identity[k + 2] = b / (n - 1f)
        }
        val out = FloatArray(3)
        val random = Random(8)
        val points = List(300) { floatArrayOf(random.nextFloat(), random.nextFloat(), random.nextFloat()) } +
            listOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), floatArrayOf(1f, 0f, 0.5f), floatArrayOf(0.999f, 1f, 0.001f))
        for (p in points) {
            Looks.sample(identity, p[0], p[1], p[2], out)
            assertArrayEquals(p.contentToString(), p, out, 1e-5f)
        }
        // Out of range reads the edge, as the GPU's clamped texture does.
        Looks.sample(identity, -0.5f, 1.7f, 0.5f, out)
        assertArrayEquals(floatArrayOf(0f, 1f, 0.5f), out, 1e-5f)
    }

    @Test
    fun theTableIsCloseToTheRecipeBetweenEntries() {
        // 33 points is enough: the table never strays far from the recipe it was baked from.
        val random = Random(6)
        for (filter in PhotoFilter.entries - PhotoFilter.None) {
            var worst = 0f
            repeat(400) {
                val c = floatArrayOf(random.nextFloat(), random.nextFloat(), random.nextFloat())
                val got = looked(filter, c[0], c[1], c[2])
                Looks.look(filter, c)
                for (i in 0 until 3) worst = maxOf(worst, abs(got[i] - c[i].coerceIn(0f, 1f)))
            }
            assertTrue("$filter: table off by $worst", worst < 0.01f)
        }
    }

    // --- What each filter does ---

    @Test
    fun blackAndWhiteFiltersHaveNoColour() {
        for (filter in listOf(PhotoFilter.Mono, PhotoFilter.Noir)) {
            val c = looked(filter, 0.8f, 0.3f, 0.1f)
            assertEquals("$filter", c[0], c[1], 1e-3f)
            assertEquals("$filter", c[1], c[2], 1e-3f)
        }
        val sepia = looked(PhotoFilter.Sepia, 0.5f, 0.5f, 0.5f)
        assertTrue("sepia isn't brown: ${sepia.contentToString()}", sepia[0] > sepia[1] && sepia[1] > sepia[2])
    }

    @Test
    fun warmFiltersWarmAndCoolOnesCool() {
        for (filter in listOf(PhotoFilter.VividWarm, PhotoFilter.Golden)) {
            val c = looked(filter, 0.5f, 0.5f, 0.5f)
            assertTrue("$filter on grey: ${c.contentToString()}", c[0] > c[2] + 0.02f)
        }
        val cool = looked(PhotoFilter.VividCool, 0.5f, 0.5f, 0.5f)
        assertTrue("VividCool on grey: ${cool.contentToString()}", cool[2] > cool[0] + 0.02f)
        for (filter in listOf(PhotoFilter.Vivid, PhotoFilter.Dramatic, PhotoFilter.Fade, PhotoFilter.Mono, PhotoFilter.Noir)) {
            val c = looked(filter, 0.5f, 0.5f, 0.5f)
            assertTrue("$filter tints grey: ${c.contentToString()}", abs(c[0] - c[1]) < 2e-3f && abs(c[1] - c[2]) < 2e-3f)
        }
    }

    @Test
    fun vividIsMoreColourfulAndFadeLess() {
        fun spread(c: FloatArray) = c.max() - c.min()
        val orange = floatArrayOf(0.8f, 0.5f, 0.3f)
        assertTrue(spread(looked(PhotoFilter.Vivid, orange[0], orange[1], orange[2])) > spread(orange) + 0.05f)
        assertTrue(spread(looked(PhotoFilter.Fade, orange[0], orange[1], orange[2])) < spread(orange) - 0.05f)
        // Fade lifts black and dims white.
        assertTrue(looked(PhotoFilter.Fade, 0f, 0f, 0f)[0] > 0.05f)
        assertTrue(looked(PhotoFilter.Fade, 1f, 1f, 1f)[0] < 0.97f)
    }

    // --- Strength, in the editor's colour maths ---

    private fun pixel(edit: PhotoEdit, r: Float, g: Float, b: Float) =
        EditColor.pixel(EditColor.params(edit), EditColor.toLinear(r), EditColor.toLinear(g), EditColor.toLinear(b))

    @Test
    fun strengthBlendsBetweenNoFilterAndTheFullFilter() {
        val random = Random(2)
        repeat(100) {
            val (r, g, b) = Triple(random.nextFloat(), random.nextFloat(), random.nextFloat())
            val none = pixel(PhotoEdit(), r, g, b)
            val full = pixel(PhotoEdit(filter = PhotoFilter.Film), r, g, b)
            val half = pixel(PhotoEdit(filter = PhotoFilter.Film, filterStrength = 0.5f), r, g, b)
            assertArrayEquals(none, pixel(PhotoEdit(filter = PhotoFilter.Film, filterStrength = 0f), r, g, b), 1e-5f)
            assertArrayEquals(looked(PhotoFilter.Film, none[0], none[1], none[2]), full, 1e-4f)
            assertArrayEquals(FloatArray(3) { (none[it] + full[it]) / 2 }, half, 1e-4f)
        }
    }

    @Test
    fun noTableAtStrengthZero() {
        assertNull(EditColor.params(PhotoEdit(filter = PhotoFilter.Vivid, filterStrength = 0f)).look)
        assertNotNull(EditColor.params(PhotoEdit(filter = PhotoFilter.Vivid, filterStrength = 0.01f)).look)
        assertNull("a filter made a colour matrix", PhotoEdit(filter = PhotoFilter.Noir).colorMatrix())
    }

    @Test
    fun theFilterComesAfterTheSliders() {
        // Mono last: whatever Warmth did, the result has no colour.
        val c = pixel(PhotoEdit(filter = PhotoFilter.Mono).with(Adjustment.Warmth, 1f).with(Adjustment.Saturation, 1f), 0.6f, 0.4f, 0.3f)
        assertEquals(c[0], c[2], 1e-3f)
    }

    // --- In the recipe ---

    @Test
    fun filterAndStrengthAreSaved() {
        for (filter in PhotoFilter.entries) {
            val edit = PhotoEdit(quarterTurns = 1, filter = filter, filterStrength = 0.35f).with(Adjustment.Contrast, 0.2f)
            assertEquals(edit, PhotoEdit.decode(edit.encode()))
        }
    }

    @Test
    fun theFirstEditorsFiltersStillOpen() {
        val v3 = PhotoEdit(filter = PhotoFilter.Vivid).with(Adjustment.Exposure, 0.1f).encode().split("|")
        fun v2(name: String) = (listOf("2") + v3.subList(1, 5) + name + v3.subList(6, 9)).joinToString("|")
        assertEquals(PhotoFilter.Golden, PhotoEdit.decode(v2("Warm"))!!.filter)
        assertEquals(PhotoFilter.VividCool, PhotoEdit.decode(v2("Cool"))!!.filter)
        for (kept in listOf("Vivid", "Fade", "Mono", "Noir", "Sepia", "None")) {
            val edit = PhotoEdit.decode(v2(kept))!!
            assertEquals(kept, edit.filter.name)
            assertEquals(1f, edit.filterStrength, 0f)
            assertEquals(0.1f, edit.level(Adjustment.Exposure), 0f)
        }
        assertEquals("an unknown filter lost the whole edit", PhotoFilter.None, PhotoEdit.decode(v2("Lomo"))!!.filter)
    }

    @Test
    fun aStrengthOutOfRangeIsClamped() {
        val parts = PhotoEdit(filter = PhotoFilter.Film).encode().split("|").toMutableList()
        parts[9] = "7"
        assertEquals(1f, PhotoEdit.decode(parts.joinToString("|"))!!.filterStrength, 0f)
        parts[9] = "-2"
        assertEquals(0f, PhotoEdit.decode(parts.joinToString("|"))!!.filterStrength, 0f)
    }

    @Test
    fun coloursCanBeCopiedWithoutTheGeometry() {
        val source = PhotoEdit(quarterTurns = 3, flipped = true, straighten = 5f, crop = CropRect(0.1f, 0.1f, 0.9f, 0.8f), filter = PhotoFilter.Cinema, filterStrength = 0.6f)
            .with(Adjustment.Shadows, 0.3f)
        val colours = source.colorsOnly()
        assertEquals(PhotoEdit(filter = PhotoFilter.Cinema, filterStrength = 0.6f).with(Adjustment.Shadows, 0.3f), colours)
        val target = PhotoEdit(quarterTurns = 1, crop = CropRect(0f, 0f, 0.5f, 0.5f)).with(Adjustment.Exposure, -0.4f)
        val pasted = target.withColorsOf(source)
        assertEquals(1, pasted.quarterTurns)
        assertEquals(CropRect(0f, 0f, 0.5f, 0.5f), pasted.crop)
        assertEquals(0f, pasted.level(Adjustment.Exposure), 0f)
        assertEquals(0.3f, pasted.level(Adjustment.Shadows), 0f)
        assertEquals(PhotoFilter.Cinema, pasted.filter)
        assertEquals(0.6f, pasted.filterStrength, 0f)
    }
}
