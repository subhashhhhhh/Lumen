package com.subhashh.lumen.data.edit

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.max

/** Fit (42e3d00): the whole photo on a canvas of a set shape, with margin, corners and a fill. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaddingTest {

    private val sizes = listOf(4000 to 3000, 3000 to 4000, 1080 to 1920, 1920 to 1080, 1000 to 1000, 4000 to 800, 37 to 1013)

    // --- The canvas ---

    @Test
    fun theCanvasHasTheShapeAndHoldsTheWholePhoto() {
        for (ratio in Padding.Ratios) for (margin in listOf(0f, 0.3f, 1f)) for ((w, h) in sizes) {
            val p = Padding(ratio, margin = margin)
            val l = p.layout(w, h)
            val what = "ratio $ratio margin $margin photo ${w}x$h → $l"
            val pad = Math.round(margin * Padding.MaxMargin * max(w, h))
            assertTrue(what, l.width >= w + 2 * pad && l.height >= h + 2 * pad)
            assertTrue("$what: not the shape", abs(l.width.toFloat() / l.height - ratio) <= 1f / minOf(l.width, l.height) + 1e-4f)
            // As small as it can be: one side is exactly the photo plus its margins.
            assertTrue("$what: bigger than needed", l.width == w + 2 * pad || l.height == h + 2 * pad)
            // Centred, within a pixel.
            assertTrue(what, abs(l.left - (l.width - w - l.left)) <= 1 && abs(l.top - (l.height - h - l.top)) <= 1)
        }
    }

    @Test
    fun aPhotoAlreadyThatShapeWithNoMarginIsUntouched() {
        assertEquals(Padding.Layout(1080, 1350, 0, 0), Padding(4f / 5f).layout(1080, 1350))
        assertEquals(Padding.Layout(2000, 2000, 0, 0), Padding(1f).layout(2000, 2000))
    }

    @Test
    fun cornersScaleWithTheShorterSide() {
        assertEquals(0f, Padding(1f).cornerRadius(1000f, 500f), 0f)
        assertEquals(Padding.MaxCorner * 500f, Padding(1f, corners = 1f).cornerRadius(1000f, 500f), 1e-3f)
        assertEquals(Padding.MaxCorner * 500f / 2, Padding(1f, corners = 0.5f).cornerRadius(500f, 1000f), 1e-3f)
    }

    // --- In the recipe ---

    @Test
    fun paddingIsSaved() {
        for (fill in PaddingFill.entries) {
            val p = Padding(9f / 16f, fill, margin = 0.4f, corners = 0.25f)
            assertEquals(p, Padding.decode(p.encode()))
            val edit = PhotoEdit(quarterTurns = 1, filter = PhotoFilter.Film, padding = p).with(Adjustment.Exposure, 0.1f)
            assertEquals(edit, PhotoEdit.decode(edit.encode()))
        }
        assertEquals(PhotoEdit(), PhotoEdit.decode(PhotoEdit().encode()))
        assertTrue(PhotoEdit().encode().startsWith("4|"))
        assertFalse(PhotoEdit(padding = Padding(1f)).isUnchanged)
    }

    @Test
    fun versionThreeStillOpensWithoutAFit() {
        val v4 = PhotoEdit(filter = PhotoFilter.Vivid, filterStrength = 0.5f).encode().split("|")
        val v3 = (listOf("3") + v4.subList(1, 10)).joinToString("|")
        val edit = PhotoEdit.decode(v3)!!
        assertNull(edit.padding)
        assertEquals(0.5f, edit.filterStrength, 0f)
    }

    @Test
    fun badPaddingIsNoPaddingAndOutOfRangeIsClamped() {
        assertNull(Padding.decode("1.0,Glow,0,0"))
        assertNull(Padding.decode("x,Blur,0,0"))
        assertNull(Padding.decode("1.0,Blur"))
        assertEquals(Padding(10f, PaddingFill.White, 1f, 0f), Padding.decode("99,White,5,-1"))
        assertEquals(Padding(0.1f, PaddingFill.Black, 0f, 1f), Padding.decode("0,Black,-3,7"))
    }

    @Test
    fun fitBelongsToThePhotoNotItsColours() {
        // Presets and Paste carry colours only; each photo keeps its own Fit.
        val p = Padding(4f / 5f, PaddingFill.White, margin = 0.2f)
        val edit = PhotoEdit(filter = PhotoFilter.Noir, padding = p)
        assertNull(edit.colorsOnly().padding)
        val other = PhotoEdit(padding = Padding(1f))
        assertEquals(Padding(1f), other.withColorsOf(edit).padding)
    }

    // --- The fill ---

    @Test
    fun theFillCoversTheCanvasCentred() {
        for ((cw, ch) in listOf(1000f to 1000f, 1080f to 1920f, 1920f to 1080f)) {
            val r = PaddingBackdrop.cover(64, 48, cw, ch)
            assertTrue("$r", r.left <= 0.01f && r.top <= 0.01f && r.right >= cw - 0.01f && r.bottom >= ch - 0.01f)
            assertEquals(64f / 48f, r.width() / r.height(), 1e-3f)
            assertEquals(cw / 2, r.centerX(), 0.01f)
            assertEquals(ch / 2, r.centerY(), 0.01f)
            assertTrue("bigger than it needs to be", abs(r.width() - cw) < 0.01f || abs(r.height() - ch) < 0.01f)
        }
    }

    @Test
    fun edgeColourIsTheOuterRingsAverage() {
        // 10×10: a red ring 2 wide around a green middle that must not count.
        val pixels = IntArray(100) { i -> val x = i % 10; val y = i / 10; if (x < 2 || y < 2 || x >= 8 || y >= 8) Color.rgb(200, 10, 20) else Color.GREEN }
        assertEquals(Color.rgb(200, 10, 20), PaddingBackdrop.edgeColor(pixels, 10, 10))
        // Half the ring blue: the average.
        val mixed = IntArray(100) { i -> if (i % 10 < 5) Color.rgb(0, 0, 200) else Color.rgb(200, 0, 0) }
        assertEquals(Color.rgb(100, 0, 100), PaddingBackdrop.edgeColor(mixed, 10, 10))
        // Smaller than the ring: every pixel counts.
        assertEquals(Color.rgb(9, 9, 9), PaddingBackdrop.edgeColor(intArrayOf(Color.rgb(9, 9, 9)), 1, 1))
    }

    @Test
    fun blurSmoothsKeepsFlatAreasFlatAndIsOpaque() {
        val flat = IntArray(400) { Color.argb(10, 50, 100, 150) }
        PaddingBackdrop.blur(flat, 20, 20, 3)
        assertTrue(flat.all { it == Color.rgb(50, 100, 150) })
        // One bright pixel spreads out and gets dimmer.
        val spot = IntArray(41 * 41) { Color.BLACK }.also { it[20 * 41 + 20] = Color.WHITE }
        PaddingBackdrop.blur(spot, 41, 41, 2)
        val centre = Color.red(spot[20 * 41 + 20])
        assertTrue("centre $centre", centre in 1..100)
        assertTrue(Color.red(spot[20 * 41 + 23]) > 0)
        assertEquals(0, Color.red(spot[0]))
    }

    @Test
    fun plainFillsNeedNoPicture() {
        val photo = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        assertNull(PaddingBackdrop.of(photo, PhotoEdit()))
        assertEquals(PaddingBackdrop.Plain(Color.WHITE), PaddingBackdrop.of(photo, PhotoEdit(padding = Padding(1f, PaddingFill.White))))
        assertEquals(PaddingBackdrop.Plain(Color.BLACK), PaddingBackdrop.of(photo, PhotoEdit(padding = Padding(1f, PaddingFill.Black))))
    }

    @Test
    fun edgeAndBlurComeFromTheEditedPhoto() {
        val photo = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 60, 40)) }
        // Mono: the fill must be grey like the edited photo, not red like the original.
        val edge = PaddingBackdrop.of(photo, PhotoEdit(filter = PhotoFilter.Mono, padding = Padding(1f, PaddingFill.Edge))) as PaddingBackdrop.Plain
        assertTrue("edge ${Integer.toHexString(edge.color)} isn't grey", abs(Color.red(edge.color) - Color.blue(edge.color)) <= 3)
        val blur = PaddingBackdrop.of(photo, PhotoEdit(padding = Padding(9f / 16f, PaddingFill.Blur))) as PaddingBackdrop.Picture
        assertEquals(64, max(blur.bitmap.width, blur.bitmap.height))
        val c = blur.bitmap.getPixel(blur.bitmap.width / 2, blur.bitmap.height / 2)
        assertEquals(255, Color.alpha(c))
        assertTrue("blur isn't the photo's colour: ${Integer.toHexString(c)}", abs(Color.red(c) - 200) <= 6 && abs(Color.green(c) - 60) <= 6)
        assertFalse("the source was recycled", photo.isRecycled)
    }
}
