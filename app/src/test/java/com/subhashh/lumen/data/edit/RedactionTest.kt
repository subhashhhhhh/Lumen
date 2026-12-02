package com.subhashh.lumen.data.edit

import com.subhashh.lumen.data.edit.gl.Affine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RedactionTest {
    private val size = 100
    // Pixel to photo fractions for a size×size picture, and back.
    private val toPhoto = Affine(a = 1.0 / size, e = 1.0 / size)

    /** A picture of noise, so every covered pixel visibly changes. */
    private fun noise(seed: Int = 1) = Random(seed).let { r -> IntArray(size * size) { (0xFF shl 24) or r.nextInt(0x1000000) } }

    private fun covered(pixels: IntArray, r: Redaction): IntArray {
        val region = Redactor.Region.of(r, toPhoto.inverted(), size, size)!!
        val part = IntArray(region.width * region.height) { i -> pixels[(region.top + i / region.width) * size + region.left + i % region.width] }
        Redactor.cover(part, region, r)
        val out = pixels.copyOf()
        for (i in part.indices) out[(region.top + i / region.width) * size + region.left + i % region.width] = part[i]
        return out
    }

    @Test
    fun aSolidBoxCoversEveryPixelInsideItAndNothingOutside() {
        val before = noise()
        val after = covered(before, Redaction.box(Redaction.Target.Area, 0.2f, 0.3f, 0.6f, 0.5f))
        for (y in 0 until size) for (x in 0 until size) {
            val i = y * size + x
            val inside = x in 20 until 60 && y in 30 until 50
            val nearEdge = x in 19..60 && y in 29..50
            if (inside) assertEquals("($x, $y)", Redaction.Black, after[i])
            else if (!nearEdge) assertEquals("($x, $y)", before[i], after[i])
        }
    }

    @Test
    fun textIsAlwaysASolidBoxWhateverTheRecipeSays() {
        val text = Redaction.box(Redaction.Target.Text, 0.1f, 0.1f, 0.9f, 0.2f, fill = Redaction.Fill.Blur)
        assertEquals(Redaction.Fill.Solid, text.safeFill)
        val after = covered(noise(), text)
        for (y in 11 until 19) for (x in 11 until 89) assertEquals(Redaction.Black, after[y * size + x])
        // And it decodes as solid too.
        assertEquals(Redaction.Fill.Solid, Redaction.decode(text.encode())!!.safeFill)
    }

    @Test
    fun aSlantedLineIsCoveredAlongItsSlant() {
        // A line from (20, 40) to (80, 60), 10 px tall, as the text reader gives corners.
        val corners = floatArrayOf(20f, 40f, 80f, 60f, 77f, 70f, 17f, 50f)
        val line = Redaction.textLine(corners, size, size, grow = 0f)
        val after = covered(noise(), line)
        // Points along its middle are covered…
        for (t in 1..9) {
            val x = (18.5f + 60f * t / 10).toInt()
            val y = (45f + 20f * t / 10).toInt()
            assertEquals("($x, $y)", Redaction.Black, after[y * size + x])
        }
        // …and the corners of its bounding box (off the slant) are not.
        val before = noise()
        assertEquals(before[68 * size + 20], after[68 * size + 20])
        assertEquals(before[41 * size + 79], after[41 * size + 79])
    }

    @Test
    fun aPixelatedFaceKeepsNoDetail() {
        val face = Redaction.box(Redaction.Target.Face, 0.2f, 0.2f, 0.8f, 0.8f, fill = Redaction.Fill.Pixelate)
        val after = covered(noise(), face)
        // Inside, only blocks: at most PixelBlocks² colours, each a flat average.
        val colours = HashSet<Int>()
        for (y in 21 until 79) for (x in 21 until 79) colours += after[y * size + x]
        assertTrue("${colours.size}", colours.size <= Redactor.PixelBlocks * Redactor.PixelBlocks)
        // Neighbours in one block are identical.
        assertEquals(after[25 * size + 25], after[26 * size + 26])
    }

    @Test
    fun aBlurredFaceIsSmoothedFarBeyondTheNoise() {
        val face = Redaction.box(Redaction.Target.Face, 0.2f, 0.2f, 0.8f, 0.8f, oval = true, fill = Redaction.Fill.Blur)
        val before = noise()
        val after = covered(before, face)
        // Noise jumps ~85 levels between neighbours; the blur leaves a few at most in the middle.
        var jump = 0
        for (x in 40 until 60) jump = maxOf(jump, kotlin.math.abs(((after[50 * size + x] shr 8) and 0xFF) - ((after[50 * size + x + 1] shr 8) and 0xFF)))
        assertTrue("$jump", jump <= 6)
        // An oval: the box's corner is left alone.
        assertEquals(before[21 * size + 21], after[21 * size + 21])
        assertNotEquals(before[50 * size + 50], after[50 * size + 50])
    }

    @Test
    fun redactionsSurviveTheRecipeAndBrokenOnesAreDropped() {
        val edit = PhotoEdit(
            adjustments = mapOf(Adjustment.Exposure to 0.2f),
            redactions = listOf(
                Redaction.box(Redaction.Target.Face, 0.1f, 0.1f, 0.3f, 0.3f, oval = true, fill = Redaction.Fill.Pixelate),
                Redaction.box(Redaction.Target.Area, 0.5f, 0.5f, 0.9f, 0.6f, color = 0xFFFFFFFF.toInt()),
            ),
        )
        assertEquals(edit, PhotoEdit.decode(edit.encode()))
        assertNull(Redaction.decode("Text:NaN,0,1,0,0,1:0:Solid:ff000000"))
        assertNull(Redaction.decode("Text:0,0,1,0:0:Solid:ff000000"))
        // A translucent colour is made opaque: a see-through box hides nothing.
        assertEquals(0xFF112233.toInt(), Redaction.decode("Area:0,0,1,0,0,1:0:Solid:00112233")!!.color)
    }

    @Test
    fun olderRecipesOpenWithoutRedactions() {
        val v5 = PhotoEdit(adjustments = mapOf(Adjustment.Exposure to 0.5f)).encode().split("|").dropLast(2).toMutableList().also { it[0] = "5" }.joinToString("|")
        assertEquals(PhotoEdit(adjustments = mapOf(Adjustment.Exposure to 0.5f)), PhotoEdit.decode(v5))
    }

    @Test
    fun colourPresetsNeverCarryRedactions() {
        val edit = PhotoEdit(redactions = listOf(Redaction.box(Redaction.Target.Area, 0f, 0f, 1f, 1f)))
        assertTrue(edit.colorsOnly().redactions.isEmpty())
        assertEquals(edit.redactions, edit.withColorsOf(PhotoEdit(adjustments = mapOf(Adjustment.Exposure to 0.1f))).redactions)
    }

    /** [r] covered over [pixels] one horizontal band of [band] rows at a time, as the GPU save's tiles do. */
    private fun inBands(pixels: IntArray, r: Redaction, band: Int, covers: List<Redactor.Cover?>?): IntArray {
        val out = pixels.copyOf()
        var top = 0
        while (top < size) {
            val rows = minOf(band, size - top)
            // This band alone, its pixels mapped to the photo's fractions.
            val toPhoto = Affine(a = 1.0 / size, e = 1.0 / size, f = top.toDouble() / size)
            val region = Redactor.Region.of(r, toPhoto.inverted(), size, rows)
            if (region != null) {
                val part = IntArray(region.width * region.height) { i -> out[(top + region.top + i / region.width) * size + region.left + i % region.width] }
                Redactor.cover(part, region, r, covers?.get(0), toPhoto)
                for (i in part.indices) out[(top + region.top + i / region.width) * size + region.left + i % region.width] = part[i]
            }
            top += rows
        }
        return out
    }

    private fun coversOf(pixels: IntArray, r: Redaction) = Redactor.covers(size, size, listOf(r), toPhoto) { region, out ->
        for (i in out.indices) out[i] = pixels[(region.top + i / region.width) * size + region.left + i % region.width]
    }

    @Test
    fun tilesCoverAFaceExactlyAsTheWholePhotoDoes() {
        for (fill in listOf(Redaction.Fill.Pixelate, Redaction.Fill.Blur)) {
            val face = Redaction.box(Redaction.Target.Face, 0.2f, 0.25f, 0.8f, 0.75f, oval = true, fill = fill)
            val before = noise(3)
            val whole = covered(before, face)
            val tiled = inBands(before, face, 37, coversOf(before, face))
            assertTrue("$fill: tiles differ from the whole photo", whole.contentEquals(tiled))
            // Without the whole photo's covers, a face across tiles shows a seam (what this prevents).
            assertTrue(!whole.contentEquals(inBands(before, face, 37, null)))
        }
    }

    @Test
    fun upiIdsAndEmailsAreFoundWhole() {
        fun found(text: String) = com.subhashh.lumen.ui.editor.RedactFound.sensitiveSpans(text).map { text.substring(it) }
        assertEquals(listOf("sam.taylor@example.com"), found("mail sam.taylor@example.com now"))
        assertEquals(listOf("ravi.k@okaxis"), found("Pay to ravi.k@okaxis"))
        assertEquals(listOf("9876543210@ybl"), found("UPI 9876543210@ybl"))
        assertEquals(listOf("elon@x.com"), found("dm elon@x.com"))
        assertEquals(listOf("a@b.io"), found("a@b.io"))
        // A mention alone isn't private; a short price isn't either.
        assertEquals(emptyList<String>(), found("thanks @sam, it was 450"))
    }

    @Test
    fun redactedCopiesLeavePersonalTagsBehind() {
        val personal = com.subhashh.lumen.data.ImageExport.CopiedTags.filter(com.subhashh.lumen.data.ImageExport::isPersonalTag).toSet()
        for (tag in listOf("GPSLatitude", "GPSLongitude", "Artist", "CameraOwnerName", "BodySerialNumber", "LensSerialNumber", "ImageDescription", "UserComment")) {
            assertTrue(tag, tag in personal)
        }
        // The camera, the exposure and the date still go with it.
        for (tag in listOf("Make", "Model", "DateTimeOriginal", "FNumber", "ExposureTime")) assertTrue(tag, tag !in personal)
    }

    @Test
    fun strengthSurvivesTheRecipeAndNeverGoesBelowSafe() {
        val r = Redaction.box(Redaction.Target.Face, 0.1f, 0.1f, 0.4f, 0.5f, oval = true, fill = Redaction.Fill.Blur).copy(strength = 0.8f)
        assertEquals(r, Redaction.decode(r.encode()))
        // Recipes from before the slider: the cover they were made with.
        assertEquals(Redaction.DefaultStrength, Redaction.decode("Face:0,0,1,0,0,1:1:Pixelate:ff000000")!!.strength)
        assertEquals(Redactor.PixelBlocks.toFloat(), Redactor.blocks(Redaction.DefaultStrength), 1e-4f)
        assertEquals(Redactor.BlurShare, Redactor.blurShare(Redaction.DefaultStrength), 1e-4f)
        // A hand-edited strength is held to 0..1, and the weakest is still the safe minimum.
        assertEquals(0f, Redaction.decode("Face:0,0,1,0,0,1:1:Pixelate:ff000000:-5")!!.strength)
        assertEquals(1f, Redaction.decode("Face:0,0,1,0,0,1:1:Pixelate:ff000000:7")!!.strength)
        assertNull(Redaction.decode("Face:0,0,1,0,0,1:1:Pixelate:ff000000:NaN"))
        assertEquals(Redactor.WeakestBlocks, Redactor.blocks(-3f), 1e-4f)
        assertEquals(Redactor.WeakestBlur, Redactor.blurShare(-3f), 1e-4f)
        assertTrue(Redactor.blocks(1f) < Redactor.blocks(0f))
        assertTrue(Redactor.blurShare(1f) > Redactor.blurShare(0f))
    }
}
