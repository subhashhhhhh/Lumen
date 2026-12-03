package com.subhashh.lumen.ui.components

import androidx.compose.material3.PlainTooltip
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

/**
 * A right-click on a photo or album in a grid: it has just been selected (or was already), and
 * this opens the selection's menu at that point (root pixels). Null where there's no menu.
 */
val LocalSelectionMenuAt = staticCompositionLocalOf<((Offset) -> Unit)?> { null }

/**
 * Calls [onSecondaryClick] with the pointer's place (local and in the root, through [coordinates])
 * when a mouse's right button goes down here, and swallows the press: nothing underneath takes it
 * as a tap, and Android never falls back to Back for it.
 */
fun Modifier.onSecondaryClick(
    coordinates: () -> LayoutCoordinates? = { null },
    onSecondaryClick: (local: Offset, root: Offset) -> Unit,
): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                val change = event.changes.firstOrNull() ?: continue
                event.changes.forEach { it.consume() }
                val root = coordinates()?.takeIf { it.isAttached }?.localToRoot(change.position) ?: change.position
                onSecondaryClick(change.position, root)
            } else if (event.buttons.isSecondaryPressed) {
                // The rest of a right-button press (moves, the release) isn't anyone's tap either.
                event.changes.forEach { it.consume() }
            }
        }
    }
}

/**
 * At the root of every screen: right-clicks nothing else took still land on a pointer handler,
 * so Android doesn't turn them into Back.
 */
fun Modifier.swallowSecondaryClicks(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            if (event.buttons.isSecondaryPressed) event.changes.forEach { it.consume() }
        }
    }
}

/**
 * Places a popup (a menu) at [at] in this box's pixels, kept inside it: to the left of the
 * pointer when there's no room on its right, above it when there's none below.
 */
fun Modifier.placedAt(at: Offset, margin: Int = 0): Modifier = layout { measurable, constraints ->
    val p: Placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val w = constraints.maxWidth
    val h = constraints.maxHeight
    layout(w, h) {
        val x0 = at.x.roundToInt()
        val y0 = at.y.roundToInt()
        val x = (if (x0 + p.width + margin > w) x0 - p.width else x0).coerceIn(margin, (w - p.width - margin).coerceAtLeast(margin))
        val y = (if (y0 + p.height + margin > h) y0 - p.height else y0).coerceIn(margin, (h - p.height - margin).coerceAtLeast(margin))
        p.place(IntOffset(x, y))
    }
}

/**
 * [label] in a small tooltip while a mouse rests on [content] (or a finger holds it), for
 * buttons that show only an icon.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@androidx.compose.runtime.Composable
fun HoverTooltip(
    label: String,
    /**
     * Where it goes (align, padding…), on a box around it all: TooltipBox gives its own modifier
     * to an inner box, where a parent's align() never arrives.
     */
    modifier: Modifier = Modifier,
    content: @androidx.compose.runtime.Composable () -> Unit,
) {
    androidx.compose.foundation.layout.Box(modifier, propagateMinConstraints = true) {
        androidx.compose.material3.TooltipBox(
            positionProvider = androidx.compose.material3.TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip = { PlainTooltip { androidx.compose.material3.Text(label) } },
            state = androidx.compose.material3.rememberTooltipState(),
            content = content,
        )
    }
}
