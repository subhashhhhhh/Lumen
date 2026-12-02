package com.subhashh.lumen.data.edit

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The editor's histogram of the edit (6c8593c, 42fc01c). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditHistogramTest {

    /** A [w]×[h] sample, each pixel's sRGB grey from [grey] (0 to 255). */
    private fun sample(w: Int, h: Int, grey: (x: Int, y: Int) -> Int) = EditHistogram.Sample(
        w, h, EditHistogram.linear(IntArray(w * h) { k -> grey(k % w, k / w).let { Color.rgb(it, it, it) } }),
    )

    private fun mean(bins: IntArray) = bins.indices.sumOf { it.toDouble() * bins[it] } / bins.sum()

    @Test
    fun everyPixelIsCountedOnce() {
        val s = sample(40, 30) { x, y -> (x * 7 + y * 3) % 256 }
        assertEquals(1200, EditHistogram.of(s, PhotoEdit()).sum())
    }

    @Test
    fun blackWhiteAndGreyLandInTheirBins() {
        for ((grey, bin) in listOf(0 to 0, 255 to 255, 128 to 128, 64 to 64)) {
            val bins = EditHistogram.of(sample(10, 10) { _, _ -> grey }, PhotoEdit())
            assertEquals("grey $grey: ${bins.withIndex().filter { it.value > 0 }}", 100, bins[bin])
        }
    }

    @Test
    fun theHistogramFollowsTheSliders() {
        val s = sample(32, 32) { x, y -> 40 + (x + y) * 2 }
        val plain = mean(EditHistogram.of(s, PhotoEdit()))
        assertTrue(mean(EditHistogram.of(s, PhotoEdit().with(Adjustment.Exposure, 0.5f))) > plain + 10)
        assertTrue(mean(EditHistogram.of(s, PhotoEdit().with(Adjustment.Exposure, -0.5f))) < plain - 10)
    }

    @Test
    fun onlyTheCroppedPartCounts() {
        // Left half black, right half white; crop to the left half.
        val s = sample(40, 20) { x, _ -> if (x < 20) 0 else 255 }
        val bins = EditHistogram.of(s, PhotoEdit(crop = CropRect(0f, 0f, 0.5f, 1f)))
        assertEquals(400, bins[0])
        assertEquals("white from outside the crop counted", 0, bins[255])
    }

    @Test
    fun theCropIsInTheTurnedPhoto() {
        // Top black, bottom white, turned a quarter clockwise: the bottom ends up on the left.
        val s = sample(20, 40) { _, y -> if (y < 20) 0 else 255 }
        val bins = EditHistogram.of(s, PhotoEdit(quarterTurns = 1, crop = CropRect(0f, 0f, 0.5f, 1f)))
        assertEquals(400, bins[255])
        assertEquals(0, bins[0])
    }

    @Test
    fun straighteningLeavesOutTheCornersItCuts() {
        val s = sample(60, 40) { _, _ -> 128 }
        val counted = EditHistogram.of(s, PhotoEdit(straighten = 10f)).sum()
        assertTrue("$counted of 2400", counted in 1200 until 2400)
    }

    @Test
    fun theSampleIsSmallAndLinear() {
        val photo = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(255, 128, 0)) }
        val s = EditHistogram.sample(photo)
        assertEquals(EditHistogram.Side, s.width)
        assertEquals(EditHistogram.Side / 2, s.height)
        assertEquals(s.width * s.height * 3, s.linear.size)
        assertArrayEquals(floatArrayOf(1f, EditColor.toLinear(128 / 255f), 0f), s.linear.copyOfRange(0, 3), 1e-3f)
        assertTrue("the preview itself was recycled", !photo.isRecycled)
    }

    @Test
    fun aSmallPhotoIsntEnlarged() {
        val s = EditHistogram.sample(Bitmap.createBitmap(50, 30, Bitmap.Config.ARGB_8888))
        assertEquals(50, s.width)
        assertEquals(30, s.height)
    }
}
