package com.subhashh.lumen.data.edit

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.hypot

/**
 * Masks on the CPU save (PhotoEditRenderer.render, afd2a05): a mask stays on the same part of the
 * photo whatever the turn, flip, straightening and crop. The spot is found by a red marker drawn
 * into the photo, not by the editor's own geometry maths.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MaskedRenderTest {
    private val grey = Color.rgb(128, 128, 128)

    /** 200×100 grey with a red marker centred on pixel (30, 20). */
    private fun photo() = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply {
        eraseColor(grey)
        for (x in 28..32) for (y in 18..22) setPixel(x, y, Color.rgb(230, 20, 20))
    }

    private val brighter = EditMask(
        MaskArea.Radial(30.5f / 200f, 20.5f / 100f, 0.1f, 0.1f, feather = 0.2f),
        adjustments = mapOf(Adjustment.Exposure to 0.5f),
    )

    private fun marker(out: Bitmap): Pair<Float, Float> {
        var sx = 0f; var sy = 0f; var n = 0
        for (x in 0 until out.width) for (y in 0 until out.height) {
            val c = out.getPixel(x, y)
            if (Color.red(c) > Color.green(c) + 80) { sx += x; sy += y; n++ }
        }
        assertTrue("marker not found", n > 4)
        return sx / n to sy / n
    }

    @Test
    fun theMaskFollowsThePhotoThroughEveryGeometry() {
        val crop = CropRect(0.05f, 0.05f, 0.95f, 0.95f)
        for (turns in 0..3) for (flipped in listOf(false, true)) for (straighten in listOf(0f, 4f)) {
            val edit = PhotoEdit(quarterTurns = turns, flipped = flipped, straighten = straighten, crop = crop, masks = listOf(brighter))
            val what = "turns=$turns flipped=$flipped straighten=$straighten"
            val out = PhotoEditRenderer.render(photo(), edit)
            val (mx, my) = marker(out)
            // Grey just around the marker (well inside the mask's 20-pixel radius): a stop brighter.
            var near = 0
            for ((dx, dy) in listOf(7 to 0, -7 to 0, 0 to 7, 0 to -7, 5 to 5, -5 to -5, 5 to -5, -5 to 5)) {
                val x = (mx + dx).toInt(); val y = (my + dy).toInt()
                if (x !in 0 until out.width || y !in 0 until out.height) continue
                near++
                val g = Color.green(out.getPixel(x, y))
                assertTrue("$what: next to the marker at $x,$y green=$g", g > 160)
            }
            assertTrue("$what: marker at $mx,$my in ${out.width}x${out.height}", near >= 4)
            // Grey far from it (over 60 pixels away): untouched.
            var far = 0
            for (x in 0 until out.width step 5) for (y in 0 until out.height step 5) {
                if (hypot(x - mx, y - my) < 60f) continue
                val c = out.getPixel(x, y)
                assertTrue("$what: far away at $x,$y ${Integer.toHexString(c)}", kotlin.math.abs(Color.green(c) - 128) <= 3)
                far++
            }
            assertTrue(far > 20)
        }
    }

    @Test
    fun aBackgroundMaskWithoutTheModelLeavesTheSaveAlone() {
        // Cutout missing at save time (no AiMasks): the save must not darken everything.
        val edit = PhotoEdit(masks = listOf(EditMask(MaskArea.Background(), adjustments = mapOf(Adjustment.Exposure to -0.8f))))
        val out = PhotoEditRenderer.render(photo(), edit, null)
        val g = Color.green(out.getPixel(150, 70))
        assertTrue("green=$g", kotlin.math.abs(g - 128) <= 3)
    }

    @Test
    fun aSubjectMaskBrightensOnlyWhereTheModelFoundSomeone() {
        // Model mask: the left half is the subject.
        val side = 64
        val ai = AiMasks(side, FloatArray(side * side) { if (it % side < side / 2) 1f else 0f })
        val edit = PhotoEdit(quarterTurns = 2, masks = listOf(EditMask(MaskArea.Subject(), adjustments = mapOf(Adjustment.Exposure to 0.5f))))
        val out = PhotoEditRenderer.render(photo(), edit, ai)
        // Turned 180°: the photo's left half is now on the right.
        assertTrue(Color.green(out.getPixel(170, 70)) > 160)
        assertTrue(kotlin.math.abs(Color.green(out.getPixel(30, 70)) - 128) <= 3)
    }

    @Test
    fun aPickedSubjectStaysPickedThroughTurnsFlipsAndCrop() {
        // Two subjects on the source photo: top-left quarter and bottom-right quarter. Pick the top-left one
        // (picks are upright-photo fractions, the same space as the model mask), then turn, flip and crop.
        val side = 64
        val ai = AiMasks(side, FloatArray(side * side) { val x = it % side; val y = it / side; if ((x < 28 && y < 28) || (x > 36 && y > 36)) 1f else 0f })
        for (turns in 0..3) for (flipped in listOf(false, true)) {
            val edit = PhotoEdit(quarterTurns = turns, flipped = flipped, crop = CropRect(0.02f, 0.02f, 0.98f, 0.98f),
                masks = listOf(EditMask(MaskArea.Subject(listOf(0.2f, 0.2f)), adjustments = mapOf(Adjustment.Exposure to 0.5f))))
            val src = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(grey); for (x in 10..14) for (y in 10..14) setPixel(x, y, Color.rgb(230, 20, 20)) }
            val out = PhotoEditRenderer.render(src, edit, ai)
            val (mx, my) = marker(out)
            // The red marker sits in the picked (top-left) subject: the grey around it is brighter.
            val nearX = (if (mx < out.width / 2) mx + 8 else mx - 8).toInt()
            val nearY = (if (my < out.height / 2) my + 8 else my - 8).toInt()
            assertTrue("turns=$turns flipped=$flipped near marker", Color.green(out.getPixel(nearX, nearY)) > 160)
            // The opposite corner is the unpicked subject: untouched.
            val farX = out.width - 1 - nearX; val farY = out.height - 1 - nearY
            assertTrue("turns=$turns flipped=$flipped other subject", kotlin.math.abs(Color.green(out.getPixel(farX, farY)) - 128) <= 3)
        }
    }

    @Test
    fun skyAndSubjectsTogetherEachChangeOnlyTheirOwnPart() {
        // Sky: top half. Subjects: bottom-left quarter. Different model sizes, one shared texture.
        val ai = AiMasks.of(8 to FloatArray(64) { if (it / 8 >= 4 && it % 8 < 4) 1f else 0f }, 4 to FloatArray(16) { if (it < 8) 1f else 0f })!!
        val edit = PhotoEdit(masks = listOf(
            EditMask(MaskArea.Sky, adjustments = mapOf(Adjustment.Exposure to 0.5f)),
            EditMask(MaskArea.Subject(), adjustments = mapOf(Adjustment.Exposure to -0.5f)),
        ))
        val out = PhotoEditRenderer.render(photo(), edit, ai)
        assertTrue("sky", Color.green(out.getPixel(150, 10)) > 160)
        assertTrue("subject", Color.green(out.getPixel(40, 90)) < 100)
        assertTrue("neither", kotlin.math.abs(Color.green(out.getPixel(160, 90)) - 128) <= 3)
        // Without the sky model, the sky mask does nothing and the subjects still work.
        val noSky = PhotoEditRenderer.render(photo(), edit, AiMasks.of(8 to ai.subjects!!, null))
        assertTrue("no sky model", kotlin.math.abs(Color.green(noSky.getPixel(150, 10)) - 128) <= 3)
        assertTrue("subject still", Color.green(noSky.getPixel(40, 90)) < 100)
    }
}
