package com.subhashh.lumen.ui.library

import android.view.KeyEvent
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.subhashh.lumen.ui.components.KeyShortcuts
import com.subhashh.lumen.ui.components.LumenKeys
import com.subhashh.lumen.ui.components.isEnter
import com.subhashh.lumen.ui.components.withCtrl
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * A photo grid with a keyboard (and a mouse): a highlight the arrow keys move, Enter to open
 * (or tick, while selecting), Shift + arrows or Shift + click to select a range, Ctrl + click to
 * add one, Ctrl + A for all, Ctrl + plus / minus for fewer or more columns.
 */
@Stable
class GridKeys {
    /** The highlighted grid index (a photo's, never a header's); -1 for none. */
    var highlight by mutableIntStateOf(-1)

    /** Drawn only once the keyboard's been used: a click alone leaves no ring behind. */
    var visible by mutableStateOf(false)

    /** Where a Shift range starts: the last photo clicked or moved to without Shift. */
    var anchor = -1

    /**
     * A click on the photo at grid index [index], with Shift or Ctrl held: true when that's a
     * range or an added photo (the caller does nothing else); false for a plain click.
     */
    fun click(index: Int, entries: List<GridEntry>, selection: Set<Long>?, onSelectionChange: (Set<Long>?) -> Unit): Boolean {
        val id = (entries.getOrNull(index) as? GridEntry.Cell)?.item?.id ?: return false
        highlight = index
        when {
            LumenKeys.shift && anchor >= 0 -> onSelectionChange(rangeIds(entries, anchor, index))
            LumenKeys.ctrl -> {
                val current = selection.orEmpty()
                onSelectionChange(if (id in current) current - id else current + id)
                anchor = index
            }
            else -> {
                anchor = index
                return false
            }
        }
        return true
    }
}

@Composable
fun rememberGridKeys(): GridKeys = remember { GridKeys() }

/** The photos' ids from grid index [a] to [b], both included, in either order. */
internal fun rangeIds(entries: List<GridEntry>, a: Int, b: Int): Set<Long> {
    val from = minOf(a, b).coerceAtLeast(0)
    val to = maxOf(a, b).coerceAtMost(entries.lastIndex)
    return (from..to).mapNotNullTo(LinkedHashSet()) { (entries[it] as? GridEntry.Cell)?.item?.id }
}

/** The next photo's grid index from [from] going [step] (±1) through the entries; [from] when there's none. */
internal fun nextCell(entries: List<GridEntry>, from: Int, step: Int): Int {
    var i = from + step
    while (i in entries.indices) {
        if (entries[i] is GridEntry.Cell) return i
        i += step
    }
    return from
}

/** A column-count step from [columns]: [fewer] zooms in (bigger photos). */
internal fun columnStep(columns: Int, fewer: Boolean): Int {
    val at = ColumnSteps.indices.minBy { abs(ColumnSteps[it] - columns) }
    return ColumnSteps[(at + if (fewer) -1 else 1).coerceIn(0, ColumnSteps.lastIndex)]
}

/** Answers the keyboard for a grid while [enabled]. */
@Composable
fun GridKeyShortcuts(
    keys: GridKeys,
    enabled: Boolean,
    gridState: LazyGridState,
    entries: List<GridEntry>,
    selection: Set<Long>?,
    onSelectionChange: (Set<Long>?) -> Unit,
    onOpen: (itemIndex: Int) -> Unit,
    columns: Int,
    onColumnsChange: (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    fun moveTo(target: Int, extend: Boolean) {
        val from = keys.highlight
        keys.highlight = target
        keys.visible = true
        if (extend) {
            if (keys.anchor < 0) keys.anchor = from.coerceAtLeast(target)
            onSelectionChange(rangeIds(entries, keys.anchor, target))
        } else {
            keys.anchor = target
        }
        scope.launch { reveal(gridState, target) }
    }

    KeyShortcuts(LumenKeys.Layer.Grid, enabled = enabled && entries.isNotEmpty()) { event ->
        val ctrl = event.withCtrl
        val shift = event.isShiftPressed
        // The first arrow press shows the highlight on a photo in view, without moving yet.
        fun start(): Boolean {
            if (keys.highlight in entries.indices && entries[keys.highlight] is GridEntry.Cell) {
                if (keys.highlight in gridState.layoutInfo.visibleItemsInfo.map { it.index }) return false
            }
            val first = gridState.layoutInfo.visibleItemsInfo.firstOrNull { entries.getOrNull(it.index) is GridEntry.Cell }?.index
                ?: nextCell(entries, -1, 1)
            keys.highlight = first
            keys.anchor = first
            keys.visible = true
            return true
        }
        when {
            ctrl && event.keyCode == KeyEvent.KEYCODE_A -> {
                onSelectionChange(rangeIds(entries, 0, entries.lastIndex))
                true
            }
            ctrl && (event.keyCode == KeyEvent.KEYCODE_EQUALS || event.keyCode == KeyEvent.KEYCODE_PLUS || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ADD) -> {
                onColumnsChange(columnStep(columns, fewer = true))
                true
            }
            ctrl && (event.keyCode == KeyEvent.KEYCODE_MINUS || event.keyCode == KeyEvent.KEYCODE_NUMPAD_SUBTRACT) -> {
                onColumnsChange(columnStep(columns, fewer = false))
                true
            }
            ctrl -> false
            event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!start()) {
                    val forward = (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl
                    moveTo(nextCell(entries, keys.highlight, if (forward) 1 else -1), shift)
                }
                true
            }
            event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!start()) {
                    val down = event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                    scope.launch {
                        val target = rowNeighbour(gridState, entries, keys.highlight, down)
                        if (target != keys.highlight) moveTo(target, shift)
                    }
                }
                true
            }
            event.keyCode == KeyEvent.KEYCODE_MOVE_HOME -> { moveTo(nextCell(entries, -1, 1), shift); true }
            event.keyCode == KeyEvent.KEYCODE_MOVE_END -> { moveTo(nextCell(entries, entries.size, -1), shift); true }
            event.isEnter || event.keyCode == KeyEvent.KEYCODE_SPACE -> {
                val cell = entries.getOrNull(keys.highlight) as? GridEntry.Cell
                if (cell == null || !keys.visible) return@KeyShortcuts false
                val current = selection
                if (current == null) onOpen(cell.itemIndex)
                else onSelectionChange(if (cell.item.id in current) current - cell.item.id else current + cell.item.id)
                true
            }
            else -> false
        }
    }
}

/**
 * The photo above or below grid index [from], nearest it across: in the next row up or down
 * among what's laid out, scrolling a row's height to bring it in when it isn't yet.
 */
private suspend fun rowNeighbour(state: LazyGridState, entries: List<GridEntry>, from: Int, down: Boolean): Int {
    repeat(2) {
        val infos = state.layoutInfo.visibleItemsInfo.filter { entries.getOrNull(it.index) is GridEntry.Cell }
        val here = infos.firstOrNull { it.index == from }
        if (here == null) {
            state.scrollToItem(from)
            withFrameNanos { }
            return@repeat
        }
        val middle = here.offset.y + here.size.height / 2
        val candidates = infos.filter { if (down) it.offset.y > middle else it.offset.y + it.size.height < middle }
        if (candidates.isNotEmpty()) {
            val rowTop = if (down) candidates.minOf { it.offset.y } else candidates.maxOf { it.offset.y }
            val x = here.offset.x + here.size.width / 2
            return candidates.filter { it.offset.y == rowTop }.minBy { abs(it.offset.x + it.size.width / 2 - x) }.index
        }
        // Nothing laid out that way yet: scroll a row and look again.
        state.scrollBy((if (down) 1 else -1) * here.size.height.toFloat())
        withFrameNanos { }
    }
    return from
}

/** Scrolls just enough to show grid index [index] whole, clear of the page's top and bottom bars. */
private suspend fun reveal(state: LazyGridState, index: Int) {
    val info: LazyGridItemInfo = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: run {
        state.animateScrollToItem(index)
        return
    }
    val layout = state.layoutInfo
    val bottom = layout.viewportEndOffset - layout.afterContentPadding
    val top = 0
    when {
        info.offset.y < top -> state.animateScrollBy((info.offset.y - top).toFloat())
        info.offset.y + info.size.height > bottom -> state.animateScrollBy((info.offset.y + info.size.height - bottom).toFloat())
    }
}
