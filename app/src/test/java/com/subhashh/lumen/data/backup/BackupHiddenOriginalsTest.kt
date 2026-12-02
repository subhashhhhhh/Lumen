package com.subhashh.lumen.data.backup

import com.subhashh.lumen.data.backup.LumenBackup.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Owner, 2 Dec (f8cfcbd): a hidden photo's kept original goes into a backup only with Encrypted
 * Hidden chosen too, because a backup may be unencrypted. Hidden photos are out of the library
 * while hidden, so "in the library" is the test. Plain JVM.
 */
class BackupHiddenOriginalsTest {

    private val library = setOf(10L, 11L)
    private val files = listOf("10.jpg", "10.properties", "10.recipe", "12.heic", "12.properties", "12.recipe", "-13.jpg", "-13.properties", "notes.txt")

    private fun kept(items: Set<Item>) = files.filter { LumenBackup.editIncluded(File(it), items, library) }

    @Test
    fun aHiddenPhotosOriginalStaysOutWithHiddenOff() {
        assertEquals(listOf("10.jpg", "10.properties", "10.recipe"), kept(setOf(Item.Edits)))
        assertEquals(listOf("10.jpg", "10.properties", "10.recipe"), kept(setOf(Item.Edits, Item.Photos, Item.Settings)))
    }

    @Test
    fun withHiddenOnEverythingGoesIn() {
        assertEquals(files, kept(setOf(Item.Edits, Item.Hidden)))
    }

    @Test
    fun theOriginalAndItsDetailsGoTogether() {
        // Details without their original (or the reverse) would restore half an entry.
        for (items in listOf(setOf(Item.Edits), setOf(Item.Edits, Item.Hidden))) {
            val ids = kept(items).map { it.substringBefore('.') }.toSet()
            for (id in ids) {
                val mine = files.filter { it.substringBefore('.') == id }
                assertEquals("$id with $items", mine, kept(items).filter { it.substringBefore('.') == id })
            }
        }
    }

    @Test
    fun aNameWithoutAnIdIsLeftOut() {
        assertFalse(LumenBackup.editIncluded(File("notes.txt"), setOf(Item.Edits), library))
        assertFalse(LumenBackup.editIncluded(File(".properties"), setOf(Item.Edits), library))
        assertTrue(LumenBackup.editIncluded(File("11.png"), setOf(Item.Edits), library))
    }
}
