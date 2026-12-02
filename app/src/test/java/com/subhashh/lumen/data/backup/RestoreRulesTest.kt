package com.subhashh.lumen.data.backup

import com.subhashh.lumen.data.backup.LumenBackup.Item
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two rules behind a backup's photos (41bfcba), as plain functions: where a restored photo may
 * be written, and when a backup records the library list ids are matched by. Plain JVM: runs on
 * the build server.
 */
class RestoreRulesTest {

    private fun safe(path: String, name: String) = MediaRestore.isSafeRestorePath(path, name)

    @Test
    fun ordinaryPhotosAreRestored() {
        assertTrue(safe("DCIM/Camera/", "IMG_1.jpg"))
        assertTrue(safe("", "a.jpg"))
        assertTrue(safe("Pictures/WhatsApp Images/Sent/", "IMG-20241201-WA0001.jpg"))
        assertTrue(safe("Pictures/Ünïcode 漢字/", "写真 1.heic"))
        assertTrue(safe("DCIM/", "IMG..1.jpg")) // dots inside a name are just dots
        assertTrue(safe("DCIM/", "a"))
    }

    @Test
    fun aPathCantLeaveSharedStorage() {
        for (path in listOf("../", "../../data/data/com.subhashh.lumen/", "DCIM/../../", "DCIM/..", "..")) {
            assertFalse("path \"$path\"", safe(path, "a.jpg"))
        }
        assertFalse(safe("/data/data/com.subhashh.lumen/", "a.jpg"))
        assertFalse(safe("/", "a.jpg"))
        assertFalse(safe("DCIM\\..\\", "a.jpg"))
        assertFalse(safe("DCIM\\Camera\\", "a.jpg"))
    }

    @Test
    fun aNameCantBeAPathOrHideThings() {
        for (name in listOf("", ".", "..", ".nomedia", ".hidden.jpg", "../a.jpg", "a/b.jpg", "a\\b.jpg", "/a.jpg")) {
            assertFalse("name \"$name\"", safe("DCIM/", name))
        }
    }

    @Test
    fun aFolderWithTwoDotsInItsNameIsStillAFolder() {
        // Only a ".." segment leaves a folder. "Trip..2025" is an ordinary folder name; refusing it
        // means its photos are quietly never restored.
        assertTrue("\"Trip..2025/\" refused", safe("Pictures/Trip..2025/", "a.jpg"))
        assertTrue("\"a...b/\" refused", safe("a...b/", "a.jpg"))
    }

    // ---- When the library list is recorded ----

    @Test
    fun theLibraryListGoesInWhenSomethingKeyedByPhotoDoes() {
        for (item in listOf(Item.Captions, Item.People, Item.SearchIndex, Item.TextIndex)) {
            assertTrue("$item", LumenBackup.needsMediaList(setOf(item)))
            assertTrue("$item with others", LumenBackup.needsMediaList(setOf(Item.Settings, Item.Photos, item)))
        }
    }

    @Test
    fun settingsPhotosAndHiddenAloneDontNeedIt() {
        assertFalse(LumenBackup.needsMediaList(emptySet()))
        assertFalse(LumenBackup.needsMediaList(setOf(Item.Settings)))
        assertFalse(LumenBackup.needsMediaList(setOf(Item.Photos, Item.Hidden)))
        assertFalse(LumenBackup.needsMediaList(setOf(Item.Settings, Item.Photos, Item.Hidden)))
    }

    @Test
    fun everyItemIsDecidedOneWayOrTheOther() {
        // A new item added to the enum must be classed deliberately: here as either keyed by photo
        // (needs the list) or not. This fails until the test is updated with it.
        val keyed = setOf(Item.Captions, Item.People, Item.SearchIndex, Item.TextIndex, Item.Edits)
        val notKeyed = setOf(Item.Settings, Item.Photos, Item.Hidden)
        // Edits (b4fe32c): kept originals and copies' recipes are named by photo id.
        assertTrue(LumenBackup.needsMediaList(setOf(Item.Edits)))
        assertTrue("an item that's neither: ${Item.entries.toSet() - keyed - notKeyed}", Item.entries.toSet() == keyed + notKeyed)
    }
}
