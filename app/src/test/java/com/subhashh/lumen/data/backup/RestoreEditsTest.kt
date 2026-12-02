package com.subhashh.lumen.data.backup

import android.content.Context
import com.subhashh.lumen.data.edit.Adjustment
import com.subhashh.lumen.data.edit.EditOriginals
import com.subhashh.lumen.data.edit.EditRecipes
import com.subhashh.lumen.data.edit.PhotoEdit
import com.subhashh.lumen.data.edit.PhotoFilter
import com.subhashh.lumen.data.media
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Photo Edits in Lumen Backup (b4fe32c): kept originals, copies' recipes and presets go into a
 * backup and come back on this or another phone, renamed to the photos' ids there. The upload and
 * the packs need a backup folder; here the staged files are laid out as the download leaves them.
 */
@RunWith(RobolectricTestRunner::class)
class RestoreEditsTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val originals get() = EditOriginals.folder(context)
    private val staging get() = RestoreStaging.dir(context)
    private val camera = ByteArray(500) { (it * 3).toByte() }
    private val edit = PhotoEdit(filter = PhotoFilter.Film).with(Adjustment.Exposure, 0.3f)
    private val photo = media(10, name = "IMG_1.jpg", size = 2000)

    @Before
    @After
    fun clean() {
        originals.deleteRecursively()
        staging.deleteRecursively()
        EditRecipes.copiesFolder(context).deleteRecursively()
        EditRecipes.presetsFile(context).delete()
    }

    private fun edited(item: com.subhashh.lumen.data.MediaItem = photo, bytes: ByteArray = camera) {
        EditOriginals.keep(context, item, File.createTempFile("cam", ".jpg", context.cacheDir).apply { writeBytes(bytes) })
        EditOriginals.saved(context, item, edit, fromOriginal = true, modified = item.modified, size = item.size)
    }

    /** This phone's kept originals as a backup carries them, staged under the backup's ids, then this phone wiped. */
    private fun backedUpAndWiped() {
        val to = File(staging, RestoreStaging.EditOriginalsDir).apply { mkdirs() }
        originals.listFiles()!!.forEach { it.copyTo(File(to, it.name)) }
        originals.deleteRecursively()
    }

    private fun restore(map: Map<Long, Long>) {
        RestoreStaging.remapEdits(staging, map.mapValues { it.value to 0L })
        File(staging, "manifest.json").writeText("{}")
        RestoreStaging.apply(context)
    }

    private fun list(dir: File) = dir.list()?.sorted().orEmpty()

    // --- Renaming by id ---

    @Test
    fun filesTakeTheirPhotosNewIdsWithEverySuffix() {
        val dir = File(context.cacheDir, "ids").apply { deleteRecursively(); mkdirs() }
        for (name in listOf("1.jpg", "1.properties", "1.recipe", "2.heic", "3.recipe.missing", "notes.txt")) File(dir, name).writeText(name)
        RestoreStaging.renameById(dir, mapOf(1L to (101L to 0L), 2L to (102L to 0L), 3L to (103L to 0L)), keepUnmatched = true)
        assertEquals(listOf("101.jpg", "101.properties", "101.recipe", "102.heic", "103.recipe.missing"), list(dir))
        assertEquals("1.properties", File(dir, "101.properties").readText())
    }

    @Test
    fun swappedIdsNeverOverwriteEachOther() {
        val dir = File(context.cacheDir, "swap").apply { deleteRecursively(); mkdirs() }
        File(dir, "1.jpg").writeText("one")
        File(dir, "2.jpg").writeText("two")
        RestoreStaging.renameById(dir, mapOf(1L to (2L to 0L), 2L to (1L to 0L)), keepUnmatched = true)
        assertEquals("one", File(dir, "2.jpg").readText())
        assertEquals("two", File(dir, "1.jpg").readText())
    }

    @Test
    fun unmatchedOriginalsGetAnIdNoPhotoHasAndUnmatchedRecipesGo() {
        val dir = File(context.cacheDir, "free").apply { deleteRecursively(); mkdirs() }
        File(dir, "5.jpg").writeText("x")
        File(dir, "-3.jpg").writeText("y")
        File(dir, "0.jpg").writeText("z")
        RestoreStaging.renameById(dir, emptyMap(), keepUnmatched = true)
        assertEquals(listOf("-1.jpg", "-3.jpg", "-6.jpg"), list(dir))
        RestoreStaging.renameById(dir, emptyMap(), keepUnmatched = false)
        assertEquals(emptyList<String>(), list(dir))
    }

    // --- Round trips ---

    @Test
    fun revertWorksAfterARestoreUnderNewIds() {
        edited()
        backedUpAndWiped()
        restore(mapOf(photo.id to 77L))
        val here = photo.copy(id = 77)
        assertArrayEquals("Revert lost in the round trip", camera, EditOriginals.original(context, here)!!.readBytes())
        assertTrue(EditOriginals.opening(context, here).hasOriginal)
        assertEquals(edit, EditOriginals.opening(context, here).edit)
        assertFalse("old id left behind", list(originals).any { it.startsWith("10.") })
    }

    @Test
    fun aPhotoNotHereYetIsFoundByPlaceWhenItArrives() {
        // Restored before the photo is on this phone (or while it's hidden): it waits under a
        // negative id; when the same file turns up, the library load reconnects it.
        edited()
        backedUpAndWiped()
        restore(emptyMap())
        assertEquals(listOf("-11"), list(originals).map { it.substringBefore('.') }.distinct())
        EditOriginals.prune(context, listOf(photo.copy(id = 300)), emptySet())
        assertArrayEquals(camera, EditOriginals.original(context, photo.copy(id = 300))!!.readBytes())
    }

    @Test
    fun aDifferentFileAtThatPlaceDoesntInheritIt() {
        edited()
        backedUpAndWiped()
        restore(emptyMap())
        EditOriginals.prune(context, listOf(media(300, name = "IMG_1.jpg", size = 999)), emptySet())
        assertNull(EditOriginals.original(context, media(300, name = "IMG_1.jpg", size = 999)))
    }

    @Test
    fun anOriginalAlreadyHereWins() {
        edited()
        backedUpAndWiped()
        // Meanwhile this phone kept its own original for the same photo (id 77 here).
        val mine = ByteArray(300) { 9 }
        edited(photo.copy(id = 77), mine)
        restore(mapOf(photo.id to 77L))
        assertArrayEquals("the backup overwrote this phone's original", mine, EditOriginals.original(context, photo.copy(id = 77))!!.readBytes())
    }

    @Test
    fun copiesRecipesFollowTheirCopiesAndTheOnesHereWin() {
        EditRecipes.savedCopy(context, 40, edit)
        EditRecipes.savedCopy(context, 41, PhotoEdit(filter = PhotoFilter.Noir))
        EditRecipes.savedCopy(context, 42, PhotoEdit(filter = PhotoFilter.Mono))
        val to = File(staging, "edit-recipes-staged").apply { mkdirs() }
        EditRecipes.copiesFolder(context).listFiles()!!.forEach { it.copyTo(File(to, it.name)) }
        EditRecipes.copiesFolder(context).deleteRecursively()
        // This phone already has a recipe for id 141.
        EditRecipes.savedCopy(context, 141, PhotoEdit(filter = PhotoFilter.Sepia))
        RestoreStaging.renameById(to, mapOf(40L to (140L to 0L), 41L to (141L to 0L)), keepUnmatched = false)
        to.renameTo(File(staging, "edit-recipes"))
        File(staging, "manifest.json").writeText("{}")
        RestoreStaging.apply(context)
        assertEquals(edit.colorsOnly(), EditRecipes.of(context, media(140)))
        assertEquals(PhotoEdit(filter = PhotoFilter.Sepia), EditRecipes.of(context, media(141)))
        assertNull("a copy that isn't here kept a recipe", EditRecipes.of(context, media(42)))
    }

    @Test
    fun presetsAreAddedByName() {
        EditRecipes.savePresets(context, listOf(EditRecipes.Preset("Evening", edit), EditRecipes.Preset("Mono", PhotoEdit(filter = PhotoFilter.Mono))))
        EditRecipes.presetsFile(context).copyTo(File(staging.apply { mkdirs() }, "edit-presets.txt"))
        EditRecipes.savePresets(context, listOf(EditRecipes.Preset("Mono", PhotoEdit(filter = PhotoFilter.Noir)), EditRecipes.Preset("Mine", PhotoEdit())))
        File(staging, "manifest.json").writeText("{}")
        RestoreStaging.apply(context)
        val presets = EditRecipes.presets(context)
        assertEquals(listOf("Mono", "Mine", "Evening"), presets.map { it.name })
        assertEquals("this phone's preset was replaced", PhotoFilter.Noir, presets[0].edit.filter)
    }

    // --- Copies' recipes let go ---

    @Test
    fun aMissingCopysRecipeWaitsThirtyDaysThenGoes() {
        val day = 86_400_000L
        val now = 1_800_000_000_000L
        EditRecipes.savedCopy(context, 50, edit)
        EditRecipes.savedCopy(context, 51, edit)
        EditRecipes.prune(context, setOf(51L), now)
        assertNull("still offered while missing", EditRecipes.of(context, media(50)))
        assertNotNull(EditRecipes.of(context, media(51)))
        EditRecipes.prune(context, setOf(51L), now + 29 * day)
        // Back (restored from the trash, or the card put back in): offered again.
        EditRecipes.prune(context, setOf(50L, 51L), now + 29 * day)
        assertEquals(edit.colorsOnly(), EditRecipes.of(context, media(50)))
        // Gone again, this time for good.
        EditRecipes.prune(context, setOf(51L), now + 40 * day)
        EditRecipes.prune(context, setOf(51L), now + 69 * day)
        assertTrue(list(EditRecipes.copiesFolder(context)).any { it.startsWith("50.") })
        EditRecipes.prune(context, setOf(51L), now + 70 * day)
        assertEquals(listOf("51.recipe"), list(EditRecipes.copiesFolder(context)))
    }
}
