package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditMaskTest {
    private val radial = EditMask(MaskArea.Radial(0.5f, 0.5f, 0.2f, 0.1f, angle = 30f, feather = 0.4f), adjustments = mapOf(Adjustment.Exposure to 0.5f))
    private val linear = EditMask(MaskArea.Linear(0.5f, 0f, 0.5f, 0.5f), inverted = true, adjustments = mapOf(Adjustment.Warmth to -0.3f, Adjustment.Clarity to 0.2f))

    @Test
    fun masksSurviveTheRecipe() {
        val edit = PhotoEdit(adjustments = mapOf(Adjustment.Contrast to 0.2f), masks = listOf(radial, linear, EditMask(MaskArea.Background())))
        assertEquals(edit, PhotoEdit.decode(edit.encode()))
    }

    @Test
    fun olderRecipesOpenWithoutMasks() {
        val old = "4|0|0|0.0|0.0,0.0,1.0,1.0|None|Exposure=0.5|||1.0|"
        assertEquals(PhotoEdit(adjustments = mapOf(Adjustment.Exposure to 0.5f)), PhotoEdit.decode(old))
    }

    @Test
    fun unknownMasksAndSlidersAreDropped() {
        assertNull(EditMask.decode("Brush,1,2:0:"))
        // Vignette isn't a mask slider.
        assertEquals(EditMask(MaskArea.Subject(), adjustments = mapOf(Adjustment.Exposure to 0.2f)), EditMask.decode("Subject:0:Exposure=0.2+Vignette=0.5"))
    }

    @Test
    fun colorsOnlyLeavesMasksBehind() {
        val edit = PhotoEdit(adjustments = mapOf(Adjustment.Exposure to 0.1f), masks = listOf(radial))
        assertTrue(edit.colorsOnly().masks.isEmpty())
        // A preset tapped on keeps the photo's masks.
        assertEquals(listOf(radial), edit.withColorsOf(PhotoEdit()).masks)
    }

    @Test
    fun radialIsFullInsideAndNothingOutside() {
        assertEquals(1f, MaskUniforms.weight(radial, 0.5f, 0.5f, 1f, 0.75f, null), 1e-5f)
        assertEquals(0f, MaskUniforms.weight(radial, 0.95f, 0.95f, 1f, 0.75f, null), 1e-5f)
        // Along its turned axis, just inside the fade: partly.
        val angle = Math.toRadians(30.0)
        val x = 0.5f + (Math.cos(angle) * 0.18).toFloat()
        val y = 0.5f + (Math.sin(angle) * 0.18 / 0.75).toFloat()
        val w = MaskUniforms.weight(radial, x, y, 1f, 0.75f, null)
        assertTrue("$w", w > 0f && w < 1f)
    }

    @Test
    fun linearFadesFromStartToEnd() {
        val plain = linear.copy(inverted = false)
        assertEquals(1f, MaskUniforms.weight(plain, 0.3f, 0f, 1f, 1f, null), 1e-5f)
        assertEquals(0.5f, MaskUniforms.weight(plain, 0.7f, 0.25f, 1f, 1f, null), 1e-5f)
        assertEquals(0f, MaskUniforms.weight(plain, 0.5f, 0.9f, 1f, 1f, null), 1e-5f)
        assertEquals(1f, MaskUniforms.weight(linear, 0.5f, 0.9f, 1f, 1f, null), 1e-5f)
    }

    @Test
    fun backgroundIsTheSubjectsTurnedAround() {
        val ai = AiMasks(2, floatArrayOf(1f, 1f, 0f, 0f))
        assertEquals(1f, MaskUniforms.weight(EditMask(MaskArea.Subject()), 0.5f, 0.1f, 1f, 1f, ai), 1e-5f)
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Background()), 0.5f, 0.1f, 1f, 1f, ai), 1e-5f)
        assertEquals(1f, MaskUniforms.weight(EditMask(MaskArea.Background()), 0.5f, 0.9f, 1f, 1f, ai), 1e-5f)
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Background(), inverted = true), 0.5f, 0.9f, 1f, 1f, ai), 1e-5f)
        // Without the model masks, a subject-based mask covers nothing, turned around or not.
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Subject()), 0.5f, 0.1f, 1f, 1f, null), 1e-5f)
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Background()), 0.5f, 0.1f, 1f, 1f, null), 1e-5f)
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Subject(), inverted = true), 0.5f, 0.1f, 1f, 1f, null), 1e-5f)
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Sky, inverted = true), 0.5f, 0.1f, 1f, 1f, ai), 1e-5f)
    }

    @Test
    fun numbersThatArentFiniteAreDropped() {
        assertNull(EditMask.decode("Radial,NaN,0.5,0.2,0.2,0,0.5:0:Exposure=0.5"))
        assertNull(EditMask.decode("Linear,0,Infinity,0.5,0.5:0:"))
        assertEquals(EditMask(MaskArea.Subject(), inverted = true), EditMask.decode("Subject:1:Exposure=NaN"))
    }

    @Test
    fun aMaskAddsItsSlidersWhereItCovers() {
        val base = EditColor.params(PhotoEdit(adjustments = mapOf(Adjustment.Shadows to 0.2f)))
        val mask = EditMask(MaskArea.Subject(), adjustments = mapOf(Adjustment.Exposure to 0.5f, Adjustment.Shadows to 0.4f))
        val half = MaskUniforms.local(base, listOf(mask), floatArrayOf(0.5f))
        // Exposure +0.5 is one stop; half covered, half a stop.
        assertEquals(Math.pow(2.0, 0.5).toFloat(), half.gain[1] / base.gain[1], 1e-4f)
        assertEquals(0.4f, half.shadows, 1e-5f)
        val none = MaskUniforms.local(base, listOf(mask), floatArrayOf(0f))
        assertEquals(base.gain[0], none.gain[0], 1e-6f)
        assertEquals(base.shadows, none.shadows, 1e-6f)
    }

    @Test
    fun subjectsAndSkyShareTheLargerSize() {
        // Sky at 2×2: top row sky, bottom row not. Subjects at 4×4: nothing.
        val both = AiMasks.of(4 to FloatArray(16), 2 to floatArrayOf(1f, 1f, 0f, 0f))!!
        assertEquals(4, both.side)
        assertEquals(1f, both.sky(0.5f, 0.1f), 1e-5f)
        assertEquals(0f, both.sky(0.5f, 0.9f), 1e-5f)
        assertEquals(0f, both.subject(0.5f, 0.1f), 1e-5f)
        assertEquals(1f, MaskUniforms.weight(EditMask(MaskArea.Sky), 0.5f, 0.1f, 1f, 1f, both), 1e-5f)
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Sky, inverted = true), 0.5f, 0.1f, 1f, 1f, both), 1e-5f)
        // Only the sky: its own size, no subjects.
        val sky = AiMasks.of(null, 2 to floatArrayOf(1f, 1f, 0f, 0f))!!
        assertEquals(2, sky.side)
        assertNull(sky.subjects)
        assertNull(AiMasks.of(null, null))
    }

    @Test
    fun picksRoundTripAndOldTextReadsAsEverySubject() {
        val picked = EditMask(MaskArea.Background(listOf(0.25f, 0.5f, 0.75f, 0.5f)), inverted = true)
        assertEquals(picked, EditMask.decode(picked.encode()))
        assertEquals(EditMask(MaskArea.Subject()), EditMask.decode("Subject:0:"))
        // Out of range picks are kept on the photo; a lone number (no pair) is dropped.
        assertEquals(MaskArea.Subject(listOf(1f, 0f)), EditMask.decode("Subject,1.5,-2,0.3:0:")!!.area)
    }

    /** 20×20: a subject on the left (columns 2–7), another on the right (columns 12–17), rows 5–14. */
    private fun twoSubjects(): AiMasks {
        val side = 20
        val values = FloatArray(side * side) { i ->
            val x = i % side; val y = i / side
            if (y in 5..14 && (x in 2..7 || x in 12..17)) 1f else 0f
        }
        return AiMasks(side, values)
    }

    @Test
    fun aPickKeepsOnlyTheSubjectTapped() {
        val ai = twoSubjects()
        val left = ai.subjectAt(0.25f, 0.5f)
        val right = ai.subjectAt(0.75f, 0.5f)
        assertTrue(left != 0 && right != 0 && left != right)
        val leftOnly = EditMask(MaskArea.Subject(listOf(0.25f, 0.5f)))
        assertEquals(1f, MaskUniforms.weight(leftOnly, 0.25f, 0.5f, 1f, 1f, ai), 1e-5f)
        assertEquals(0f, MaskUniforms.weight(leftOnly, 0.75f, 0.5f, 1f, 1f, ai), 1e-5f)
        // Background with the left one picked: everything but the left subject.
        val behindLeft = EditMask(MaskArea.Background(listOf(0.25f, 0.5f)))
        assertEquals(0f, MaskUniforms.weight(behindLeft, 0.25f, 0.5f, 1f, 1f, ai), 1e-5f)
        assertEquals(1f, MaskUniforms.weight(behindLeft, 0.75f, 0.5f, 1f, 1f, ai), 1e-5f)
        // No pick: both.
        assertEquals(1f, MaskUniforms.weight(EditMask(MaskArea.Subject()), 0.75f, 0.5f, 1f, 1f, ai), 1e-5f)
    }

    @Test
    fun picksOnNoSubjectFallBackToEverySubject() {
        // Pasted onto another photo, picks may land on nothing: then it's every subject, not none.
        val ai = twoSubjects()
        assertEquals(0, ai.bits(listOf(0.5f, 0.02f)))
        assertEquals(1f, MaskUniforms.weight(EditMask(MaskArea.Subject(listOf(0.5f, 0.02f))), 0.75f, 0.5f, 1f, 1f, ai), 1e-5f)
    }
}
