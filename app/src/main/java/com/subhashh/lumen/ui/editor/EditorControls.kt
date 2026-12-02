package com.subhashh.lumen.ui.editor

import com.subhashh.lumen.ui.icons.LumenIcons
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.material3.MaterialTheme
import com.subhashh.lumen.ui.components.Spinner
import com.subhashh.lumen.ui.theme.Lumen
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subhashh.lumen.R
import com.subhashh.lumen.ui.components.pressable
import com.subhashh.lumen.ui.components.glass
import kotlin.math.abs

/**
 * The Liquid Glass editor's backdrop, while one of its glass layouts is on screen: the shared
 * chips and round buttons then draw as glass. Null in Material and in the video editor.
 */
internal val LocalEditorBackdrop = androidx.compose.runtime.staticCompositionLocalOf<com.kyant.backdrop.Backdrop?> { null }

/** The editors' accent: the same blue as the rest of Lumen, in its dark-theme shade (they're always dark). */
internal val EditorAccent: Color
    @Composable @ReadOnlyComposable get() = if (Lumen.material) MaterialTheme.colorScheme.primary else Color(0xFF0A84FF)

/** What the editors' round buttons and chips sit on. */
internal val EditorPanel: Color
    @Composable @ReadOnlyComposable get() = if (Lumen.material) MaterialTheme.colorScheme.surfaceContainerHigh else Color(0xE61C1C1E)

/** A chosen chip's or lit button's fill, and what's drawn on it: white and black, or Material's primary pair. */
private val EditorChosen: Color
    @Composable @ReadOnlyComposable get() = if (Lumen.material) MaterialTheme.colorScheme.primary else Color.White
private val EditorOnChosen: Color
    @Composable @ReadOnlyComposable get() = if (Lumen.material) MaterialTheme.colorScheme.onPrimary else Color.Black

/** Cancel on the left, Save on the right, and Reset between them once something has changed. */
@Composable
internal fun EditorTopBar(
    changed: Boolean,
    onCancel: () -> Unit,
    onReset: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    /** The middle button's word: Reset, or Revert for a photo with a kept original. */
    resetLabel: String = stringResource(R.string.editor_reset),
    showReset: Boolean = changed,
    /** Undo and redo, shown before Save when given. */
    onUndo: (() -> Unit)? = null,
    onRedo: (() -> Unit)? = null,
    canUndo: Boolean = false,
    canRedo: Boolean = false,
) {
    if (Lumen.material) {
        // Material: close, title, then Reset, undo and redo, and a filled Save, as the photo editor's bar.
        val scheme = MaterialTheme.colorScheme
        Row(
            modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(start = 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MaterialIconButton(EditorIcons.Close, stringResource(R.string.common_cancel), true, onCancel)
            Text(stringResource(R.string.editor_edit), color = scheme.onSurface, fontSize = 22.sp, modifier = Modifier.weight(1f).padding(start = 4.dp))
            if (showReset) androidx.compose.material3.TextButton(onClick = onReset) { Text(resetLabel) }
            if (onUndo != null) MaterialIconButton(EditorIcons.Undo, stringResource(R.string.editor_undo), canUndo, onUndo)
            if (onRedo != null) MaterialIconButton(EditorIcons.Redo, stringResource(R.string.editor_redo), canRedo, onRedo)
            androidx.compose.material3.Button(onClick = onSave, enabled = changed, modifier = Modifier.padding(start = 8.dp)) {
                Text(stringResource(R.string.common_save), fontWeight = FontWeight.SemiBold)
            }
        }
        return
    }
    Box(modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 8.dp)) {
        EditorTextButton(stringResource(R.string.common_cancel), Color.White, onCancel, Modifier.align(Alignment.CenterStart))
        if (showReset) {
            EditorTextButton(resetLabel, Color.White.copy(alpha = 0.7f), onReset, Modifier.align(Alignment.Center))
        }
        Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
            if (onUndo != null) EditorHistoryButton(stringResource(R.string.editor_undo), canUndo, onUndo, mirrored = false)
            if (onRedo != null) EditorHistoryButton(stringResource(R.string.editor_redo), canRedo, onRedo, mirrored = true)
            EditorTextButton(
                stringResource(R.string.common_save),
                if (changed) EditorAccent else Color.White.copy(alpha = 0.3f),
                onSave,
                enabled = changed,
                bold = true,
            )
        }
    }
}

/** Undo (or, [mirrored], redo): the undo arrow, dim while there's nothing to step to. */
@Composable
private fun EditorHistoryButton(label: String, enabled: Boolean, onClick: () -> Unit, mirrored: Boolean) {
    Box(
        Modifier
            .size(44.dp)
            .pressable(onClick, enabled = enabled, shape = CircleShape)
            .semantics { role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            LumenIcons.Restore,
            label,
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.3f),
            modifier = Modifier.size(22.dp).graphicsLayer { if (mirrored) scaleX = -1f },
        )
    }
}

@Composable
internal fun EditorTextButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    bold: Boolean = false,
) {
    Text(
        label,
        color = color,
        fontSize = 17.sp,
        fontWeight = if (bold) Lumen.type.emphasis else FontWeight.Normal,
        modifier = modifier.pressable(onClick, enabled = enabled, pressedScale = 0.94f).padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

/** A round icon button on the dark panel colour; [active] lights it up. */
@Composable
internal fun EditorIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) {
    val backdrop = LocalEditorBackdrop.current
    Box(
        modifier
            .size(if (Lumen.material) 48.dp else 44.dp)
            .pressable(onClick, shape = CircleShape)
            .then(
                if (backdrop != null && !active && !Lumen.material) Modifier.glass(backdrop, CircleShape)
                else Modifier.clip(CircleShape).background(if (active) EditorChosen else EditorPanel),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = if (active) EditorOnChosen else Color.White, modifier = Modifier.size(22.dp))
    }
}

/** A word in a pill: a crop shape, an adjustment. The chosen one is white. */
@Composable
internal fun EditorChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    /** Drawn before the word, in the word's colour. */
    icon: ImageVector? = null,
    /** A dot of this colour before the word (a curve's channel, a fill colour). */
    swatch: Color? = null,
) {
    val backdrop = LocalEditorBackdrop.current
    Row(
        modifier
            .pressable(onClick, pressedScale = 0.94f, shape = RoundedCornerShape(50))
            .then(
                if (backdrop != null && !selected && !Lumen.material) Modifier.glass(backdrop, RoundedCornerShape(50))
                else Modifier.clip(RoundedCornerShape(50)).background(if (selected) EditorChosen else EditorPanel),
            )
            .padding(horizontal = if (Lumen.material) 16.dp else 14.dp, vertical = if (Lumen.material) 10.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = if (selected) EditorOnChosen else Color.White, modifier = Modifier.size(18.dp))
        if (swatch != null) {
            Box(
                Modifier
                    .size(14.dp)
                    .background(swatch, CircleShape)
                    .border(1.dp, (if (selected) EditorOnChosen else Color.White).copy(alpha = 0.5f), CircleShape),
            )
        }
        Text(label, color = if (selected) EditorOnChosen else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (detail != null) {
            Text(detail, color = if (selected) EditorOnChosen.copy(alpha = 0.55f) else EditorAccent, fontSize = 14.sp)
        }
    }
}

/**
 * A bigger choice than a chip: an icon (or [content]) on a rounded square, its word under it. For
 * the panels whose choices are things to add or cover (Masks, Redact, Text).
 */
@Composable
internal fun EditorTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    content: (@Composable (Color) -> Unit)? = null,
) {
    val backdrop = LocalEditorBackdrop.current
    val shape = RoundedCornerShape(if (Lumen.material) 20.dp else 16.dp)
    val ink = if (selected) EditorOnChosen else Color.White
    Column(
        Modifier.widthIn(min = 72.dp).pressable(onClick, pressedScale = 0.94f, shape = shape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(56.dp)
                .then(
                    if (backdrop != null && !selected && !Lumen.material) Modifier.glass(backdrop, shape)
                    else Modifier.clip(shape).background(if (selected) EditorChosen else EditorPanel),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (content != null) content(ink) else if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(26.dp))
        }
        Text(label, color = Color.White.copy(alpha = if (selected) 1f else 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

/** The tabs along the bottom: an icon over a word, the chosen one in the accent colour. */
@Composable
internal fun <T> EditorTabs(
    tabs: List<T>,
    selected: T,
    icon: (T) -> ImageVector,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        val material = Lumen.material
        for (tab in tabs) {
            val chosen = tab == selected
            if (material) {
                // A navigation bar item: the chosen tab's icon sits on a tonal pill.
                val scheme = MaterialTheme.colorScheme
                val pill by animateColorAsState(if (chosen) scheme.secondaryContainer else scheme.secondaryContainer.copy(alpha = 0f), label = "editorTabPill")
                Column(
                    Modifier.pressable({ onSelect(tab) }).padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(Modifier.size(width = 64.dp, height = 32.dp).clip(CircleShape).background(pill), contentAlignment = Alignment.Center) {
                        Icon(icon(tab), null, tint = if (chosen) scheme.onSecondaryContainer else scheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                    }
                    Text(label(tab), color = if (chosen) scheme.onSurface else scheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                continue
            }
            val tint = if (chosen) EditorAccent else Color.White.copy(alpha = 0.7f)
            Column(
                Modifier.pressable({ onSelect(tab) }, pressedScale = 0.92f).padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(icon(tab), null, tint = tint, modifier = Modifier.size(24.dp))
                Text(label(tab), color = tint, fontSize = 11.sp)
            }
        }
    }
}

/**
 * A slider from [min] to [max] with its resting point at [zero]: the track lights up between the
 * resting point and the thumb, so it reads as "this much more" or "this much less". Near the
 * resting point the thumb snaps to it.
 */
@Composable
internal fun EditorSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    min: Float = -1f,
    max: Float = 1f,
    zero: Float = 0f,
) {
    val current by rememberUpdatedState(onValueChange)
    val shown by rememberUpdatedState(value)
    val material = Lumen.material
    val scheme = MaterialTheme.colorScheme
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    // A mouse wheel or the arrow keys (once clicked) move it by one, as the amount is shown
    // (Shift: by ten).
    fun nudge(units: Float) {
        current((shown + units * SliderUnit).coerceIn(min, max))
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(if (material) 44.dp else 40.dp)
            // Material's track has a gap cut out around the handle: that needs its own layer.
            .then(if (material) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else Modifier)
            .focusRequester(focus)
            .onKeyEvent { event ->
                if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
                val by = if (event.isShiftPressed) 10f else 1f
                when (event.key) {
                    Key.DirectionRight, Key.DirectionUp -> { nudge(by); true }
                    Key.DirectionLeft, Key.DirectionDown -> { nudge(-by); true }
                    else -> false
                }
            }
            .focusable()
            .pointerInput(min, max) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != androidx.compose.ui.input.pointer.PointerEventType.Scroll) continue
                        val change = event.changes.firstOrNull() ?: continue
                        val delta = change.scrollDelta
                        // Up or right is more.
                        val units = delta.x - delta.y
                        if (units != 0f) nudge(units)
                        change.consume()
                    }
                }
            }
            .pointerInput(min, max, zero) {
                val inset = ThumbRadius.toPx()
                fun set(x: Float) {
                    val fraction = ((x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                    val raw = min + fraction * (max - min)
                    current(if (abs(raw - zero) < (max - min) * 0.02f) zero else raw)
                }
                var lastUp = 0L
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (down.type == androidx.compose.ui.input.pointer.PointerType.Mouse) runCatching { focus.requestFocus() }
                    // A double click or double tap puts it back.
                    if (down.uptimeMillis - lastUp < android.view.ViewConfiguration.getDoubleTapTimeout()) {
                        current(zero)
                        lastUp = 0L
                        waitForUpOrCancellation()
                        return@awaitEachGesture
                    }
                    set(down.position.x)
                    var moved = false
                    drag(down.id) { change ->
                        moved = true
                        set(change.position.x)
                        change.consume()
                    }
                    lastUp = if (moved) 0L else android.os.SystemClock.uptimeMillis()
                }
            },
    ) {
        val inset = ThumbRadius.toPx()
        val y = size.height / 2f
        fun x(v: Float) = inset + (v - min) / (max - min) * (size.width - 2 * inset)
        if (material) {
            // Material's slider: a thick track, lit between "unchanged" and the handle, and a
            // tall bar for a handle with a little clear space either side of it.
            val track = 16.dp.toPx()
            val gap = 6.dp.toPx()
            val handle = x(value)
            val from = minOf(x(zero), handle)
            val to = maxOf(x(zero), handle)
            // Clipped to the track's own rounded outline, so both colours end in its round caps.
            val outline = Path().apply {
                addRoundRect(RoundRect(Rect(inset, y - track / 2, size.width - inset, y + track / 2), CornerRadius(track / 2)))
            }
            clipPath(outline) {
                drawLine(scheme.secondaryContainer, Offset(inset, y), Offset(size.width - inset, y), track, StrokeCap.Butt)
                if (to - from > 1f) drawLine(scheme.primary, Offset(from, y), Offset(to, y), track, StrokeCap.Butt)
                // The clear space around the handle.
                drawLine(Color.Black, Offset(handle - gap, y), Offset(handle + gap, y), track + 2f, StrokeCap.Butt, blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
            }
            drawLine(scheme.primary, Offset(handle, y - 18.dp.toPx()), Offset(handle, y + 18.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
            return@Canvas
        }
        drawLine(Color.White.copy(alpha = 0.25f), Offset(inset, y), Offset(size.width - inset, y), 3.dp.toPx(), StrokeCap.Round)
        drawLine(Color.White, Offset(x(zero), y), Offset(x(value), y), 3.dp.toPx(), StrokeCap.Round)
        // A tick where "unchanged" is, when that isn't an end of the track.
        if (zero > min && zero < max) {
            drawLine(Color.White.copy(alpha = 0.6f), Offset(x(zero), y - 6.dp.toPx()), Offset(x(zero), y + 6.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        }
        drawCircle(Color.White, inset, Offset(x(value), y))
    }
}

private val ThumbRadius = 11.dp

/** One step of a slider, as its amount is shown (-100 to 100). */
private const val SliderUnit = 0.01f

/** One row of a [EditorChoices] sheet. */
internal class EditorChoice(val label: String, val color: Color = Color.White, val onClick: () -> Unit) {
    /** Throws something away (drawn in red). */
    val destructive: Boolean get() = color == Color(0xFFFF453A)
    /** Cancel, Not Now: drawn dim. */
    val dismissive: Boolean get() = color.alpha < 1f
}

/**
 * A short list of big buttons rising from the bottom over a dimmed editor: how to save, or whether
 * to throw the changes away. Tapping outside is [onDismiss].
 */
@Composable
internal fun EditorChoices(choices: List<EditorChoice>?, onDismiss: () -> Unit) {
    // Kept while it slides away, after [choices] has already gone back to null.
    val shown = remember { arrayOfNulls<List<EditorChoice>>(1) }
    if (choices != null) shown[0] = choices
    AnimatedVisibility(visible = choices != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    // Wide windows: a small dialog in the middle; phones: buttons rising from the bottom.
    val wide = com.subhashh.lumen.ui.components.isWideWindow()
    AnimatedVisibility(
        visible = choices != null,
        enter = if (wide) androidx.compose.animation.scaleIn(tween(200), initialScale = 0.92f) + fadeIn(tween(160)) else slideInVertically(tween(220)) { it } + fadeIn(tween(160)),
        exit = if (wide) androidx.compose.animation.scaleOut(tween(160), targetScale = 0.95f) + fadeOut(tween(140)) else slideOutVertically(tween(180)) { it } + fadeOut(tween(160)),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = if (wide) Alignment.Center else Alignment.BottomCenter) {
            Column(
                if (Lumen.material && !wide) {
                    // Material: a bottom sheet, its top corners rounded, over the navigation bar.
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .navigationBarsPadding()
                        .padding(start = 24.dp, end = 24.dp, bottom = 16.dp)
                } else if (wide) {
                    Modifier
                        .width(360.dp)
                        .clip(RoundedCornerShape(if (Lumen.material) 28.dp else 22.dp))
                        .background(if (Lumen.material) MaterialTheme.colorScheme.surfaceContainer else Color(0xFF1C1C1E))
                        .padding(12.dp)
                } else {
                    Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth()
                },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (Lumen.material) {
                    MaterialChoices(shown[0].orEmpty(), wide)
                    return@Column
                }
                for (choice in shown[0].orEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .pressable(choice.onClick, pressedScale = 0.97f, shape = if (Lumen.material) CircleShape else RoundedCornerShape(14.dp))
                            .clip(if (Lumen.material) CircleShape else RoundedCornerShape(14.dp))
                            .background(if (Lumen.material) MaterialTheme.colorScheme.surfaceContainerHigh else Color(0xFF2C2C2E)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(choice.label, color = choice.color, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/**
 * The choices as Material buttons: a drag handle (phones), then the main choice filled, others
 * tonal, a destructive one in the error colours, and Cancel or Not Now as a text button.
 */
@Composable
private fun MaterialChoices(choices: List<EditorChoice>, wide: Boolean) {
    val scheme = MaterialTheme.colorScheme
    if (!wide) {
        Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 32.dp, height = 4.dp).clip(CircleShape).background(scheme.onSurfaceVariant.copy(alpha = 0.4f)))
        }
    }
    val main = choices.firstOrNull { !it.dismissive && !it.destructive }
    for (choice in choices) {
        val modifier = Modifier.fillMaxWidth().height(56.dp)
        val label: @Composable () -> Unit = { Text(choice.label, fontSize = 16.sp, fontWeight = FontWeight.Medium) }
        when {
            choice.destructive -> androidx.compose.material3.Button(
                onClick = choice.onClick, modifier = modifier,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = scheme.errorContainer, contentColor = scheme.onErrorContainer),
            ) { label() }
            choice.dismissive -> androidx.compose.material3.TextButton(onClick = choice.onClick, modifier = modifier) { label() }
            choice === main -> androidx.compose.material3.Button(onClick = choice.onClick, modifier = modifier) { label() }
            else -> androidx.compose.material3.FilledTonalButton(onClick = choice.onClick, modifier = modifier) { label() }
        }
    }
}

/** Covers the editor while it saves; [progress] (0 to 1) when the wait can be measured. */
@Composable
internal fun EditorBusy(label: String, progress: Float? = null, onCancel: (() -> Unit)? = null) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            // Swallows taps: nothing underneath may change while the file is written.
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val ink = if (Lumen.material) MaterialTheme.colorScheme.primary else Color.White
            if (progress != null) {
                com.subhashh.lumen.ui.components.ProgressRing(progress = { progress }, color = ink, trackColor = ink.copy(alpha = 0.2f))
            } else {
                Spinner(color = ink)
            }
            Text(label, color = Color.White, fontSize = 15.sp)
            if (onCancel != null) {
                if (Lumen.material) androidx.compose.material3.TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) }
                else EditorTextButton(stringResource(R.string.common_cancel), EditorAccent, onCancel)
            }
        }
    }
}
