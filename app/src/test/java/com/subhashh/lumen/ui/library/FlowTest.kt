package com.subhashh.lumen.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A wide window's flowing grid: days side by side in justified rows. */
class FlowTest {
    private fun days(vararg counts: Int, shape: Float = 1f): Pair<FloatArray, BooleanArray> {
        val n = counts.sum()
        val starts = BooleanArray(n)
        var at = 0
        for (c in counts) {
            starts[at] = true
            at += c
        }
        return FloatArray(n) { shape } to starts
    }

    @Test
    fun everyPhotoIsPlacedOnceInOrder() {
        val (shapes, starts) = days(1, 3, 1, 12, 2, 1, 1, 7)
        val rows = flowRows(shapes, starts, columns = 6)
        assertEquals(shapes.indices.toList(), rows.flatMap { it.items.toList() })
    }

    @Test
    fun fullRowsFillTheWidthExactly() {
        val mix = floatArrayOf(0.5f, 0.75f, 1.33f, 1.78f, 1f)
        val (base, starts) = days(1, 1, 2, 9, 1, 3, 1, 1, 14, 2, 1, 5)
        val shapes = FloatArray(base.size) { mix[it % mix.size] }
        val rows = flowRows(shapes, starts, columns = 7)
        for (row in rows.dropLast(1)) assertEquals(MosaicUnits, row.spans.sum())
        assertTrue(rows.last().spans.sum() <= MosaicUnits)
    }

    @Test
    fun smallDaysShareARow() {
        // Six days of one photo each: a 6-across grid fits them all in one row.
        val (shapes, starts) = days(1, 1, 1, 1, 1, 1)
        val rows = flowRows(shapes, starts, columns = 6)
        assertEquals(1, rows.size)
        assertEquals(6, rows[0].labels.size)
    }

    @Test
    fun aNewDayMidRowGetsAGapAndItsOwnLabel() {
        val (shapes, starts) = days(2, 2)
        val row = flowRows(shapes, starts, columns = 4).single()
        assertEquals(listOf(0, 0, DayGapUnits, 0), row.leads.toList())
        val (first, second) = row.labels
        assertEquals(0, first.start)
        // The first day's label stops where the second day's gap begins.
        assertEquals(row.spans[0] + row.spans[1], first.end)
        assertEquals(first.end + DayGapUnits, second.start)
        assertEquals(MosaicUnits, second.end)
    }

    @Test
    fun aDayCarriedOntoTheNextRowIsNotLabelledAgain() {
        val (shapes, starts) = days(10)
        val rows = flowRows(shapes, starts, columns = 4)
        assertTrue(rows.size > 1)
        assertEquals(1, rows[0].labels.size)
        rows.drop(1).forEach { assertTrue(it.labels.isEmpty()) }
    }

    @Test
    fun aRowSharesOneHeight() {
        val (shapes, starts) = days(3, 1, 4)
        val rows = flowRows(shapes, starts, columns = 5)
        // Each row's height is about a square cell's at 5 across (1/5 of the width).
        rows.dropLast(1).forEach { assertEquals(0.2f, it.height, 0.08f) }
    }
}
