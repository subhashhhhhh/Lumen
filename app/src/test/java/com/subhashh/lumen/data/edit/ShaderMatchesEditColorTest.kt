package com.subhashh.lumen.data.edit

import com.subhashh.lumen.data.edit.gl.EditProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The GPU shader must do what EditColor does, constant for constant (db226e7): the preview and the
 * GPU save run the shader, the CPU fallback runs EditColor. This reads the shader's source.
 */
class ShaderMatchesEditColorTest {

    private val app = listOf(File("."), File("app")).first { File(it, "src/main/res/values/strings.xml").isFile }
    private val shader = File(app, "src/main/java/com/subhashh/lumen/data/edit/gl/EditProgram.kt").readText()
    private val color = File(app, "src/main/java/com/subhashh/lumen/data/edit/EditColor.kt").readText()

    private fun norm(s: String) = s.replace(Regex("\\s+"), " ").replace(Regex("(\\d)f\\b"), "$1").trim()

    @Test
    fun theBandHuesAreTheSame() {
        val hues = Regex("BandHue\\[9] = float\\[9]\\(([^)]*)\\)").find(shader)!!.groupValues[1].split(",").map { it.trim().toFloat() }
        assertEquals(ColorBand.entries.map { it.hue } + 360f, hues)
    }

    @Test
    fun theToneStepsAreTheSame() {
        // Each line of EditColor.tone, with the shader's uniform names.
        for ((kotlin, glsl) in listOf(
            "val shadows = p.shadows + 0.5f * p.brilliance" to "float shadows = tone1.y + 0.5 * tone2.y",
            "val highlights = p.highlights - 0.35f * p.brilliance" to "float highlights = tone1.x - 0.35 * tone2.y",
            "x += shadows * 0.3f * shadowWeight * (if (shadows > 0f) 1f - x else x)" to "x += shadows * 0.3 * shadowWeight * (shadows > 0.0 ? 1.0 - x : x)",
            "x += highlights * 0.3f * highlightWeight * (if (highlights > 0f) 1f - x else x)" to "x += highlights * 0.3 * highlightWeight * (highlights > 0.0 ? 1.0 - x : x)",
            "x += p.whites * 0.12f * x * x * x" to "x += tone1.z * 0.12 * x * x * x",
            "x += p.blacks * 0.12f * dark * dark * dark" to "x += tone1.w * 0.12 * dark * dark * dark",
            "mix(x, x * x * (3f - 2f * x), p.contrast * 0.7f)" to "mix(x, x * x * (3.0 - 2.0 * x), tone2.x * 0.7)",
            "mix(x, 0.5f + (x - 0.5f) * 0.55f, -p.contrast * 0.8f)" to "mix(x, 0.5 + (x - 0.5) * 0.55, -tone2.x * 0.8)",
            "smoothstep(0f, 0.6f, x)" to "smoothstep(0.0, 0.6, x)",
            "smoothstep(0.4f, 1f, x)" to "smoothstep(0.4, 1.0, x)",
        )) {
            assertTrue("EditColor changed: $kotlin", norm(color).contains(norm(kotlin)))
            assertTrue("the shader doesn't match: $glsl", norm(shader).contains(norm(glsl)))
        }
    }

    @Test
    fun theMixerAndVibranceStepsAreTheSame() {
        assertEquals(30f, EditColor.MixerHueDegrees)
        assertEquals(0.5f, EditColor.MixerLuminance)
        for (glsl in listOf(
            "hsv.x = mod(hsv.x + shift.x * 30.0, 360.0)",
            "hsv.y = clamp(hsv.y * (1.0 + shift.y), 0.0, 1.0)",
            "hsv.z = clamp(hsv.z * (1.0 + 0.5 * shift.z * hsv.y), 0.0, 1.0)",
            "float amount = (1.0 + tone2.w) * (1.0 + tone2.z * (1.0 - chroma))",
            "float t = toLinear1(tone(toSrgb1(max(l, 0.0)), tone1, tone2.xy))"
            , "vec4 tone1 = uTone1"
            , "vec4 tone2 = vec4(uTone2, uVibSat)",
        )) assertTrue("the shader doesn't match: $glsl", norm(shader).contains(norm(glsl)))
        // White balance and exposure reach the shader only through EditColor's own gains.
        assertTrue(shader.contains("glUniform3f(uGain, colors.gain[0], colors.gain[1], colors.gain[2])"))
        assertEquals(0.25f, EditColor.WarmthStops)
        assertEquals(0.15f, EditColor.TintStops)
    }

    @Test
    fun localEffectsReachFarEnoughForTileMargins() {
        assertEquals(0f, EditProgram.Frame.reach(PhotoEdit()), 0f)
        assertEquals(0f, EditProgram.Frame.reach(PhotoEdit().with(Adjustment.Exposure, 1f).with(Adjustment.Vignette, 1f).with(Adjustment.Grain, 1f)), 0f)
        // Each local effect blurs over a radius (a share of the diagonal, in the shader); its tiles
        // need at least that much margin, or the effect changes at tile edges (seams).
        val radius = mapOf(
            Adjustment.Clarity to 0.012f,
            Adjustment.Texture to 0.003f,
            Adjustment.Sharpen to 0.0006f,
            Adjustment.NoiseReduction to 0.004f,
        )
        for ((a, r) in radius) {
            val reach = EditProgram.Frame.reach(PhotoEdit().with(a, 0.5f))
            assertTrue("$a reaches ${reach} of the diagonal, its blur ${r}", reach >= r)
        }
    }
}
