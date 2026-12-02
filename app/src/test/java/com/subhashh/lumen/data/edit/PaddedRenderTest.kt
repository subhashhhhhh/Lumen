package com.subhashh.lumen.data.edit

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Fit on the CPU (PhotoEditRenderer.render → padded, 42e3d00): what a save falls back to without the GPU. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaddedRenderTest {

    private val red = Color.rgb(220, 30, 40)

    private fun photo() = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(red) }

    private fun near(want: Int, got: Int, what: String) {
        val ok = listOf(Color::red, Color::green, Color::blue).all { c -> kotlin.math.abs(c(want) - c(got)) <= 2 }
        assertEquals("$what: ${Integer.toHexString(got)}", true, ok)
    }

    @Test
    fun theCanvasIsTheShapeWithThePhotoInsideAndTheFillAround() {
        val out = PhotoEditRenderer.render(photo(), PhotoEdit(padding = Padding(1f, PaddingFill.White)))
        assertEquals(300, out.width)
        assertEquals(300, out.height)
        // The photo sits in the middle band, unchanged.
        for (x in listOf(0, 150, 299)) for (y in listOf(51, 150, 248)) near(red, out.getPixel(x, y), "photo at $x,$y")
        // White above and below it.
        for (x in listOf(0, 150, 299)) for (y in listOf(0, 48, 252, 299)) near(Color.WHITE, out.getPixel(x, y), "fill at $x,$y")
        assertEquals(255, Color.alpha(out.getPixel(0, 0)))
    }

    @Test
    fun marginsSurroundThePhoto() {
        val out = PhotoEditRenderer.render(photo(), PhotoEdit(padding = Padding(4f / 5f, PaddingFill.Black, margin = 1f)))
        val pad = Math.round(Padding.MaxMargin * 300)
        assertEquals(300 + 2 * pad, out.width)
        near(Color.BLACK, out.getPixel(pad / 2, out.height / 2), "left margin")
        near(red, out.getPixel(out.width / 2, out.height / 2), "middle")
    }

    @Test
    fun roundedCornersShowTheFillAndTheRestIsOpaque() {
        val out = PhotoEditRenderer.render(photo(), PhotoEdit(padding = Padding(3f / 2f, PaddingFill.White, corners = 1f)))
        assertEquals(300, out.width)
        assertEquals(200, out.height)
        near(Color.WHITE, out.getPixel(0, 0), "rounded-off corner")
        near(red, out.getPixel(150, 100), "middle")
        for (y in 0 until 200 step 7) for (x in 0 until 300 step 7) assertEquals("hole at $x,$y", 255, Color.alpha(out.getPixel(x, y)))
    }

    @Test
    fun noFitNoCanvas() {
        val out = PhotoEditRenderer.render(photo(), PhotoEdit())
        assertEquals(300, out.width)
        assertEquals(200, out.height)
    }

    @Test
    fun theSourceIsKept() {
        val source = photo()
        PhotoEditRenderer.render(source, PhotoEdit(padding = Padding(1f, PaddingFill.Blur)))
        assertFalse(source.isRecycled)
    }
}
