package com.subhashh.lumen.data.edit.gl

import android.graphics.Matrix
import com.subhashh.lumen.data.edit.CropRect
import com.subhashh.lumen.data.edit.PhotoEdit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The GPU save and preview (5605b6d) must put every pixel where the CPU renderer did: Affine.of is
 * checked against the android.graphics.Matrix PhotoEditRenderer.draw builds, step for step.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AffineMatrixTest {

    /** The matrix PhotoEditRenderer.draw builds (copied step for step). */
    private fun drawMatrix(edit: PhotoEdit, sw: Float, sh: Float, region: CropRect, width: Float, height: Float): Matrix {
        val (frameWidth, frameHeight) = edit.frameSize(sw, sh)
        return Matrix().apply {
            postTranslate(-sw / 2f, -sh / 2f)
            if (edit.flipped) postScale(-1f, 1f)
            postRotate(90f * edit.quarterTurns + edit.straighten)
            postTranslate(frameWidth / 2f, frameHeight / 2f)
            postTranslate(-region.left * frameWidth, -region.top * frameHeight)
            postScale(width / (region.width * frameWidth), height / (region.height * frameHeight))
        }
    }

    private fun assertSameMapping(edit: PhotoEdit, sw: Float, sh: Float, region: CropRect, width: Float, height: Float) {
        val matrix = drawMatrix(edit, sw, sh, region, width, height)
        val affine = Affine.of(edit, sw.toDouble(), sh.toDouble(), region, width.toDouble(), height.toDouble())
        val points = floatArrayOf(0f, 0f, sw, 0f, 0f, sh, sw, sh, sw / 3f, sh * 0.7f, sw / 2f, sh / 2f)
        val mapped = points.copyOf().also { matrix.mapPoints(it) }
        // Floats on a 50 MP picture: allow a hundredth of a pixel per thousand.
        val tolerance = maxOf(width, height) * 1e-5 + 1e-3
        for (i in points.indices step 2) {
            val what = "$edit ${sw}×$sh region $region box ${width}×$height point (${points[i]},${points[i + 1]})"
            assertEquals("$what x", mapped[i].toDouble(), affine.mapX(points[i].toDouble(), points[i + 1].toDouble()), tolerance)
            assertEquals("$what y", mapped[i + 1].toDouble(), affine.mapY(points[i].toDouble(), points[i + 1].toDouble()), tolerance)
        }
    }

    @Test
    fun everyTurnFlipAndStraightenMatchesTheCpuRenderer() {
        val regions = listOf(CropRect.Full, CropRect(0.1f, 0.2f, 0.85f, 0.9f), CropRect(0.5f, 0f, 1f, 0.25f))
        for (turns in 0..3) for (flipped in listOf(false, true)) for (straighten in listOf(0f, 7.5f, -30f, PhotoEdit.MaxStraighten)) for (region in regions) {
            val edit = PhotoEdit(quarterTurns = turns, flipped = flipped, straighten = straighten, crop = region)
            assertSameMapping(edit, 4000f, 3000f, region, 1200f, 900f)
            assertSameMapping(edit, 3000f, 4000f, region, 333f, 1000f)
            assertSameMapping(edit, 8160f, 6120f, edit.crop, 8160f, 6120f)
        }
    }

    @Test
    fun exifOrientationsMatchAndroidsOwnTurns() {
        // The matrices Android galleries use for each orientation, moved back onto the picture.
        val w = 400f
        val h = 300f
        for (o in 1..8) {
            val m = Matrix().apply {
                when (o) {
                    2 -> postScale(-1f, 1f)
                    3 -> postRotate(180f)
                    4 -> postScale(1f, -1f)
                    5 -> { postRotate(90f); postScale(-1f, 1f) }
                    6 -> postRotate(90f)
                    7 -> { postRotate(-90f); postScale(-1f, 1f) }
                    8 -> postRotate(-90f)
                }
            }
            // Shift so the turned picture starts at (0, 0), as Bitmap.createBitmap does.
            val corners = floatArrayOf(0f, 0f, w, 0f, 0f, h, w, h).also { m.mapPoints(it) }
            m.postTranslate(-(0 until 4).minOf { corners[it * 2] }, -(0 until 4).minOf { corners[it * 2 + 1] })
            val affine = Affine.exifOrientation(o, w.toDouble(), h.toDouble())
            val p = floatArrayOf(0f, 0f, w, 0f, 0f, h, 37f, 211f)
            val q = p.copyOf().also { m.mapPoints(it) }
            for (i in p.indices step 2) {
                assertEquals("orientation $o x", q[i].toDouble(), affine.mapX(p[i].toDouble(), p[i + 1].toDouble()), 1e-3)
                assertEquals("orientation $o y", q[i + 1].toDouble(), affine.mapY(p[i].toDouble(), p[i + 1].toDouble()), 1e-3)
            }
            // And the values handed to Matrix.setValues mean the same thing.
            val set = Matrix().apply { setValues(affine.toMatrixValues()) }
            val r = p.copyOf().also { set.mapPoints(it) }
            for (i in p.indices) assertEquals("orientation $o setValues", q[i], r[i], 1e-3f)
        }
    }
}
