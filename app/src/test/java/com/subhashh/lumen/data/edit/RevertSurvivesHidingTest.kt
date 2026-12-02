package com.subhashh.lumen.data.edit

import android.content.Context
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
import com.subhashh.lumen.data.edit.EditOriginals.Placed
import java.io.File
import java.util.Properties

/**
 * The owner's bug (2 Dec): edit a photo, hide it, unhide it, and Revert was gone. Hiding gives the
 * photo a new MediaStore id, and going into the vault deleted its original. Now (2186924) the
 * original travels with the photo and follows it to its new id. The vault's encryption itself
 * needs the Android Keystore, so here the packed original is handed straight back, as Vault.restore
 * does after decrypting it.
 */
@RunWith(RobolectricTestRunner::class)
class RevertSurvivesHidingTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val folder get() = EditOriginals.folder(context)
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private val camera = ByteArray(3000) { (it * 7).toByte() }
    private val edit = PhotoEdit(quarterTurns = 1, filter = PhotoFilter.Mono)

    /** IMG_1.jpg in DCIM/Camera/, edited with Replace Original (so it has an original and an edit). */
    private val photo = media(10, name = "IMG_1.jpg", size = 2000)

    @Before
    @After
    fun clean() {
        folder.deleteRecursively()
    }

    private fun editedWithReplaceOriginal() {
        EditOriginals.keep(context, photo, File.createTempFile("cam", ".jpg", context.cacheDir).apply { writeBytes(camera) })
        EditOriginals.saved(context, photo, edit, fromOriginal = true, modified = photo.modified, size = photo.size)
    }

    private fun details(id: Long) = Properties().apply { File(folder, "$id.properties").inputStream().use { load(it) } }

    /** Hidden into the vault and shown again: pack, forget (it's encrypted now), unpack where it was restored. */
    private fun throughTheVault(restoredPath: String = photo.relativePath, restoredName: String = photo.name) {
        val (id, packed) = EditOriginals.pack(context, photo.id, photo.relativePath, photo.name)!!
        assertEquals(photo.id, id)
        val sealed = File.createTempFile("sealed", ".bin", context.cacheDir).apply { writeBytes(packed.file.readBytes()) }
        EditOriginals.forget(context, id)
        assertNull("still a plain copy while the photo is in the vault", EditOriginals.original(folder, id))
        val back = File.createTempFile("vault-original", ".bin", context.cacheDir).apply { writeBytes(sealed.readBytes()) }
        EditOriginals.unpack(context, packed.header, back, restoredPath, restoredName)
    }

    @Test
    fun theOwnersCaseThroughThePublicPrune() {
        // The same, as the library load calls it: the restored photo has the bytes it had when hidden.
        editedWithReplaceOriginal()
        throughTheVault()
        EditOriginals.prune(context, listOf(photo.copy(id = 78)), emptySet())
        assertNotNull("Revert lost after hide and unhide", EditOriginals.original(folder, 78))
    }

    @Test
    fun theOwnersCaseVaultHideThenUnhideKeepsRevertAndTheEdit() {
        editedWithReplaceOriginal()
        throughTheVault()
        // Shown again under a new id at the same place; the library loads.
        val shown = photo.copy(id = 77)
        EditOriginals.prune(folder, setOf(77L), now, places = mapOf(photo.relativePath + photo.name to Placed(77, photo.size, photo.modified)))
        val original = EditOriginals.original(context, shown)
        assertNotNull("Revert lost after hide and unhide", original)
        assertArrayEquals("not the camera's picture", camera, original!!.readBytes())
        assertEquals(edit, PhotoEdit.decode(File(folder, "77.recipe").readText()))
        assertEquals("IMG_1.jpg", details(77).getProperty("name"))
        assertTrue("old id left behind: ${folder.list()?.toList()}", folder.list()!!.none { it.startsWith("10.") })
        assertTrue(EditOriginals.opening(context, shown).hasOriginal)
    }

    @Test
    fun unhiddenIntoPicturesRestoredItIsFoundThere() {
        // A photo whose folder is itself hidden comes back in Pictures/Restored, maybe renamed.
        editedWithReplaceOriginal()
        throughTheVault("Pictures/Restored/", "IMG_1 (1).jpg")
        EditOriginals.prune(folder, setOf(88L), now, places = mapOf("Pictures/Restored/IMG_1 (1).jpg" to Placed(88, photo.size, photo.modified)))
        assertNotNull(EditOriginals.original(folder, 88))
    }

    @Test
    fun anOldIdTakenMeanwhileGetsAFreeOne() {
        editedWithReplaceOriginal()
        val (_, packed) = EditOriginals.pack(context, photo.id, photo.relativePath, photo.name)!!
        val copy = File.createTempFile("packed", ".bin", context.cacheDir).apply { writeBytes(packed.file.readBytes()) }
        // Not forgotten: id 10 is still taken when it comes back.
        EditOriginals.unpack(context, packed.header, copy, "Pictures/Restored/", "IMG_1.jpg")
        val ids = folder.list()!!.filter { it.endsWith(".properties") }.map { it.removeSuffix(".properties").toLong() }
        assertEquals(2, ids.size)
        assertTrue("the new one isn't below zero: $ids", ids.any { it < 0 })
        assertArrayEquals(camera, EditOriginals.original(folder, ids.single { it < 0 })!!.readBytes())
    }

    @Test
    fun aPhotoWithoutAnOriginalPacksNothing() {
        assertNull(EditOriginals.pack(context, 5, "DCIM/Camera/", "IMG_5.jpg"))
    }

    @Test
    fun anAlreadyHiddenDotFileIsFoundByItsPlace() {
        // Encrypt Hidden turned on later: the hidden file has no id, only its dot name.
        editedWithReplaceOriginal()
        val same = Placed(0, photo.size, photo.modified)
        assertEquals(photo.id, EditOriginals.findByPlace(folder, photo.relativePath, ".IMG_1.jpg", same))
        assertEquals(photo.id, EditOriginals.pack(context, null, photo.relativePath, ".IMG_1.jpg", photo.size, photo.modified)!!.first)
        assertNull(EditOriginals.findByPlace(folder, "DCIM/Other/", "IMG_1.jpg", same))
        // Same name and folder but another file: not its original.
        assertNull(EditOriginals.findByPlace(folder, photo.relativePath, ".IMG_1.jpg", Placed(0, photo.size, photo.modified + 1)))
        assertNull(EditOriginals.pack(context, null, photo.relativePath, ".IMG_1.jpg", photo.size, photo.modified + 1))
        // Without an identity it never searches by place.
        assertNull(EditOriginals.pack(context, null, photo.relativePath, ".IMG_1.jpg"))
    }

    @Test
    fun aPlainHiddenPhotoWaitsAsLongAsItTakes() {
        editedWithReplaceOriginal()
        // Hidden the Fossify way: out of the library, but its file is on disk.
        for (d in 0..60 step 5) EditOriginals.prune(folder, emptySet(), now + d * day, onDisk = { path, name -> path == photo.relativePath && name == photo.name })
        assertNotNull("deleted while the photo was only hidden", EditOriginals.original(folder, photo.id))
        assertEquals("true", details(photo.id).getProperty("hidden"))
        assertNull(details(photo.id).getProperty("missingSince"))
        // Shown again under a new id.
        EditOriginals.prune(folder, setOf(31L), now + 61 * day, places = mapOf(photo.relativePath + photo.name to Placed(31, photo.size, photo.modified)))
        assertNotNull(EditOriginals.original(folder, 31))
        assertNull(details(31).getProperty("hidden"))
        assertTrue(File(folder, "31.recipe").exists())
    }

    @Test
    fun aPhotoDeletedForGoodStillExpires() {
        editedWithReplaceOriginal()
        EditOriginals.prune(folder, emptySet(), now)
        EditOriginals.prune(folder, emptySet(), now + EditOriginals.MissingDays * day)
        assertNull(EditOriginals.original(folder, photo.id))
    }

    @Test
    fun aHiddenPhotoDeletedLaterStartsTheTimer() {
        editedWithReplaceOriginal()
        EditOriginals.prune(folder, emptySet(), now, onDisk = { _, _ -> true })
        EditOriginals.prune(folder, emptySet(), now + day, onDisk = { _, _ -> false })
        assertEquals((now + day).toString(), details(photo.id).getProperty("missingSince"))
        EditOriginals.prune(folder, emptySet(), now + day + EditOriginals.MissingDays * day, onDisk = { _, _ -> false })
        assertNull(EditOriginals.original(folder, photo.id))
    }

    @Test
    fun movedByLumenItFollowsTheNewPlace() {
        editedWithReplaceOriginal()
        EditOriginals.moved(context, photo.id, "Pictures/Trips/", "IMG_1.jpg")
        EditOriginals.prune(folder, setOf(55L), now, places = mapOf("Pictures/Trips/IMG_1.jpg" to Placed(55, photo.size, photo.modified), photo.relativePath + photo.name to Placed(99, photo.size, photo.modified)))
        assertNotNull(EditOriginals.original(folder, 55))
        assertNull(EditOriginals.original(folder, 99))
    }

    @Test
    fun rekeyNeverOverwritesAnotherPhotosOriginal() {
        editedWithReplaceOriginal()
        val other = media(20, name = "IMG_2.jpg")
        EditOriginals.keep(context, other, File.createTempFile("other", ".jpg", context.cacheDir).apply { writeBytes(ByteArray(10) { 9 }) })
        assertFalse(EditOriginals.rekey(folder, photo.id, other.id))
        assertArrayEquals(camera, EditOriginals.original(folder, photo.id)!!.readBytes())
        assertArrayEquals(ByteArray(10) { 9 }, EditOriginals.original(folder, other.id)!!.readBytes())
    }

    @Test
    fun aDifferentPhotoAtTheSamePlaceNeverInheritsTheOriginal() {
        // IMG_1.jpg edited, then deleted for good; weeks later another IMG_1.jpg lands in the same
        // folder (an import, another camera). Revert on it would write the old picture over it.
        editedWithReplaceOriginal()
        val stranger = media(500, name = "IMG_1.jpg", size = 987_654)
        // The library as Lumen loads it (the public prune has each photo's size and date).
        EditOriginals.prune(context, listOf(stranger), emptySet())
        assertNull("an unrelated photo got Revert to someone else's picture", EditOriginals.original(folder, stranger.id))
        assertFalse(EditOriginals.opening(context, stranger).hasOriginal)
    }

    @Test
    fun sameSizeButAnotherTimeIsAnotherPhoto() {
        editedWithReplaceOriginal()
        EditOriginals.prune(folder, setOf(61L), now, places = mapOf(photo.relativePath + photo.name to Placed(61, photo.size, photo.modified + 3600)))
        assertNull(EditOriginals.original(folder, 61))
        assertNotNull("the old entry was rekeyed or dropped instead of waiting", EditOriginals.original(folder, photo.id))
        assertEquals(now.toString(), details(photo.id).getProperty("missingSince"))
    }

    @Test
    fun sameTimeButAnotherSizeIsAnotherPhoto() {
        editedWithReplaceOriginal()
        EditOriginals.prune(folder, setOf(62L), now, places = mapOf(photo.relativePath + photo.name to Placed(62, photo.size + 1, photo.modified)))
        assertNull(EditOriginals.original(folder, 62))
    }

    @Test
    fun anUnknownSizeStillMatchesOnTime() {
        // MediaStore sometimes has no size yet; the modified time alone decides.
        editedWithReplaceOriginal()
        EditOriginals.prune(folder, setOf(63L), now, places = mapOf(photo.relativePath + photo.name to Placed(63, 0, photo.modified)))
        assertNotNull(EditOriginals.original(folder, 63))
    }

    @Test
    fun noRecordedIdentityNeverMoves() {
        // Originals kept before this fix have no fileModified: they never move, they wait out the timer.
        EditOriginals.keep(folder, 40, "jpg", File.createTempFile("old", ".jpg", context.cacheDir).apply { writeBytes(camera) }, mapOf("relativePath" to photo.relativePath, "name" to photo.name))
        EditOriginals.prune(folder, setOf(41L), now, places = mapOf(photo.relativePath + photo.name to Placed(41, 0, 0)))
        assertNull(EditOriginals.original(folder, 41))
        assertNotNull(EditOriginals.original(folder, 40))
    }

    @Test
    fun afterReplaceOriginalTheSavedFileIsTheOneThatMatches() {
        // keep() records the camera file; saved() must record the rewritten file instead.
        EditOriginals.keep(context, photo, File.createTempFile("cam", ".jpg", context.cacheDir).apply { writeBytes(camera) })
        EditOriginals.saved(context, photo, edit, fromOriginal = true, modified = 5555, size = 4321)
        assertEquals("5555", details(photo.id).getProperty("fileModified"))
        assertEquals("4321", details(photo.id).getProperty("fileSize"))
        EditOriginals.prune(folder, setOf(71L), now, places = mapOf(photo.relativePath + photo.name to Placed(71, photo.size, photo.modified)))
        assertNull("matched the file as it was before the save", EditOriginals.original(folder, 71))
        EditOriginals.prune(folder, setOf(72L), now, places = mapOf(photo.relativePath + photo.name to Placed(72, 4321, 5555)))
        assertNotNull(EditOriginals.original(folder, 72))
    }

    @Test
    fun keptAsACopyTheUntouchedFileStillMatches() {
        // Save as Copy: the photo itself isn't rewritten, keep()'s record of it stands.
        EditOriginals.keep(context, photo, File.createTempFile("cam", ".jpg", context.cacheDir).apply { writeBytes(camera) })
        assertEquals(photo.modified.toString(), details(photo.id).getProperty("fileModified"))
        assertEquals(photo.size.toString(), details(photo.id).getProperty("fileSize"))
        EditOriginals.prune(context, listOf(photo.copy(id = 73)), emptySet())
        assertNotNull(EditOriginals.original(folder, 73))
    }
}
