package com.subhashh.lumen.ui.library

import com.subhashh.lumen.data.media
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The keyboard in photo grids (7104f6d): Shift ranges, moving the highlight past date headers,
 * and Ctrl + / − through the column steps pinch-zoom uses.
 */
@RunWith(RobolectricTestRunner::class)
class GridKeysTest {

    // Header, 3 photos, header, 2 photos, a flow label row, 1 photo.
    private val entries: List<GridEntry> = listOf(
        GridEntry.Header("Mon", 1),
        GridEntry.Cell(media(10), 0), GridEntry.Cell(media(11), 1), GridEntry.Cell(media(12), 2),
        GridEntry.Header("Tue", 2),
        GridEntry.Cell(media(20), 3), GridEntry.Cell(media(21), 4),
        GridEntry.Labels(listOf(GridEntry.Labels.Placed("Wed", 0, 120)), 3),
        GridEntry.Cell(media(30), 5),
    )

    @Test
    fun aShiftRangeIsEveryPhotoBetweenInOrderHeadersLeftOut() {
        assertEquals(listOf(11L, 12L, 20L, 21L), rangeIds(entries, 2, 6).toList())
        // Either direction gives the same photos.
        assertEquals(rangeIds(entries, 2, 6), rangeIds(entries, 6, 2))
        assertEquals(listOf(10L), rangeIds(entries, 1, 1).toList())
        assertTrue(rangeIds(entries, 0, 0).isEmpty()) // a header alone
    }

    @Test
    fun aRangeOffTheEndsStopsAtTheEnds() {
        assertEquals(listOf(10L, 11L, 12L, 20L, 21L, 30L), rangeIds(entries, -5, 99).toList())
        assertTrue(rangeIds(emptyList(), 0, 3).isEmpty())
    }

    @Test
    fun theHighlightSkipsHeadersAndLabelRows() {
        assertEquals(5, nextCell(entries, 3, +1)) // past "Tue"
        assertEquals(3, nextCell(entries, 5, -1))
        assertEquals(8, nextCell(entries, 6, +1)) // past the flow label row
        assertEquals(1, nextCell(entries, 0, +1))
    }

    @Test
    fun theHighlightStaysPutAtEitherEnd() {
        assertEquals(8, nextCell(entries, 8, +1))
        assertEquals(1, nextCell(entries, 1, -1)) // only a header before it
        assertEquals(0, nextCell(emptyList(), 0, +1))
    }

    @Test
    fun ctrlPlusAndMinusStepThroughThePinchSteps() {
        // The steps are 1, 2, 3, 4, 5, 6, 8: Ctrl + (fewer, bigger photos) and Ctrl − (more).
        assertEquals(4, columnStep(5, fewer = true))
        assertEquals(6, columnStep(5, fewer = false))
        assertEquals(8, columnStep(6, fewer = false))
        assertEquals(6, columnStep(8, fewer = true))
    }

    @Test
    fun theStepsStopAtTheirEnds() {
        assertEquals(1, columnStep(1, fewer = true))
        assertEquals(8, columnStep(8, fewer = false))
    }

    @Test
    fun aCountBetweenStepsSnapsToTheNearestFirst() {
        // 7 isn't a step (from an old setting, or a wide window's own value): treat it as its nearest.
        val fewer = columnStep(7, fewer = true)
        val more = columnStep(7, fewer = false)
        assertTrue("$fewer for fewer than 7", fewer < 7)
        assertTrue("$more for more than 7", more >= 8)
        // Far outside the steps: back onto them, never further out.
        assertEquals(8, columnStep(30, fewer = false))
        assertEquals(6, columnStep(30, fewer = true))
    }
}
