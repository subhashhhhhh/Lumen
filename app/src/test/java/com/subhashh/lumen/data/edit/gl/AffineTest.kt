package com.subhashh.lumen.data.edit.gl

import com.subhashh.lumen.data.edit.CropRect
import com.subhashh.lumen.data.edit.PhotoEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The editor's GPU geometry (5605b6d): plain maths that decides which stored pixels land where in a
 * saved photo. A mistake here turns, mirrors or shifts the saved picture. Plain JVM.
 */
class AffineTest {

    private fun near(expected: Double, actual: Double, what: String = "") = assertEquals(what, expected, actual, 1e-9)

    private fun assertMaps(m: Affine, x: Double, y: Double, toX: Double, toY: Double, what: String = "") {
        near(toX, m.mapX(x, y), "$what x of ($x,$y)")
        near(toY, m.mapY(x, y), "$what y of ($x,$y)")
    }

    private fun assertSame(expected: Affine, actual: Affine, what: String = "") {
        for ((x, y) in listOf(0.0 to 0.0, 1.0 to 0.0, 0.0 to 1.0, 37.5 to -12.25, -400.0 to 900.0)) {
            near(expected.mapX(x, y), actual.mapX(x, y), "$what x")
            near(expected.mapY(x, y), actual.mapY(x, y), "$what y")
        }
    }

    @Test
    fun stepsApplyInTheOrderTheyAreAdded() {
        // Translate then scale: (1,1) → (11,21) → (22,63). Scale then translate would give (12,23).
        val m = Affine.Identity.translated(10.0, 20.0).scaled(2.0, 3.0)
        assertMaps(m, 1.0, 1.0, 22.0, 63.0)
        val n = Affine.Identity.scaled(2.0, 3.0).translated(10.0, 20.0)
        assertMaps(n, 1.0, 1.0, 12.0, 23.0)
    }

    @Test
    fun aQuarterTurnIsClockwiseOnScreen() {
        // y grows downwards: right (1,0) turns to down (0,1), and down to left.
        val m = Affine.Identity.rotated(90.0)
        assertMaps(m, 1.0, 0.0, 0.0, 1.0)
        assertMaps(m, 0.0, 1.0, -1.0, 0.0)
        assertMaps(Affine.Identity.rotated(180.0), 3.0, 4.0, -3.0, -4.0)
        assertMaps(Affine.Identity.rotated(-90.0), 1.0, 0.0, 0.0, -1.0)
        assertSame(Affine.Identity.rotated(90.0).rotated(90.0).rotated(90.0).rotated(90.0), Affine.Identity, "four turns")
    }

    @Test
    fun theInverseUndoesTheTransform() {
        val random = Random(7)
        repeat(200) {
            val m = Affine.Identity
                .translated(random.nextDouble(-5000.0, 5000.0), random.nextDouble(-5000.0, 5000.0))
                .rotated(random.nextDouble(-360.0, 360.0))
                .scaled(random.nextDouble(0.01, 8.0) * if (random.nextBoolean()) -1 else 1, random.nextDouble(0.01, 8.0))
                .translated(random.nextDouble(-100.0, 100.0), 3.0)
            val back = m.then(m.inverted())
            val x = random.nextDouble(-4000.0, 4000.0)
            val y = random.nextDouble(-4000.0, 4000.0)
            assertEquals(x, back.mapX(x, y), 1e-6)
            assertEquals(y, back.mapY(x, y), 1e-6)
            val front = m.inverted().then(m)
            assertEquals(x, front.mapX(x, y), 1e-6)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun aFlatTransformHasNoInverse() {
        Affine.Identity.scaled(0.0, 1.0).inverted()
    }

    @Test
    fun scaleIsTheAreaScale() {
        near(2.0, Affine.Identity.scaled(2.0, 2.0).rotated(33.0).scale)
        near(2.0, Affine.Identity.scaled(-4.0, 1.0).scale, "a mirror still counts")
        near(0.25, Affine.Identity.scaled(0.25, 0.25).translated(1000.0, 1000.0).scale)
    }

    @Test
    fun matrixValuesAreRowMajor() {
        val m = Affine(a = 1.0, b = 2.0, c = 3.0, d = 4.0, e = 5.0, f = 6.0)
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f, 6f, 0f, 0f, 1f), m.toMat3().toList())
        assertEquals(m.toMat3().toList(), m.toMatrixValues().toList())
    }

    @Test
    fun boundsHoldTheTurnedRectangle() {
        // A 100×100 square turned 45° about its centre fits in 141.4 on each side.
        val m = Affine.Identity.translated(-50.0, -50.0).rotated(45.0).translated(50.0, 50.0)
        val box = m.bounds(0.0, 0.0, 100.0, 100.0)
        val half = 50 * Math.sqrt(2.0)
        assertEquals(PixelBox(Math.floor(50 - half).toInt(), Math.floor(50 - half).toInt(), Math.ceil(50 + half).toInt(), Math.ceil(50 + half).toInt()), box)
        // Whole pixels outwards, never inwards.
        assertEquals(PixelBox(1, -3, 5, 8), Affine.Identity.bounds(1.2, -2.5, 4.01, 7.5))
        // A mirrored rectangle's bounds are still left < right.
        assertEquals(PixelBox(-10, 0, 0, 5), Affine.Identity.scaled(-1.0, 1.0).bounds(0.0, 0.0, 10.0, 5.0))
    }


    @Test
    fun theSavedBoxIsAlwaysFilledByThePicture() {
        // Every corner of the output box comes from inside the source: no empty wedges after a straighten.
        val sw = 4000.0
        val sh = 3000.0
        for (turns in 0..3) for (flipped in listOf(false, true)) for (straighten in listOf(0f, 3f, -17.5f, PhotoEdit.MaxStraighten, -PhotoEdit.MaxStraighten)) {
            for (crop in listOf(CropRect.Full, CropRect(0f, 0f, 0.3f, 0.3f), CropRect(0.7f, 0.6f, 1f, 1f))) {
                val edit = PhotoEdit(quarterTurns = turns, flipped = flipped, straighten = straighten, crop = crop)
                val (width, height) = edit.outputSize(sw.toInt(), sh.toInt())
                val back = Affine.of(edit, sw, sh, crop, width.toDouble(), height.toDouble()).inverted()
                for ((x, y) in listOf(0.0 to 0.0, width.toDouble() to 0.0, 0.0 to height.toDouble(), width.toDouble() to height.toDouble())) {
                    val sx = back.mapX(x, y)
                    val sy = back.mapY(x, y)
                    assertTrue("$edit: output corner ($x,$y) comes from ($sx,$sy), outside the picture", sx in -0.5..sw + 0.5 && sy in -0.5..sh + 0.5)
                }
                // Saved at the source's own sharpness: one source pixel is about one output pixel.
                assertEquals("$edit scale", 1.0, Affine.of(edit, sw, sh, crop, width.toDouble(), height.toDouble()).scale, 0.01)
            }
        }
    }

    // ---- EXIF orientations: stored pixels → the picture upright ----

    private val w = 400.0
    private val h = 300.0

    /** Where the stored corners (TL, TR, BL, BR) of a w×h file end up in the upright picture. */
    private fun corners(o: Int): List<Pair<Double, Double>> {
        val m = Affine.exifOrientation(o, w, h)
        return listOf(0.0 to 0.0, w to 0.0, 0.0 to h, w to h).map { (x, y) -> m.mapX(x, y) to m.mapY(x, y) }
    }

    @Test
    fun everyOrientationTurnsTheCornersLikeTheExifStandard() {
        val W = w
        val H = h
        // Upright size: w×h for 1–4, h×w for 5–8. Stored TL, TR, BL, BR land at:
        val expected = mapOf(
            1 to listOf(0.0 to 0.0, W to 0.0, 0.0 to H, W to H),
            2 to listOf(W to 0.0, 0.0 to 0.0, W to H, 0.0 to H), // mirrored left to right
            3 to listOf(W to H, 0.0 to H, W to 0.0, 0.0 to 0.0), // upside down
            4 to listOf(0.0 to H, W to H, 0.0 to 0.0, W to 0.0), // mirrored top to bottom
            5 to listOf(0.0 to 0.0, 0.0 to W, H to 0.0, H to W), // transposed
            6 to listOf(H to 0.0, H to W, 0.0 to 0.0, 0.0 to W), // turned clockwise: TL goes top right
            7 to listOf(H to W, H to 0.0, 0.0 to W, 0.0 to 0.0), // transverse
            8 to listOf(0.0 to W, 0.0 to 0.0, H to W, H to 0.0), // turned anticlockwise: TL goes bottom left
        )
        for ((o, want) in expected) {
            val got = corners(o)
            for (i in want.indices) {
                near(want[i].first, got[i].first, "orientation $o corner $i x")
                near(want[i].second, got[i].second, "orientation $o corner $i y")
            }
        }
    }

    @Test
    fun everyOrientationFillsTheUprightPictureExactly() {
        for (o in 1..8) {
            val upright = Affine.exifOrientation(o, w, h).bounds(0.0, 0.0, w, h)
            val (uw, uh) = if (Affine.swapsSides(o)) h to w else w to h
            assertEquals("orientation $o", PixelBox(0, 0, uw.toInt(), uh.toInt()), upright)
            near(1.0, Affine.exifOrientation(o, w, h).scale, "orientation $o resizes")
        }
    }

    @Test
    fun onlyTheQuarterTurnsSwapSides() {
        for (o in -1..10) assertEquals("orientation $o", o in 5..8, Affine.swapsSides(o))
    }

    @Test
    fun unknownOrientationsLeaveThePictureAlone() {
        for (o in listOf(0, -1, 9, 255)) assertEquals("orientation $o", Affine.Identity, Affine.exifOrientation(o, w, h))
    }

    // ---- Boxes and tiles ----

    @Test
    fun pixelBoxes() {
        val box = PixelBox(10, 20, 30, 60)
        assertEquals(20, box.width)
        assertEquals(40, box.height)
        assertEquals(PixelBox(7, 17, 33, 63), box.expanded(3))
        assertEquals(PixelBox(0, 0, 25, 50), PixelBox(-5, -1, 100, 200).clamped(25, 50))
        assertFalse(box.isEmpty)
        assertTrue(PixelBox(5, 5, 5, 9).isEmpty)
        assertTrue(PixelBox(5, 5, 9, 4).isEmpty)
        assertTrue("a box wholly outside the picture", PixelBox(120, 0, 140, 10).clamped(100, 100).isEmpty)
    }

    @Test
    fun tilesCoverEveryPixelOnceRowByRow() {
        for ((width, height, size) in listOf(Triple(1, 1, 2048), Triple(2048, 2048, 2048), Triple(2049, 2047, 2048), Triple(8160, 6120, 2048), Triple(10, 7, 3), Triple(5, 1, 1))) {
            val tiles = Tiles.of(width, height, size)
            val seen = IntArray(width * height)
            for (t in tiles) {
                assertTrue("$t too big", t.width in 1..size && t.height in 1..size)
                for (y in t.top until t.bottom) for (x in t.left until t.right) seen[y * width + x]++
            }
            assertTrue("${width}×$height in $size: a pixel drawn ${seen.min()}–${seen.max()} times", seen.all { it == 1 })
            // Row by row: tops never go back, lefts grow within a row.
            for ((p, q) in tiles.zipWithNext()) assertTrue("$p then $q", q.top > p.top || (q.top == p.top && q.left == p.right))
            val across = (width + size - 1) / size
            val down = (height + size - 1) / size
            assertEquals(across * down, tiles.size)
        }
    }

    @Test
    fun anEmptyPictureHasNoTiles() {
        assertTrue(Tiles.of(0, 100, 64).isEmpty())
        assertTrue(Tiles.of(100, 0, 64).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun tilesNeedASize() {
        Tiles.of(10, 10, 0)
    }

    @Test
    fun sampleSizeNeverDecodesTooFewPixels() {
        assertEquals(1, Tiles.sampleSize(4.0))
        assertEquals(1, Tiles.sampleSize(1.0))
        assertEquals(1, Tiles.sampleSize(0.51))
        assertEquals(2, Tiles.sampleSize(0.5))
        assertEquals(2, Tiles.sampleSize(0.3))
        assertEquals(4, Tiles.sampleSize(0.25))
        assertEquals(4, Tiles.sampleSize(0.2))
        assertEquals(64, Tiles.sampleSize(0.0001))
        assertEquals(64, Tiles.sampleSize(0.0))
        // Whatever the scale: at least one decoded pixel per output pixel, and the next size up would give less.
        var s = 1.5
        while (s > 1.0 / 64) {
            val n = Tiles.sampleSize(s)
            assertTrue("scale $s sample $n", s * n <= 1.0 || n == 1)
            assertTrue("scale $s sample $n too small", s * n * 2 > 1.0 || n == 64)
            s *= 0.93
        }
    }
}
