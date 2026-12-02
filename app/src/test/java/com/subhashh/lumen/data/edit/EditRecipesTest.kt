package com.subhashh.lumen.data.edit

import android.content.Context
import com.subhashh.lumen.data.media
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Presets, Copy Edit and Paste Edit's stored edits (2f60bb0). */
@RunWith(RobolectricTestRunner::class)
class EditRecipesTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val photo = media(10, name = "IMG_1.jpg", size = 2000)

    /** An edit with colours and geometry: only the colours may travel. */
    private val full = PhotoEdit(quarterTurns = 1, flipped = true, straighten = 4f, crop = CropRect(0.1f, 0f, 1f, 0.9f), filter = PhotoFilter.Film, filterStrength = 0.7f)
        .with(Adjustment.Exposure, 0.2f).with(Adjustment.Saturation, -0.3f)

    @Before
    @After
    fun clean() {
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        EditOriginals.folder(context).deleteRecursively()
        context.getSharedPreferences("lumen", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun replacedWith(edit: PhotoEdit) {
        EditOriginals.keep(context, photo, File.createTempFile("cam", ".jpg", context.cacheDir).apply { writeBytes(ByteArray(100) { 3 }) })
        EditOriginals.saved(context, photo, edit, fromOriginal = true, modified = photo.modified, size = photo.size)
    }

    // --- What a photo was edited with ---

    @Test
    fun aSavedCopyRemembersItsColours() {
        EditRecipes.savedCopy(context, 77, full)
        val copy = media(77)
        assertTrue(EditRecipes.has(context, copy))
        assertEquals(full.colorsOnly(), EditRecipes.of(context, copy))
    }

    @Test
    fun aCopyWithOnlyACropRemembersNothing() {
        EditRecipes.savedCopy(context, 78, PhotoEdit(crop = CropRect(0f, 0f, 0.5f, 0.5f), quarterTurns = 2))
        assertFalse(EditRecipes.has(context, media(78)))
        assertNull(EditRecipes.of(context, media(78)))
    }

    @Test
    fun aReplacedPhotoGivesTheEditItWasSavedWith() {
        replacedWith(full)
        assertTrue(EditRecipes.has(context, photo))
        assertEquals(full.colorsOnly(), EditRecipes.of(context, photo))
    }

    @Test
    fun aReplacedPhotoChangedSinceGivesNothing() {
        // Edited elsewhere after Lumen saved it: the recipe no longer describes the file.
        replacedWith(full)
        assertNull(EditRecipes.of(context, photo.copy(modified = photo.modified + 60)))
    }

    @Test
    fun aPhotoOnlyCroppedGivesNothing() {
        replacedWith(PhotoEdit(crop = CropRect(0f, 0f, 0.5f, 0.5f)))
        assertNull(EditRecipes.of(context, photo))
    }

    @Test
    fun anUneditedPhotoGivesNothing() {
        assertFalse(EditRecipes.has(context, photo))
        assertNull(EditRecipes.of(context, photo))
    }

    // --- Copy and paste ---

    @Test
    fun copyKeepsOnlyTheColours() {
        assertNull(EditRecipes.copied(context))
        EditRecipes.copy(context, full)
        assertEquals(full.colorsOnly(), EditRecipes.copied(context))
        // Pasted onto a photo of its own geometry.
        val target = PhotoEdit(quarterTurns = 3, crop = CropRect(0.2f, 0.2f, 0.8f, 0.8f)).with(Adjustment.Highlights, -0.5f)
        val pasted = target.withColorsOf(EditRecipes.copied(context)!!)
        assertEquals(3, pasted.quarterTurns)
        assertEquals(CropRect(0.2f, 0.2f, 0.8f, 0.8f), pasted.crop)
        assertEquals(0f, pasted.level(Adjustment.Highlights), 0f)
        assertEquals(0.2f, pasted.level(Adjustment.Exposure), 0f)
        assertEquals(PhotoFilter.Film, pasted.filter)
    }

    @Test
    fun aNewerCopyReplacesTheOlder() {
        EditRecipes.copy(context, full)
        EditRecipes.copy(context, PhotoEdit(filter = PhotoFilter.Noir))
        assertEquals(PhotoEdit(filter = PhotoFilter.Noir), EditRecipes.copied(context))
    }

    // --- Presets ---

    @Test
    fun presetsComeBackInOrderWithOnlyTheirColours() {
        val presets = listOf(
            EditRecipes.Preset("Evening", full),
            EditRecipes.Preset("B&W", PhotoEdit(filter = PhotoFilter.Noir, filterStrength = 0.5f)),
            EditRecipes.Preset("Ünïcødé 🌅", PhotoEdit().with(Adjustment.Warmth, 0.4f)),
        )
        EditRecipes.savePresets(context, presets)
        assertEquals(presets.map { EditRecipes.Preset(it.name, it.edit.colorsOnly()) }, EditRecipes.presets(context))
        assertTrue("left a .part behind", context.filesDir.list()!!.none { it.endsWith(".part") })
    }

    @Test
    fun aNameCantBreakTheFile() {
        EditRecipes.savePresets(context, listOf(EditRecipes.Preset("a\tb\nc", full), EditRecipes.Preset("next", PhotoEdit(filter = PhotoFilter.Mono))))
        val back = EditRecipes.presets(context)
        assertEquals(listOf("a b c", "next"), back.map { it.name })
        assertEquals(PhotoEdit(filter = PhotoFilter.Mono), back[1].edit)
    }

    @Test
    fun damagedLinesAreSkippedNotEverything() {
        EditRecipes.savePresets(context, listOf(EditRecipes.Preset("good", full)))
        val file = File(context.filesDir, "edit-presets.txt")
        file.writeText("garbage\n\tno name\nbroken\t3|x|y\n" + file.readText())
        assertEquals(listOf("good"), EditRecipes.presets(context).map { it.name })
    }

    @Test
    fun noPresetsAtFirst() {
        assertEquals(emptyList<EditRecipes.Preset>(), EditRecipes.presets(context))
    }

    @Test
    fun deletingEveryPresetEmptiesTheList() {
        EditRecipes.savePresets(context, listOf(EditRecipes.Preset("one", full)))
        EditRecipes.savePresets(context, emptyList())
        assertEquals(emptyList<EditRecipes.Preset>(), EditRecipes.presets(context))
    }

    @Test
    fun newPresetNamesAreFree() {
        fun p(vararg names: String) = names.map { EditRecipes.Preset(it, PhotoEdit()) }
        assertEquals("Preset 1", EditRecipes.freeName(emptyList(), "Preset"))
        assertEquals("Preset 3", EditRecipes.freeName(p("Preset 1", "Mine"), "Preset"))
        assertEquals("Preset 5", EditRecipes.freeName(p("Preset 2", "Preset 3", "Preset 4"), "Preset"))
        for (taken in listOf(p("Preset 1"), p("Preset 2"), p("Preset 2", "Preset 3"), p("A", "Preset 3", "Preset 4"))) {
            val name = EditRecipes.freeName(taken, "Preset")
            assertTrue("$name is taken in ${taken.map { it.name }}", taken.none { it.name == name })
        }
    }
}
