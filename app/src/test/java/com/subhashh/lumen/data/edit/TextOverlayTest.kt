package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextOverlayTest {
    private val text = TextOverlay(
        text = "Goa trip: 3 days / 2 nights | ünïcødé 🌅\nline two",
        font = TextFont.Neon,
        color = 0xFFFF2D92.toInt(),
        style = TextStyle.Box,
        align = TextAlign.Left,
        x = 0.25f, y = 0.8f, size = 0.12f, rotation = -15f,
    )

    @Test
    fun textSurvivesTheRecipe() {
        assertEquals(text, TextOverlay.decode(text.encode()))
        // Recipe separators in the text don't break the recipe.
        val edit = PhotoEdit(adjustments = mapOf(Adjustment.Exposure to 0.3f), texts = listOf(text, TextOverlay("second")))
        assertEquals(edit, PhotoEdit.decode(edit.encode()))
    }

    @Test
    fun badTextIsDroppedOrKeptInRange() {
        assertNull(TextOverlay.decode("aGk:Classic:ffffffff:Plain:Center:NaN:0.5:0.07:0"))
        assertNull(TextOverlay.decode("aGk:Comic:ffffffff:Plain:Center:0.5:0.5:0.07:0"))
        assertNull(TextOverlay.decode("aGk:Classic:ffffffff:Plain:Center:0.5:0.5"))
        val huge = TextOverlay.decode("aGk:Classic:ffffffff:Plain:Center:9:-9:5:720")!!
        assertEquals("hi", huge.text)
        assertEquals(1.5f, huge.x)
        assertEquals(-0.5f, huge.y)
        assertEquals(TextOverlay.MaxSize, huge.size)
        assertEquals(0f, huge.rotation)
    }

    @Test
    fun olderRecipesOpenWithoutText() {
        val v6 = PhotoEdit(adjustments = mapOf(Adjustment.Exposure to 0.5f)).encode().split("|").dropLast(1).toMutableList().also { it[0] = "6" }.joinToString("|")
        assertEquals(PhotoEdit(adjustments = mapOf(Adjustment.Exposure to 0.5f)), PhotoEdit.decode(v6))
    }

    @Test
    fun colourPresetsNeverCarryText() {
        val edit = PhotoEdit(texts = listOf(text))
        assertTrue(edit.colorsOnly().texts.isEmpty())
        assertEquals(edit.texts, edit.withColorsOf(PhotoEdit(adjustments = mapOf(Adjustment.Exposure to 0.1f))).texts)
    }

    @Test
    fun boxTextReadsOnItsBox() {
        assertEquals(0xFF000000.toInt(), TextOverlay.onColor(TextOverlay.White))
        assertEquals(0xFF000000.toInt(), TextOverlay.onColor(0xFFFFCC00.toInt()))
        assertEquals(TextOverlay.White, TextOverlay.onColor(0xFF0A84FF.toInt()))
    }

    @Test
    fun longTextNeverEndsInHalfAnEmoji() {
        val text = "a".repeat(TextOverlay.MaxLength - 1) + "🌅🌅"
        val clipped = TextOverlay.decode(TextOverlay(text).encode())!!.text
        assertEquals("a".repeat(TextOverlay.MaxLength - 1), clipped)
        assertEquals("ab", TextOverlay.clip("ab"))
    }
}
