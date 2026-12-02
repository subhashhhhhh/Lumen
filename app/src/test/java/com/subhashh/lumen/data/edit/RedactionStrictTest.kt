package com.subhashh.lumen.data.edit

import android.graphics.Bitmap
import android.graphics.Color
import com.subhashh.lumen.data.edit.gl.Affine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Redaction (9f76976): what's covered can't come back, whatever else the edit does. Robolectric
 * for Bitmap; the shapes are checked against an independent inside test, not Redactor's own.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RedactionStrictTest {
    private val red = Color.rgb(230, 20, 20)

    private fun noise(w: Int, h: Int, seed: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        val r = Random(seed)
        val px = IntArray(w * h) { (0xFF shl 24) or r.nextInt(0x1000000) }
        setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun toPhoto(w: Int, h: Int) = Affine(a = 1.0 / w, e = 1.0 / h)

    /** A turned rectangle (centre, half sizes in pixels, degrees) as a redaction on a w×h photo. */
    private fun turned(target: Redaction.Target, cx: Double, cy: Double, hw: Double, hh: Double, deg: Double, w: Int, h: Int, oval: Boolean = false, fill: Redaction.Fill = Redaction.Fill.Solid): Redaction {
        val a = Math.toRadians(deg); val c = cos(a); val s = sin(a)
        fun p(u: Double, v: Double) = (cx + u * c - v * s) to (cy + u * s + v * c)
        val (x0, y0) = p(-hw, -hh); val (x1, y1) = p(hw, -hh); val (x2, y2) = p(-hw, hh)
        return Redaction(target, (x0 / w).toFloat(), (y0 / h).toFloat(), (x1 / w).toFloat(), (y1 / h).toFloat(), (x2 / w).toFloat(), (y2 / h).toFloat(), oval, fill)
    }

    /** Independent inside test, in pixels: rectangle or inscribed ellipse turned by [deg]. */
    private fun insideShape(x: Double, y: Double, cx: Double, cy: Double, hw: Double, hh: Double, deg: Double, oval: Boolean): Boolean {
        val a = Math.toRadians(deg)
        val dx = x - cx; val dy = y - cy
        val u = dx * cos(a) + dy * sin(a)
        val v = -dx * sin(a) + dy * cos(a)
        return if (oval) (u / hw) * (u / hw) + (v / hh) * (v / hh) <= 1.0 else kotlin.math.abs(u) <= hw && kotlin.math.abs(v) <= hh
    }

    @Test
    fun aSolidCoverLeavesNoPixelItTouchesAndStaysCloseToItsShape() {
        val w = 160; val h = 120
        for (oval in listOf(false, true)) for (deg in listOf(0.0, 9.0, 33.0, 45.0, 90.0, 121.0)) for ((hw, hh) in listOf(30.0 to 8.0, 4.0 to 2.5, 25.0 to 25.0)) {
            val cx = 80.3; val cy = 61.7
            val bmp = noise(w, h, 1)
            val before = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
            val r = turned(Redaction.Target.Area, cx, cy, hw, hh, deg, w, h, oval, fill = Redaction.Fill.Solid).copy(color = Color.rgb(1, 2, 3))
            Redactor.apply(bmp, listOf(r), toPhoto(w, h))
            val after = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
            val what = "oval=$oval deg=$deg size=${hw}x$hh"
            for (y in 0 until h) for (x in 0 until w) {
                // Any of 9 points across the pixel inside the shape: the pixel shows part of it.
                val touched = (0..2).any { i -> (0..2).any { j -> insideShape(x + 0.05 + 0.45 * i, y + 0.05 + 0.45 * j, cx, cy, hw, hh, deg, oval) } }
                val covered = after[y * w + x] == Color.rgb(1, 2, 3)
                if (touched) assertTrue("$what: pixel $x,$y shows part of the shape", covered)
                // Not more than ~2 pixels beyond it.
                val near = (-2..2).any { i -> (-2..2).any { j -> insideShape(x + 0.5 + i, y + 0.5 + j, cx, cy, hw, hh, deg, oval) } }
                if (!near) assertEquals("$what: pixel $x,$y far outside was changed", before[y * w + x], after[y * w + x])
            }
        }
    }

    @Test
    fun textIsAlwaysASolidBoxWhateverItsRecipeSays() {
        val r = Redaction.box(Redaction.Target.Text, 0.2f, 0.2f, 0.6f, 0.4f, fill = Redaction.Fill.Blur)
        assertEquals(Redaction.Fill.Solid, r.safeFill)
        val tampered = Redaction.decode(r.encode().replace(":Solid:", ":Blur:"))!!
        assertEquals(Redaction.Fill.Solid, tampered.safeFill)
        val bmp = noise(100, 100, 2)
        Redactor.apply(bmp, listOf(tampered, Redaction.box(Redaction.Target.Text, 0.6f, 0.6f, 0.9f, 0.9f, fill = Redaction.Fill.Pixelate)), toPhoto(100, 100))
        val colours = HashSet<Int>()
        for (y in 22 until 38) for (x in 22 until 58) colours += bmp.getPixel(x, y)
        for (y in 62 until 88) for (x in 62 until 88) colours += bmp.getPixel(x, y)
        assertEquals(setOf(Redaction.Black), colours)
    }

    @Test
    fun aCoverIsAlwaysOpaque() {
        val r = Redaction.decode("Area:0.1,0.1,0.9,0.1,0.1,0.9:0:Solid:00ff0000")!!
        val bmp = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888) // fully transparent
        Redactor.apply(bmp, listOf(r), toPhoto(50, 50))
        assertEquals(255, Color.alpha(bmp.getPixel(25, 25)))
        // Pixelating a transparent area can't leave it see-through either.
        val face = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)
        Redactor.apply(face, listOf(Redaction.box(Redaction.Target.Face, 0.1f, 0.1f, 0.9f, 0.9f, fill = Redaction.Fill.Pixelate)), toPhoto(50, 50))
        assertEquals(255, Color.alpha(face.getPixel(25, 25)))
    }

    @Test
    fun aPixelatedFaceHasAtMostSevenBlocksAcrossAndEachIsOneColour() {
        val bmp = noise(140, 140, 3)
        Redactor.apply(bmp, listOf(Redaction.box(Redaction.Target.Face, 0.25f, 0.25f, 0.75f, 0.75f, fill = Redaction.Fill.Pixelate)), toPhoto(140, 140))
        for (y in 40 until 100 step 7) {
            val row = (36 until 104).map { bmp.getPixel(it, y) }
            var changes = 0
            for (i in 1 until row.size) if (row[i] != row[i - 1]) changes++
            assertTrue("row $y: $changes colour changes", changes <= Redactor.PixelBlocks - 1)
        }
    }

    @Test
    fun aBlurredFaceKeepsNoFineDetail() {
        // A 2-pixel checkerboard (fine print, eyes): after the blur, almost flat.
        val n = 120
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        for (y in 0 until n) for (x in 0 until n) bmp.setPixel(x, y, if ((x / 2 + y / 2) % 2 == 0) Color.WHITE else Color.BLACK)
        Redactor.apply(bmp, listOf(Redaction.box(Redaction.Target.Face, 0.2f, 0.2f, 0.8f, 0.8f, fill = Redaction.Fill.Blur)), toPhoto(n, n))
        var min = 255; var max = 0
        for (y in 40 until 80) for (x in 40 until 80) { val g = Color.green(bmp.getPixel(x, y)); min = minOf(min, g); max = maxOf(max, g) }
        assertTrue("left $min..$max", max - min <= 6)
    }

    /** [r] applied to [bmp] split into vertical tiles at [cuts], each tile on its own (as the GPU save does). */
    private fun inTiles(bmp: Bitmap, rs: List<Redaction>, cuts: List<Int>, covers: List<Redactor.Cover?>? = null): IntArray {
        val w = bmp.width; val h = bmp.height
        val out = IntArray(w * h)
        val edges = listOf(0) + cuts + w
        for (k in 0 until edges.size - 1) {
            val left = edges[k]; val tw = edges[k + 1] - left
            val tile = Bitmap.createBitmap(bmp, left, 0, tw, h).copy(Bitmap.Config.ARGB_8888, true)
            Redactor.apply(tile, rs, Affine(c = left.toDouble()).then(toPhoto(w, h)), covers)
            val px = IntArray(tw * h).also { tile.getPixels(it, 0, tw, 0, 0, tw, h) }
            for (y in 0 until h) System.arraycopy(px, y * tw, out, y * w + left, tw)
        }
        return out
    }

    @Test
    fun aSaveInTilesCoversExactlyLikeTheWholePhoto() {
        // The GPU save covers each tile as it's read. A face across a tile edge must come out as
        // in the preview: no seam, no block that suddenly shows more of the face.
        val w = 240; val h = 120
        for (fill in Redaction.Fill.entries) {
            val r = Redaction.box(Redaction.Target.Face, 0.3f, 0.2f, 0.7f, 0.8f, oval = fill != Redaction.Fill.Solid, fill = fill)
            val whole = noise(w, h, 4).also { Redactor.apply(it, listOf(r), toPhoto(w, h)) }
            val wholePx = IntArray(w * h).also { whole.getPixels(it, 0, w, 0, 0, w, h) }
            // Covers worked out once from the whole photo (b354272), as GlExport does.
            val covers = Redactor.covers(noise(w, h, 4), listOf(r), toPhoto(w, h))
            val tiled = inTiles(noise(w, h, 4), listOf(r), listOf(101, 130), covers)
            var differ = 0
            for (i in wholePx.indices) {
                val a = wholePx[i]; val b = tiled[i]
                if (listOf(16, 8, 0).any { s -> kotlin.math.abs(((a shr s) and 0xFF) - ((b shr s) and 0xFF)) > 2 }) differ++
            }
            assertEquals("$fill: pixels that differ between tiled and whole", 0, differ)
        }
    }

    @Test
    fun nothingUnderASolidCoverReachesTheSavedPhotoThroughAnyEdit() {
        // Two photos that differ only under the cover save to the same pixels, with turns, crop,
        // straightening, colours, masks and Fit's blurred fill (made from the photo itself).
        val w = 200; val h = 120
        val r = Redaction.box(Redaction.Target.Area, 0.3f, 0.3f, 0.55f, 0.7f)
        val a = noise(w, h, 5)
        val b = a.copy(Bitmap.Config.ARGB_8888, true)
        val rnd = Random(6)
        for (y in 37 until 83) for (x in 61 until 109) b.setPixel(x, y, (0xFF shl 24) or rnd.nextInt(0x1000000))
        val edits = listOf(
            PhotoEdit(redactions = listOf(r)),
            PhotoEdit(quarterTurns = 1, flipped = true, straighten = 4f, crop = CropRect(0.1f, 0.05f, 0.9f, 0.95f), redactions = listOf(r))
                .with(Adjustment.Exposure, 0.3f).with(Adjustment.Contrast, 0.4f),
            PhotoEdit(padding = Padding(9f / 16f, PaddingFill.Blur), redactions = listOf(r)),
            PhotoEdit(padding = Padding(1f, PaddingFill.Edge), redactions = listOf(r)),
            PhotoEdit(masks = listOf(EditMask(MaskArea.Radial(0.4f, 0.5f, 0.2f, 0.2f), adjustments = mapOf(Adjustment.Exposure to 0.5f))), redactions = listOf(r)),
        )
        for (edit in edits) {
            val oa = PhotoEditRenderer.render(a, edit)
            val ob = PhotoEditRenderer.render(b, edit)
            assertEquals(oa.width, ob.width)
            val pa = IntArray(oa.width * oa.height).also { oa.getPixels(it, 0, oa.width, 0, 0, oa.width, oa.height) }
            val pb = IntArray(ob.width * ob.height).also { ob.getPixels(it, 0, ob.width, 0, 0, ob.width, ob.height) }
            val differ = pa.indices.count { pa[it] != pb[it] }
            assertEquals("${edit.encode().take(60)}: pixels that show what's under the cover", 0, differ)
        }
        // And the photo passed in is never changed.
        assertTrue(a.getPixel(80, 60) != Redaction.Black)
    }

    @Test
    fun theCoverFollowsThePhotoThroughEveryGeometry() {
        // A red marker, covered: no red anywhere in the saved photo, whatever the turn, flip, straightening or crop.
        val w = 200; val h = 100
        for (turns in 0..3) for (flipped in listOf(false, true)) for (straighten in listOf(0f, -6f)) {
            val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
            for (x in 40..52) for (y in 20..30) src.setPixel(x, y, red)
            val r = Redaction.box(Redaction.Target.Area, 40f / w, 20f / h, 53f / w, 31f / h)
            val out = PhotoEditRenderer.render(src, PhotoEdit(quarterTurns = turns, flipped = flipped, straighten = straighten, crop = CropRect(0.05f, 0.05f, 0.95f, 0.95f), redactions = listOf(r)))
            var reds = 0
            for (y in 0 until out.height) for (x in 0 until out.width) { val c = out.getPixel(x, y); if (Color.red(c) > Color.green(c) + 40) reds++ }
            assertEquals("turns=$turns flipped=$flipped straighten=$straighten", 0, reds)
        }
    }

    @Test
    fun aSlantedTextLineIsCoveredAlongItsSlantWithRoomAboveAndBelow() {
        // OCR corners of a line at 20°, 80×12 px: the cover reaches 20 % of its height beyond each side.
        val w = 200; val h = 150
        val a = Math.toRadians(20.0)
        fun at(u: Double, v: Double) = floatArrayOf((50 + u * cos(a) - v * sin(a)).toFloat(), (60 + u * sin(a) + v * cos(a)).toFloat())
        val corners = at(0.0, 0.0) + at(80.0, 0.0) + at(80.0, 12.0) + at(0.0, 12.0)
        val r = Redaction.textLine(corners, w, h)
        val bmp = noise(w, h, 7)
        Redactor.apply(bmp, listOf(r), toPhoto(w, h))
        // Every point of the grown line (−2.4..14.4 down, −2.4..82.4 along) is black.
        var u = -2.2
        while (u <= 82.2) {
            var v = -2.2
            while (v <= 14.2) {
                val (x, y) = at(u, v).let { it[0].toInt() to it[1].toInt() }
                assertEquals("u=$u v=$v", Redaction.Black, bmp.getPixel(x, y))
                v += 0.7
            }
            u += 0.7
        }
        // Well off the line: untouched.
        val (fx, fy) = at(40.0, 30.0).let { it[0].toInt() to it[1].toInt() }
        assertTrue(bmp.getPixel(fx, fy) != Redaction.Black)
    }

    @Test
    fun recipesKeepEveryRedactionUpToTheLimitAndDropBrokenOnes() {
        val many = List(Redaction.Max + 25) { Redaction.box(Redaction.Target.Text, it / 1000f, 0.1f, it / 1000f + 0.01f, 0.12f) }
        val back = PhotoEdit.decode(PhotoEdit(redactions = many).encode())!!
        assertEquals(many.take(Redaction.Max), back.redactions)
        assertNull(Redaction.decode("Area:NaN,0,1,0,0,1:0:Solid:ff000000"))
        assertNull(Redaction.decode("Area:0,0,Infinity,0,0,1:0:Solid:ff000000"))
        assertNull(Redaction.decode("Plate:0,0,1,0,0,1:0:Solid:ff000000"))
        assertNull(Redaction.decode("Area:0,0,1,0,0:0:Solid:ff000000"))
        // A degenerate (flat) shape covers nothing and doesn't throw.
        val flat = Redaction(Redaction.Target.Area, 0.5f, 0.5f, 0.6f, 0.5f, 0.55f, 0.5f)
        val bmp = noise(40, 40, 8)
        Redactor.apply(bmp, listOf(flat), toPhoto(40, 40))
        assertTrue(PhotoEdit(redactions = listOf(flat)).isRedacted)
    }

    @Test
    fun manyLinesOnABigScreenshotFinishQuickly() {
        // A 1080×2400 screenshot with the 400-line limit: well under a few seconds on the CPU.
        val w = 1080; val h = 2400
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val lines = List(Redaction.Max) { i -> Redaction.box(Redaction.Target.Text, 0.05f, (i * 6f) / h, 0.95f, (i * 6f + 5f) / h) }
        val start = System.nanoTime()
        Redactor.apply(bmp, lines, toPhoto(w, h))
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("$ms ms", ms < 15_000)
    }

    @Test
    fun coversFromASmallerReferenceStillHideTheFaceInEveryTile() {
        // GlExport works the covers out from a 2048 px decode and paints them into full-size tiles.
        // Here: reference at half size, tiles at full size. Seam-free, and still nothing fine shows.
        val w = 400; val h = 240
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) for (x in 0 until w) full.setPixel(x, y, if ((x / 2 + y / 2) % 2 == 0) Color.WHITE else Color.BLACK)
        val reference = Bitmap.createScaledBitmap(full, w / 2, h / 2, true)
        for (fill in listOf(Redaction.Fill.Pixelate, Redaction.Fill.Blur)) {
            val r = Redaction.box(Redaction.Target.Face, 0.3f, 0.2f, 0.7f, 0.8f, fill = fill)
            val covers = Redactor.covers(reference, listOf(r), toPhoto(w / 2, h / 2))
            val tiled = inTiles(full.copy(Bitmap.Config.ARGB_8888, true), listOf(r), listOf(150, 201, 260), covers)
            // Across each tile edge inside the face: neighbours agree (no seam).
            for (cut in listOf(150, 201, 260)) for (y in 60 until 180) {
                val a = tiled[y * w + cut - 1]; val b = tiled[y * w + cut]
                val step = listOf(16, 8, 0).maxOf { s -> kotlin.math.abs(((a shr s) and 0xFF) - ((b shr s) and 0xFF)) }
                if (fill == Redaction.Fill.Blur) assertTrue("$fill seam at x=$cut y=$y: $step", step <= 8)
            }
            // The 2 px checkerboard is gone inside.
            var min = 255; var max = 0
            for (y in 80 until 160) for (x in 150 until 250) { val g = Color.green(tiled[y * w + x]); min = minOf(min, g); max = maxOf(max, g) }
            if (fill == Redaction.Fill.Blur) assertTrue("$fill left $min..$max", max - min <= 8)
            else {
                // Pixelate: at most 7 blocks across the face's shorter side, so few distinct colours along a row.
                val row = (125 until 275).map { tiled[120 * w + it] }
                var changes = 0
                for (i in 1 until row.size) if (row[i] != row[i - 1]) changes++
                assertTrue("$fill row changes $changes", changes <= 10)
            }
        }
    }

    @Test
    fun noRecipeCanMakeAFaceCoverWeakerThanTheSafeMinimum() {
        // Hand-edited or broken strengths: clamped to 0 at worst, which is still 8 blocks and a 0.16 blur.
        val base = Redaction.box(Redaction.Target.Face, 0.25f, 0.25f, 0.75f, 0.75f, fill = Redaction.Fill.Pixelate).encode()
        val weakest = Redaction.decode(base.substringBeforeLast(":") + ":-9")!!
        assertEquals(0f, weakest.strength, 0f)
        assertNull(Redaction.decode(base.substringBeforeLast(":") + ":NaN"))
        val bmp = noise(140, 140, 9)
        Redactor.apply(bmp, listOf(weakest), toPhoto(140, 140))
        for (y in 40 until 100 step 7) {
            val row = (36 until 104).map { bmp.getPixel(it, y) }
            var changes = 0
            for (i in 1 until row.size) if (row[i] != row[i - 1]) changes++
            assertTrue("row $y: $changes colour changes at the weakest strength", changes <= 8)
        }
        // The weakest blur still flattens a 2-pixel checkerboard.
        val n = 120
        val board = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        for (y in 0 until n) for (x in 0 until n) board.setPixel(x, y, if ((x / 2 + y / 2) % 2 == 0) Color.WHITE else Color.BLACK)
        val blur = Redaction.box(Redaction.Target.Face, 0.2f, 0.2f, 0.8f, 0.8f, fill = Redaction.Fill.Blur).copy(strength = 0f)
        Redactor.apply(board, listOf(blur), toPhoto(n, n))
        var min = 255; var max = 0
        for (y in 40 until 80) for (x in 40 until 80) { val g = Color.green(board.getPixel(x, y)); min = minOf(min, g); max = maxOf(max, g) }
        assertTrue("weakest blur left $min..$max", max - min <= 10)
    }

    @Test
    fun olderRecipesKeepTheCoverTheyWereMadeWithAndTextIgnoresStrength() {
        val old = "Face:0.1,0.1,0.9,0.1,0.1,0.9:1:Pixelate:ff000000"
        assertEquals(Redaction.DefaultStrength, Redaction.decode(old)!!.strength, 0f)
        assertEquals(7f, Redactor.blocks(Redaction.DefaultStrength), 1e-4f)
        assertEquals(0.22f, Redactor.blurShare(Redaction.DefaultStrength), 1e-4f)
        val text = Redaction.box(Redaction.Target.Text, 0.2f, 0.2f, 0.8f, 0.8f, fill = Redaction.Fill.Blur).copy(strength = 0f)
        val bmp = noise(60, 60, 10)
        Redactor.apply(bmp, listOf(text), toPhoto(60, 60))
        assertEquals(Redaction.Black, bmp.getPixel(30, 30))
        assertEquals(Redaction.Black, bmp.getPixel(14, 45))
    }
}
