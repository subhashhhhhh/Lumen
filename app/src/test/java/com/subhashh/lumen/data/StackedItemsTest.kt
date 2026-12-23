package com.subhashh.lumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Library with takes of the same shot under one photo. */
@RunWith(RobolectricTestRunner::class)
class StackedItemsTest {
    private val items = (1L..7L).map { media(it, takenAt = it * 1000, relativePath = "DCIM/Camera/") }
    private val groups = listOf(listOf(2L, 3L, 4L), listOf(6L, 7L))
    private fun ids(items: List<MediaItem>?) = items?.map { it.id }

    @Test
    fun eachStackIsItsLastPhoto() {
        val s = StackedItems.of(items, groups, emptySet(), emptySet())
        assertEquals(listOf(1L, 4L, 5L, 7L), ids(s.shown))
        assertEquals(3, s.size(4))
        assertEquals(0, s.size(5))
        assertEquals(listOf(2L, 3L, 4L), ids(s.stackOf(2)))
        assertNull(s.stackOf(5))
        assertEquals(4L, s.top(3))
    }

    @Test
    fun theUsersChoiceComesBeforeAFavouriteBeforeTheLast() {
        val loved = items.map { if (it.id == 3L) it.copy(isFavorite = true) else it }
        assertEquals(listOf(1L, 3L, 5L, 7L), ids(StackedItems.of(loved, groups, emptySet(), emptySet()).shown))
        assertEquals(listOf(1L, 2L, 5L, 7L), ids(StackedItems.of(loved, groups, setOf(2L), emptySet()).shown))
    }

    @Test
    fun aRawFileIsOnTopOnlyWhenItsAllThereIs() {
        val raw = items.map { if (it.id == 7L) it.copy(name = "7.dng", mimeType = "image/x-adobe-dng") else it }
        assertEquals(listOf(1L, 4L, 5L, 6L), ids(StackedItems.of(raw, groups, emptySet(), emptySet()).shown))
    }

    @Test
    fun takenOutOrGonePhotosLeaveTheRestStacked() {
        val s = StackedItems.of(items, groups, emptySet(), setOf(3L, 7L))
        // 3 stands alone; 6 has nothing left to be stacked with.
        assertEquals(listOf(1L, 3L, 4L, 5L, 6L, 7L), ids(s.shown))
        assertEquals(listOf(2L, 4L), ids(s.stackOf(4)))
        val deleted = StackedItems.of(items.filter { it.id != 4L }, groups, setOf(4L), emptySet())
        assertEquals(listOf(1L, 3L, 5L, 7L), ids(deleted.shown))
    }

    @Test
    fun aStackIsChosenAndLetGoWhole() {
        val s = StackedItems.of(items, groups, emptySet(), emptySet())
        val chosen = s.expand(setOf(1L, 4L))
        assertEquals(setOf(1L, 2L, 3L, 4L), chosen)
        // Its cell tapped again takes the top out; the rest goes with it.
        assertEquals(setOf(1L), s.expand(chosen - 4L))
    }
}
