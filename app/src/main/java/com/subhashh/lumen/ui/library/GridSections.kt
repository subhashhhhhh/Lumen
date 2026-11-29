package com.subhashh.lumen.ui.library

import android.content.Context
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.subhashh.lumen.R
import com.subhashh.lumen.data.MediaItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Settings → Library → Section Headers. [labelRes] is [label] as a string resource. */
enum class SectionMode(@StringRes val labelRes: Int) {
    None(R.string.main_section_none),
    Months(R.string.main_section_months),
    Days(R.string.main_section_days),
}

/** One cell of a sectioned grid: a date header spanning the row, or a photo. */
@Immutable
sealed interface GridEntry {
    data class Header(val label: String, val key: Long) : GridEntry
    data class Cell(val item: MediaItem, val itemIndex: Int) : GridEntry
    /** A flowing grid's dates over one row ([flowRows]): each label's text and where it sits, in grid units. */
    data class Labels(val labels: List<Placed>, val key: Long) : GridEntry {
        data class Placed(val text: String, val start: Int, val end: Int)
    }
}

/** A flowing grid's cells: each entry's span and gap in grid units, and its row's height (a fraction of the width). */
@Immutable
class FlowCells(val spans: IntArray, val leads: IntArray, val heights: FloatArray)

/**
 * A photo grid with date headers mixed in. Callers think in item indexes (the viewer, Years /
 * Months, "open at the newest"); the grid thinks in its own, headers included. [gridIndexOf]
 * translates.
 */
@Immutable
class GridSections(
    val entries: List<GridEntry>,
    private val gridIndex: IntArray,
    /** Set when this is a flowing grid ([flowed]): [MosaicUnits] columns, cells spanning these. */
    val flow: FlowCells? = null,
) {
    fun gridIndexOf(itemIndex: Int): Int = gridIndex.getOrElse(itemIndex) { itemIndex }

    /**
     * The same photos as a wide window's flowing grid ([flowRows]): days side by side in
     * justified rows, each row's dates over it. Item indexes stay as they were.
     */
    fun flowed(columns: Int): GridSections {
        // Already flowing: its dates are label rows now, not headers, and would be lost.
        if (flow != null) return this
        val cells = entries.filterIsInstance<GridEntry.Cell>()
        val starts = BooleanArray(cells.size)
        val labels = arrayOfNulls<String>(cells.size)
        var pending: String? = null
        var n = 0
        for (entry in entries) when (entry) {
            is GridEntry.Header -> pending = entry.label
            is GridEntry.Cell -> {
                if (pending != null) {
                    starts[n] = true
                    labels[n] = pending
                    pending = null
                }
                n++
            }
            is GridEntry.Labels -> Unit
        }
        val shapes = FloatArray(cells.size) { shape(cells[it].item.width, cells[it].item.height) }
        val rows = flowRows(shapes, starts, columns)
        val out = ArrayList<GridEntry>(cells.size + rows.size)
        val spans = ArrayList<Int>(cells.size + rows.size)
        val leads = ArrayList<Int>(cells.size + rows.size)
        val heights = ArrayList<Float>(cells.size + rows.size)
        val index = IntArray(gridIndex.size)
        for (row in rows) {
            val placed = row.labels.mapNotNull { l -> labels[l.item]?.let { GridEntry.Labels.Placed(it, l.start, l.end) } }
            if (placed.isNotEmpty()) {
                out += GridEntry.Labels(placed, cells[row.items[0]].item.id)
                spans += MosaicUnits
                leads += 0
                heights += 0f
            }
            row.items.forEachIndexed { k, i ->
                val cell = cells[i]
                if (cell.itemIndex in index.indices) index[cell.itemIndex] = out.size
                out += cell
                spans += row.spans[k]
                leads += row.leads[k]
                heights += row.height
            }
        }
        return GridSections(out, index, FlowCells(spans.toIntArray(), leads.toIntArray(), heights.toFloatArray()))
    }

    /** The photo at a grid index, or the first one after a header. */
    fun itemAt(gridIndex: Int): MediaItem? {
        val i = gridIndex.coerceIn(0, (entries.size - 1).coerceAtLeast(0))
        // A header is always followed by at least one photo.
        return (entries.getOrNull(i) as? GridEntry.Cell ?: entries.getOrNull(i + 1) as? GridEntry.Cell)?.item
    }

    companion object {
        /** [context] supplies the localized "Today" / "Yesterday" for day headers. */
        fun of(context: Context, items: List<MediaItem>, mode: SectionMode): GridSections {
            if (mode == SectionMode.None) {
                return GridSections(items.mapIndexed { i, item -> GridEntry.Cell(item, i) }, IntArray(items.size) { it })
            }
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val formats = Formats(context)
            val entries = ArrayList<GridEntry>(items.size + items.size / 8)
            val gridIndex = IntArray(items.size)
            var lastKey = Long.MIN_VALUE
            items.forEachIndexed { i, item ->
                val date = Instant.ofEpochMilli(item.takenAt).atZone(zone).toLocalDate()
                val key = if (mode == SectionMode.Days) date.toEpochDay() else date.year * 12L + date.monthValue
                if (key != lastKey) {
                    entries += GridEntry.Header(formats.label(date, mode, today), key)
                    lastKey = key
                }
                gridIndex[i] = entries.size
                entries += GridEntry.Cell(item, i)
            }
            return GridSections(entries, gridIndex)
        }

        /** Header formats in the current locale: "October 2026", "Sun, 25 Oct" (or that locale's order). */
        private class Formats(context: Context) {
            private val locale = Locale.getDefault()
            private val monthFormat = pattern("MMMMyyyy")
            private val dayFormat = pattern("EEEdMMM")
            private val dayYearFormat = pattern("EEEdMMMyyyy")
            private val todayLabel = context.getString(R.string.main_today)
            private val yesterdayLabel = context.getString(R.string.main_yesterday)

            private fun pattern(skeleton: String) =
                DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

            fun label(date: LocalDate, mode: SectionMode, today: LocalDate): String = when {
                mode == SectionMode.Months -> if (date.year == today.year && date.month == today.month) {
                    date.month.getDisplayName(TextStyle.FULL, locale)
                } else {
                    monthFormat.format(date)
                }
                date == today -> todayLabel
                date == today.minusDays(1) -> yesterdayLabel
                date.year == today.year -> dayFormat.format(date)
                else -> dayYearFormat.format(date)
            }
        }
    }
}
