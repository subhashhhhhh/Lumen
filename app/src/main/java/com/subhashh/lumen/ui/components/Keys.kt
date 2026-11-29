package com.subhashh.lumen.ui.components

import android.view.KeyEvent
import com.subhashh.lumen.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/**
 * Keyboard shortcuts, for tablets with a keyboard (Samsung's book covers, desktop mode). The
 * activity hands every key press here first ([dispatch]), unless something is being typed into.
 * Screens add handlers while they're showing ([KeyShortcuts]); the highest [Layer] goes first,
 * and a handler that doesn't want a key passes it on by returning false.
 */
object LumenKeys {
    /** Who answers first: the viewer over a grid, a grid over the shortcuts that work anywhere. */
    enum class Layer { Anywhere, Grid, Viewer }

    private class Entry(val layer: Layer, val handle: (KeyEvent) -> Boolean)

    private val entries = ArrayList<Entry>()

    /** Shift is held: a click selects up to it (see the grid's range selection). */
    @Volatile
    var shift = false
        private set

    /** Ctrl (or Meta, on keyboards that call it Command) is held: a click adds to the selection. */
    @Volatile
    var ctrl = false
        private set

    /**
     * A key press or release from the activity. [typing] is true while a text field has the
     * keyboard: then every key is its own (Ctrl+A selects its text, not the photos).
     */
    fun dispatch(event: KeyEvent, typing: Boolean): Boolean {
        shift = event.isShiftPressed
        ctrl = event.isCtrlPressed || event.isMetaPressed
        if (typing) return false
        if (event.action != KeyEvent.ACTION_DOWN) return false
        // Newest first within a layer: a page opened on top of another answers before it.
        val ordered = entries.withIndex().sortedWith(compareByDescending<IndexedValue<Entry>> { it.value.layer }.thenByDescending { it.index })
        return ordered.any { it.value.handle(event) }
    }

    internal fun add(layer: Layer, handle: (KeyEvent) -> Boolean): Any {
        val entry = Entry(layer, handle)
        entries += entry
        return entry
    }

    internal fun remove(token: Any) {
        entries.remove(token)
    }
}

/** Answers key presses while this is composed and [enabled]. Return true for a key it used. */
@Composable
fun KeyShortcuts(layer: LumenKeys.Layer, enabled: Boolean = true, handle: (KeyEvent) -> Boolean) {
    val current by rememberUpdatedState(handle)
    val on by rememberUpdatedState(enabled)
    DisposableEffect(layer) {
        val token = LumenKeys.add(layer) { event -> on && current(event) }
        onDispose { LumenKeys.remove(token) }
    }
}

/** Ctrl (or Command) held for this key. */
val KeyEvent.withCtrl: Boolean get() = isCtrlPressed || isMetaPressed

/** Enter, or the number pad's. */
val KeyEvent.isEnter: Boolean get() = keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

/** Lumen's shortcuts as Android lists them (Meta + /): what works anywhere, in the viewer, in grids. */
fun shortcutGroups(context: android.content.Context): List<android.view.KeyboardShortcutGroup> {
    fun item(label: Int, key: Int, mods: Int = 0) = android.view.KeyboardShortcutInfo(context.getString(label), key, mods)
    val ctrl = KeyEvent.META_CTRL_ON
    return listOf(
        android.view.KeyboardShortcutGroup(
            context.getString(R.string.keys_group_anywhere),
            listOf(
                item(R.string.keys_search, KeyEvent.KEYCODE_F, ctrl),
                item(R.string.keys_library, KeyEvent.KEYCODE_1, ctrl),
                item(R.string.keys_collections, KeyEvent.KEYCODE_2, ctrl),
                item(R.string.keys_settings, KeyEvent.KEYCODE_COMMA, ctrl),
                item(R.string.keys_back, KeyEvent.KEYCODE_ESCAPE),
            ),
        ),
        android.view.KeyboardShortcutGroup(
            context.getString(R.string.keys_group_viewer),
            listOf(
                item(R.string.keys_previous, KeyEvent.KEYCODE_DPAD_LEFT),
                item(R.string.keys_next, KeyEvent.KEYCODE_DPAD_RIGHT),
                item(R.string.keys_play, KeyEvent.KEYCODE_SPACE),
                item(R.string.keys_details, KeyEvent.KEYCODE_I),
                item(R.string.keys_favorite, KeyEvent.KEYCODE_F),
                item(R.string.keys_delete, KeyEvent.KEYCODE_FORWARD_DEL),
                item(R.string.keys_zoom_in, KeyEvent.KEYCODE_EQUALS),
                item(R.string.keys_zoom_out, KeyEvent.KEYCODE_MINUS),
                item(R.string.keys_zoom_fit, KeyEvent.KEYCODE_0),
                item(R.string.keys_edit, KeyEvent.KEYCODE_E),
                item(R.string.keys_copy, KeyEvent.KEYCODE_C, ctrl),
            ),
        ),
        android.view.KeyboardShortcutGroup(
            context.getString(R.string.keys_group_grid),
            listOf(
                item(R.string.keys_move, KeyEvent.KEYCODE_DPAD_DOWN),
                item(R.string.keys_open, KeyEvent.KEYCODE_ENTER),
                item(R.string.keys_select_range, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_SHIFT_ON),
                item(R.string.keys_select_all, KeyEvent.KEYCODE_A, ctrl),
                item(R.string.keys_fewer_columns, KeyEvent.KEYCODE_EQUALS, ctrl),
                item(R.string.keys_more_columns, KeyEvent.KEYCODE_MINUS, ctrl),
            ),
        ),
    )
}
