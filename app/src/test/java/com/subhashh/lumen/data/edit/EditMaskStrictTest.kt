package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Masks (afd2a05): what the builder's EditMaskTest doesn't cover. Plain JVM. */
class EditMaskStrictTest {

    @Test
    fun withoutTheModelASubjectMaskOfAnyKindLeavesThePhotoAlone() {
        // Cutout missing or failed (model deleted in Settings, a photo edited on another phone and
        // restored from Lumen Backup, the model erroring at save). Subject already covers nothing;
        // Background and the inverted ones must not cover the whole photo instead, or Save puts
        // the background's sliders on the people too.
        for (area in listOf(MaskArea.Subject(), MaskArea.Background())) for (inverted in listOf(false, true)) {
            val mask = EditMask(area, inverted, mapOf(Adjustment.Exposure to -0.8f))
            for ((x, y) in listOf(0.1f to 0.1f, 0.5f to 0.5f, 0.9f to 0.3f)) {
                assertEquals("$area inverted=$inverted at $x,$y", 0f, MaskUniforms.weight(mask, x, y, 1f, 0.75f, null), 1e-6f)
            }
        }
    }

    @Test
    fun brokenNumbersInARecipeNeverReachThePixels() {
        // Recipes come back from Lumen Backup files and from older or newer versions: NaN or
        // Infinity must not turn a whole photo black (NaN gain) or white.
        val recipes = listOf(
            "Radial,NaN,0.5,0.2,0.2,0,0.5:0:Exposure=0.5",
            "Radial,0.5,0.5,NaN,0.2,0,0.5:0:Exposure=0.5",
            "Radial,0.5,0.5,0.2,0.2,NaN,0.5:0:Exposure=0.5",
            "Radial,0.5,0.5,0.2,0.2,0,NaN:0:Exposure=0.5",
            "Linear,0.5,NaN,0.5,1:0:Exposure=0.5",
            "Linear,0.5,0,Infinity,1:0:Exposure=0.5",
            "Subject:1:Exposure=NaN",
            "Subject:1:Shadows=Infinity",
        )
        val base = EditColor.params(PhotoEdit())
        for (text in recipes) {
            val mask = EditMask.decode(text) ?: continue // dropping it is fine
            val ai = AiMasks(1, floatArrayOf(0f))
            for ((x, y) in listOf(0.2f to 0.2f, 0.5f to 0.5f, 0.8f to 0.9f)) {
                val w = MaskUniforms.weight(mask, x, y, 1f, 1f, ai)
                assertTrue("$text: weight $w at $x,$y", w.isFinite() && w in 0f..1f)
                val p = MaskUniforms.local(base, listOf(mask), floatArrayOf(w))
                val all = p.gain.toList() + listOf(p.highlights, p.shadows, p.whites, p.blacks, p.contrast, p.brilliance, p.vibrance, p.saturation)
                assertTrue("$text: $all", all.all { it.isFinite() })
            }
        }
        // And through a whole recipe.
        val edit = PhotoEdit.decode("5|0|0|0.0|0.0,0.0,1.0,1.0|None||||1.0||Subject:1:Exposure=NaN")
        edit?.masks?.forEach { m -> m.adjustments.values.forEach { assertTrue("$it", it.isFinite()) } }
    }

    @Test
    fun noMoreThanEightMasksComeBackFromARecipe() {
        val many = PhotoEdit(masks = List(12) { EditMask(MaskArea.Radial(0.05f * it, 0.5f, 0.1f, 0.1f), adjustments = mapOf(Adjustment.Exposure to 0.1f)) })
        val back = PhotoEdit.decode(many.encode())!!
        assertEquals(EditMask.Max, back.masks.size)
        assertEquals(many.masks.take(EditMask.Max), back.masks)
        assertEquals(EditMask.Max, MaskUniforms.of(many.masks).count)
    }

    @Test
    fun aMaskWithoutSlidersChangesNothingAnywhere() {
        val base = EditColor.params(PhotoEdit(adjustments = mapOf(Adjustment.Contrast to 0.3f, Adjustment.Warmth to 0.2f)))
        val mask = EditMask(MaskArea.Radial(0.5f, 0.5f, 0.3f, 0.3f))
        val p = MaskUniforms.local(base, listOf(mask), floatArrayOf(1f))
        assertEquals(base.gain.toList(), p.gain.toList())
        assertEquals(base.contrast, p.contrast, 0f)
    }

    @Test
    fun aMaskSliderSetToZeroIsForgottenSoRecipesStayEqual() {
        val m = EditMask(MaskArea.Subject()).with(Adjustment.Exposure, 0.4f).with(Adjustment.Exposure, 0f)
        assertEquals(EditMask(MaskArea.Subject()), m)
        // A slider out of range is held at its ends.
        assertEquals(1f, EditMask(MaskArea.Subject()).with(Adjustment.Exposure, 7f).level(Adjustment.Exposure), 0f)
    }

    @Test
    fun theCpuAndTheShaderAgreeOnHowStrongTheSlidersAre() {
        // Two masks over the same pixel add up, and the total is held at ±ToneLimit.
        val base = EditColor.params(PhotoEdit(adjustments = mapOf(Adjustment.Shadows to 1f)))
        val m = EditMask(MaskArea.Subject(), adjustments = mapOf(Adjustment.Shadows to 1f))
        val p = MaskUniforms.local(base, listOf(m, m, m), floatArrayOf(1f, 1f, 1f))
        assertEquals(MaskUniforms.ToneLimit, p.shadows, 1e-6f)
    }
}
