package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Properties

/**
 * Kept originals don't outlive their photos (b748a93), but never go while the photo may come back
 * (an SD card out for a few days). Plain JVM.
 */
class EditOriginalsPruneTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val day = 86_400_000L
    private val start = 1_800_000_000_000L

    private fun kept(folder: File, id: Long) =
        EditOriginals.keep(folder, id, "jpg", temp.newFile().apply { writeBytes(ByteArray(100) { id.toByte() }) }, mapOf("name" to "IMG_$id.jpg"))

    private fun files(folder: File) = folder.list()!!.sorted()
    private fun missingSince(folder: File, id: Long) =
        Properties().apply { File(folder, "$id.properties").inputStream().use { load(it) } }.getProperty("missingSince")

    @Test
    fun aPresentPhotoKeepsItsOriginal() {
        val folder = temp.newFolder("originals")
        kept(folder, 5)
        val before = files(folder)
        for (d in 0..30) EditOriginals.prune(folder, setOf(5L, 6L), start + d * day)
        assertEquals(before, files(folder))
        assertNull(missingSince(folder, 5))
        assertNotNull(EditOriginals.original(folder, 5))
    }

    @Test
    fun aMissingPhotoIsGivenSevenDays() {
        val folder = temp.newFolder("originals")
        kept(folder, 5)
        kept(folder, 6)
        EditOriginals.prune(folder, setOf(6L), start)
        assertEquals(start.toString(), missingSince(folder, 5))
        // Seen missing again, a little later: the first time it went missing still counts.
        EditOriginals.prune(folder, setOf(6L), start + 3 * day)
        assertEquals(start.toString(), missingSince(folder, 5))
        EditOriginals.prune(folder, setOf(6L), start + EditOriginals.MissingDays * day - 1)
        assertNotNull("deleted before seven days", EditOriginals.original(folder, 5))
        EditOriginals.prune(folder, setOf(6L), start + EditOriginals.MissingDays * day)
        assertNull(EditOriginals.original(folder, 5))
        assertTrue("5's files left: ${files(folder)}", files(folder).none { it.startsWith("5.") })
        // The other photo's original is untouched.
        assertNotNull(EditOriginals.original(folder, 6))
        assertTrue(File(folder, "6.properties").exists())
    }

    @Test
    fun aPhotoThatComesBackStartsOver() {
        val folder = temp.newFolder("originals")
        kept(folder, 5)
        EditOriginals.prune(folder, emptySet(), start)
        EditOriginals.prune(folder, setOf(5L), start + 2 * day) // SD card back
        assertNull(missingSince(folder, 5))
        // Gone again later: a fresh seven days, not the old date.
        EditOriginals.prune(folder, emptySet(), start + 10 * day)
        assertNotNull(EditOriginals.original(folder, 5))
        assertEquals((start + 10 * day).toString(), missingSince(folder, 5))
        // The details written back are still all there.
        val p = Properties().apply { File(folder, "5.properties").inputStream().use { load(it) } }
        assertEquals("IMG_5.jpg", p.getProperty("name"))
    }

    @Test
    fun forgettingOnePhotoLeavesOthersWithSimilarIds() {
        val folder = temp.newFolder("originals")
        for (id in listOf(12L, 123L, 1L, 112L)) kept(folder, id)
        EditOriginals.forget(folder, 12)
        assertNull(EditOriginals.original(folder, 12))
        assertFalse(File(folder, "12.properties").exists())
        for (id in listOf(123L, 1L, 112L)) {
            assertNotNull("$id's original went", EditOriginals.original(folder, id))
            assertTrue("$id's details went", File(folder, "$id.properties").exists())
        }
    }

    @Test
    fun strayFilesAndAMissingFolderAreFine() {
        val folder = temp.newFolder("originals")
        File(folder, "notes.properties").writeText("x=1")
        File(folder, "7.properties").writeText("\\u12") // unreadable
        EditOriginals.prune(folder, emptySet(), start)
        EditOriginals.prune(File(temp.root, "missing"), emptySet(), start)
        EditOriginals.forget(File(temp.root, "missing"), 3)
        assertTrue(File(folder, "notes.properties").exists())
    }
}
