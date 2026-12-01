package com.subhashh.lumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Opened from the camera or another app (c742c66, issue #55): a library photo comes with the rest
 * of its folder to swipe through, newest first as other galleries do (d6f2735), starting at the photo
 * that was opened.
 */
@RunWith(RobolectricTestRunner::class)
class ExternalRollTest {

    private val library = listOf(
        media(1, relativePath = "DCIM/Camera/"),
        media(2, relativePath = "Pictures/WhatsApp/"),
        media(3, relativePath = "DCIM/Camera/"),
        media(4, relativePath = "Pictures/Screenshots/"),
        media(5, relativePath = "DCIM/Camera/"),
        media(6, relativePath = "Pictures/WhatsApp/"),
    )

    @Test
    fun onlyThatFolderNewestFirst() {
        // The photo just taken is page 0; swiping goes back in time.
        val (items, _) = ExternalMedia.roll(library, 3)!!
        assertEquals(listOf(5L, 3L, 1L), items.map { it.id })
    }

    @Test
    fun anUnsortedLibraryComesOutNewestFirst() {
        val shuffled = listOf(library[2], library[0], library[5], library[4], library[1], library[3])
        assertEquals(listOf(5L, 3L, 1L), ExternalMedia.roll(shuffled, 1)!!.first.map { it.id })
    }

    @Test
    fun photosTakenAtTheSameMomentGoHigherIdFirst() {
        val burst = listOf(
            media(10, takenAt = 7000, relativePath = "DCIM/Camera/"),
            media(12, takenAt = 7000, relativePath = "DCIM/Camera/"),
            media(11, takenAt = 7000, relativePath = "DCIM/Camera/"),
            media(9, takenAt = 9000, relativePath = "DCIM/Camera/"),
        )
        val (items, index) = ExternalMedia.roll(burst, 11)!!
        assertEquals(listOf(9L, 12L, 11L, 10L), items.map { it.id })
        assertEquals(2, index)
    }

    @Test
    fun itOpensAtThePhotoThatWasOpened() {
        for ((id, at) in listOf(5L to 0, 3L to 1, 1L to 2)) {
            val (items, index) = ExternalMedia.roll(library, id)!!
            assertEquals(at, index)
            assertEquals(id, items[index].id)
        }
    }

    @Test
    fun aPhotoAloneInItsFolderOpensAlone() {
        val (items, index) = ExternalMedia.roll(library, 4)!!
        assertEquals(listOf(4L), items.map { it.id })
        assertEquals(0, index)
    }

    @Test
    fun aPhotoNotInTheLibraryHasNoRoll() {
        // A file from a chat app, or no photo access: it opens on its own.
        assertNull(ExternalMedia.roll(library, 99))
        assertNull(ExternalMedia.roll(emptyList(), 1))
    }

    @Test
    fun foldersAreTellApartByTheirIdNotTheirName() {
        // Two folders both called "Camera" (DCIM/Camera and an SD card's) are different folders.
        val two = listOf(
            media(1, relativePath = "DCIM/Camera/", bucketId = 10, bucketName = "Camera"),
            media(2, relativePath = "DCIM/Camera/", bucketId = 20, bucketName = "Camera"),
            media(3, relativePath = "DCIM/Camera/", bucketId = 10, bucketName = "Camera"),
        )
        assertEquals(listOf(3L, 1L), ExternalMedia.roll(two, 3)!!.first.map { it.id })
    }
}
