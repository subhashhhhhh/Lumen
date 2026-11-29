package com.subhashh.lumen.ui.library

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.ln

/**
 * A wide window's grid, as Google Photos lays it out: justified rows of whole photos at their
 * own shapes (like [mosaicLayout]), but days don't take a row each. A day with a photo or two
 * takes only the width it needs and the next day starts beside it, a little apart, under its own
 * date; a busy day runs on over as many rows as it needs, its date only over its first.
 *
 * The grid is [MosaicUnits] columns wide. Every photo in a row has the row's height ([FlowRow.height],
 * a fraction of the grid's width); a photo that starts a day mid-row is pushed along by
 * [DayGapUnits] ([FlowRow.leads]), inside its own span.
 */
@Immutable
class FlowRow(
    /** Indexes of the photos in this row, in order. */
    val items: IntArray,
    /** Each photo's span, its lead included. */
    val spans: IntArray,
    /** Units of space before each photo: a new day's gap, else 0. */
    val leads: IntArray,
    /** The row's height as a fraction of the grid's width. */
    val height: Float,
    /** The dates over this row: one per day that starts in it. */
    val labels: List<FlowLabel>,
)

/** A day's date over a row: over its first photo, running to where the next day starts. */
@Immutable
data class FlowLabel(val item: Int, val start: Int, val end: Int)

/** The space between two days in a row, in grid units. */
const val DayGapUnits = 1

/** A day's gap counted against a row's width while filling it, in photo-shape terms. */
private const val DayGapShape = 0.1f

/**
 * Rows for photos of [shapes] (width / height), where [starts] marks the first photo of each day.
 * A row takes photos until it's about as tall as a square cell would be at [columns] across, then
 * stretches to fill the width; the last row keeps that height and leaves the rest empty.
 */
fun flowRows(shapes: FloatArray, starts: BooleanArray, columns: Int): List<FlowRow> {
    val target = columns.toFloat().coerceAtLeast(1f)
    val rows = ArrayList<FlowRow>()
    val row = ArrayList<Int>()
    var sum = 0f

    fun place(last: Boolean) {
        if (row.isEmpty()) return
        val leads = IntArray(row.size) { k -> if (k > 0 && starts[row[k]]) DayGapUnits else 0 }
        val available = MosaicUnits - leads.sum()
        val shapesSum = row.sumOf { shapes[it].toDouble() }.toFloat()
        val full = !last || sum >= target
        // A short last row keeps the target height: as if its photos filled the target's width.
        val width = if (full) shapesSum else maxOf(shapesSum, target - (sum - shapesSum))
        val raw = FloatArray(row.size) { shapes[row[it]] / width * available }
        val units = IntArray(row.size) { maxOf(1, raw[it].toInt()) }
        var left = (if (full) available else minOf(available, raw.sum().toInt())) - units.sum()
        for (k in row.indices.sortedByDescending { raw[it] - units[it] }) {
            if (left <= 0) break
            units[k]++
            left--
        }
        while (left < 0) {
            val k = units.indices.maxBy { units[it] }
            units[k]--
            left++
        }
        val spans = IntArray(row.size) { units[it] + leads[it] }
        val labels = ArrayList<FlowLabel>()
        var at = 0
        row.forEachIndexed { k, i ->
            if (k == 0 || starts[i]) {
                // The day before ends where this one's gap begins.
                labels.lastOrNull()?.let { labels[labels.lastIndex] = it.copy(end = at) }
                if (starts[i]) labels += FlowLabel(i, at + leads[k], MosaicUnits)
            }
            at += spans[k]
        }
        rows += FlowRow(row.toIntArray(), spans, leads, available.toFloat() / MosaicUnits / width, labels)
        row.clear()
        sum = 0f
    }

    for (i in shapes.indices) {
        val a = shapes[i]
        val add = a + if (row.isNotEmpty() && starts[i]) DayGapShape else 0f
        // Close the row before this photo when that leaves it nearer the target height than taking it.
        if (row.isNotEmpty() && sum + add > target && abs(ln(sum / target)) < abs(ln((sum + add) / target))) place(last = false)
        val gap = if (row.isNotEmpty() && starts[i]) DayGapShape else 0f
        row += i
        sum += a + gap
        // Each photo needs at least one unit, plus its gap.
        if (row.size >= MosaicUnits / 3) place(last = false)
    }
    place(last = true)
    return rows
}
