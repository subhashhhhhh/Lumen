package com.subhashh.lumen.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * The wide window's flowing grid (9c82288) over random libraries: rows exactly fill the grid,
 * photos keep their shapes, a day's gap and date sit only where a day starts, and every day gets
 * exactly one date over its first photo. Plain JVM: runs on the build server.
 */
class FlowPropertiesTest {

    private class Library(val shapes: FloatArray, val starts: BooleanArray)

    private fun library(random: Random, size: Int): Library {
        val shapes = FloatArray(size) {
            when {
                random.nextInt(20) == 0 -> shape(0, 0)
                random.nextInt(15) == 0 -> shape(1 + random.nextInt(20_000), 1 + random.nextInt(300))
                else -> shape(500 + random.nextInt(4000), 500 + random.nextInt(4000))
            }
        }
        // Days of 1 to ~30 photos; the first photo always starts one.
        val starts = BooleanArray(size)
        var i = 0
        while (i < size) {
            starts[i] = true
            i += 1 + (if (random.nextInt(3) == 0) random.nextInt(30) else random.nextInt(3))
        }
        return Library(shapes, starts)
    }

    private fun check(seed: Int, lib: Library, columns: Int) {
        val rows = flowRows(lib.shapes, lib.starts, columns)
        val where = "seed $seed columns $columns"
        // Every photo once, in order.
        assertEquals(where, lib.shapes.indices.toList(), rows.flatMap { it.items.toList() })
        rows.forEachIndexed { r, row ->
            val width = row.spans.sum()
            if (r < rows.lastIndex) assertEquals("$where row $r: not the grid's full width", MosaicUnits, width)
            else assertTrue("$where last row $width wide", width <= MosaicUnits)
            row.items.forEachIndexed { k, i ->
                // A gap only before a photo that starts a day, and never at the row's start.
                val wantLead = if (k > 0 && lib.starts[i]) DayGapUnits else 0
                assertEquals("$where row $r photo $i: gap", wantLead, row.leads[k])
                val units = row.spans[k] - row.leads[k]
                assertTrue("$where photo $i has no width", units >= 1)
                // Its own shape, within rounding.
                assertTrue(
                    "$where photo $i: $units units for shape ${lib.shapes[i]} at height ${row.height}",
                    abs(units.toFloat() / MosaicUnits - lib.shapes[i] * row.height) <= 1.5f / MosaicUnits,
                )
            }
            // A date over each photo that starts a day in this row, in order, where that photo
            // begins, not overlapping the next.
            val dayStarts = row.items.filter { lib.starts[it] }
            assertEquals("$where row $r: labels", dayStarts, row.labels.map { it.item })
            var x = 0
            val begins = IntArray(row.items.size)
            row.items.indices.forEach { k -> begins[k] = x + row.leads[k]; x += row.spans[k] }
            row.labels.forEachIndexed { l, label ->
                val k = row.items.indexOf(label.item)
                assertEquals("$where row $r: label starts where its photo does", begins[k], label.start)
                assertTrue("$where row $r: label $label backwards", label.end > label.start)
                assertTrue("$where row $r: label $label past the edge", label.end <= MosaicUnits)
                row.labels.getOrNull(l + 1)?.let { next -> assertTrue("$where row $r: labels overlap", label.end <= next.start) }
            }
        }
        // Each day's date appears once in the whole grid.
        assertEquals(where, lib.starts.count { it }, rows.sumOf { it.labels.size })
    }

    @Test
    fun randomLibrariesAtPhoneAndWindowWidths() {
        for (seed in 0 until 300) {
            val random = Random(seed)
            val lib = library(random, 1 + random.nextInt(300))
            check(seed, lib, 2 + random.nextInt(30))
        }
    }

    @Test
    fun oneDayOfManyPhotosHasOneDate() {
        val n = 200
        val lib = Library(FloatArray(n) { shape(4000, 3000) }, BooleanArray(n).also { it[0] = true })
        val rows = flowRows(lib.shapes, lib.starts, 6)
        assertEquals(1, rows.sumOf { it.labels.size })
        assertEquals(1, rows.first().labels.size)
        check(-1, lib, 6)
    }

    @Test
    fun manyOnePhotoDaysShareRows() {
        // A day per photo: days sit side by side, each under its own date, rather than a row each.
        val n = 60
        val lib = Library(FloatArray(n) { 1f }, BooleanArray(n) { true })
        val rows = flowRows(lib.shapes, lib.starts, 5)
        assertTrue("${rows.size} rows for 60 one-photo days at 5 across", rows.size < n / 2)
        check(-2, lib, 5)
    }

    @Test
    fun noPhotosNoRows() {
        assertTrue(flowRows(FloatArray(0), BooleanArray(0), 5).isEmpty())
    }
}
