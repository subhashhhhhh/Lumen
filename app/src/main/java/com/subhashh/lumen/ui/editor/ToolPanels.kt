package com.subhashh.lumen.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.subhashh.lumen.R
import com.subhashh.lumen.data.edit.Adjustment
import com.subhashh.lumen.data.edit.ColorBand
import com.subhashh.lumen.data.edit.CurveChannel
import com.subhashh.lumen.data.edit.MixerChannel
import com.subhashh.lumen.data.edit.MixerKey
import com.subhashh.lumen.ui.components.glass
import com.subhashh.lumen.ui.components.pressable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Shows the original while the finger is down on this (the compare buttons). */
internal fun Modifier.holdToCompare(onCompare: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown()
        onCompare(true)
        waitForUpOrCancellation()
        onCompare(false)
    }
}

/** A slider's value as the sliders show it: whole hundredths, signed unless the slider only goes up from 0 (Strength). */
internal fun shownValue(value: Float, signed: Boolean = true): String {
    val amount = (value * 100).roundToInt()
    return if (amount > 0 && signed) "+$amount" else "$amount"
}

/** The mask open under Masks, if any. */
internal fun EditorUi.openMask(): com.subhashh.lumen.data.edit.EditMask? =
    if (tool == EditorTool.Masks) mask?.let { edit.masks.getOrNull(it) } else null

/** A slider's value: the open mask's under Masks, else the whole photo's. */
internal fun EditorUi.level(adjustment: Adjustment): Float = openMask()?.level(adjustment) ?: edit.level(adjustment)

/** Sets a slider (see [level]); [continuous]: part of a drag. */
internal fun EditorUi.setLevel(adjustment: Adjustment, value: Float, continuous: Boolean = true) {
    val open = openMask()
    val index = mask
    if (open != null && index != null) {
        change(edit.copy(masks = edit.masks.toMutableList().also { it[index] = open.with(adjustment, value) }), continuous)
    } else {
        change(edit.with(adjustment, value), continuous)
    }
}

/** The open radial mask's feather, while it's pointed at. */
private fun EditorUi.feather(): com.subhashh.lumen.data.edit.MaskArea.Radial? =
    if (feathering) openMask()?.area as? com.subhashh.lumen.data.edit.MaskArea.Radial else null

/** The value now pointed at: a slider's, the mixer's for the open band and channel, or a mask's feather. */
internal fun EditorUi.currentValue(): Float = feather()?.feather ?: if (mixing) edit.level(MixerKey(band, mixerChannel)) else level(adjusting)

/** Changes the value now pointed at (see [currentValue]). */
internal fun EditorUi.setCurrent(value: Float) {
    val radial = feather()
    val index = mask
    val open = openMask()
    when {
        radial != null && index != null && open != null ->
            change(edit.copy(masks = edit.masks.toMutableList().also { it[index] = open.copy(area = radial.copy(feather = value.coerceIn(0f, 1f))) }), true)
        mixing -> change(edit.with(MixerKey(band, mixerChannel), value), true)
        else -> setLevel(adjusting, value)
    }
}

// --- Liquid Glass, phone ---------------------------------------------------------------------

/** One round dial: an adjustment (or Auto, or the mixer) with its amount drawn as an arc round it. */
internal class Dial(val icon: ImageVector, val label: String, val value: Float?, val selected: Boolean, val onClick: () -> Unit)

/**
 * The phone's row of round dials, the chosen one larger and lit, scrolled to the middle; each
 * moved one shows its amount as an arc (clockwise for more, anticlockwise for less).
 */
@Composable
internal fun DialRow(dials: List<Dial>, backdrop: Backdrop, modifier: Modifier = Modifier) {
    val state = rememberLazyListState()
    val selected = dials.indexOfFirst { it.selected }
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val side = (maxWidth - DialSelected) / 2
        LaunchedEffect(selected) {
            if (selected >= 0) state.animateScrollToItem(selected)
        }
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = side),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(DialSelected + 4.dp),
        ) {
            itemsIndexed(dials) { _, dial ->
                val size = if (dial.selected) DialSelected else DialSize
                val accent = EditorAccent
                Box(
                    Modifier
                        .size(size)
                        .pressable(dial.onClick, shape = CircleShape)
                        .then(
                            if (dial.selected) Modifier.clip(CircleShape).background(accent.copy(alpha = 0.18f))
                            else Modifier.glass(backdrop, CircleShape),
                        )
                        .semantics { contentDescription = dial.label + (dial.value?.let { ", " + shownValue(it) } ?: "") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(dial.icon, null, tint = if (dial.selected) accent else Color.White.copy(alpha = 0.85f), modifier = Modifier.size(24.dp))
                    val value = dial.value
                    Canvas(Modifier.size(size)) {
                        val stroke = with(density) { (if (dial.selected) 2.5.dp else 2.dp).toPx() }
                        val inset = stroke / 2 + 1f
                        val arcSize = Size(this.size.width - 2 * inset, this.size.height - 2 * inset)
                        if (dial.selected) {
                            drawArc(accent.copy(alpha = 0.35f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                        }
                        if (value != null && value != 0f) {
                            drawArc(
                                if (dial.selected) accent else Color.White, -90f, 360f * value, false,
                                Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                            )
                        }
                    }
                }
            }
        }
    }
}

private val DialSize = 48.dp
private val DialSelected = 56.dp

/**
 * The phone's ruler: ticks across the slider's whole range, slid under a fixed line in the
 * middle. Drag it sideways to change [value]; ticks between "unchanged" and the value are lit,
 * and a dot under the ruler marks "unchanged".
 */
@Composable
internal fun Ruler(value: Float, min: Float, max: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, zero: Float = 0f) {
    val current by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onChange)
    val accent = EditorAccent
    Canvas(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(min, max) {
                var value = 0f
                detectHorizontalDragGestures(onDragStart = { value = current }) { change, dx ->
                    change.consume()
                    val perUnit = size.width * RulerSpan / (max - min)
                    value = (value - dx / perUnit).coerceIn(min, max)
                    // A little stickiness at "unchanged", so it's easy to land on.
                    currentOnChange(if (abs(value - zero) < (max - min) * 0.01f) zero else value)
                }
            },
    ) {
        val centre = size.width / 2f
        val perUnit = size.width * RulerSpan / (max - min)
        val steps = 40
        val y = size.height * 0.45f
        for (i in 0..steps) {
            val t = min + (max - min) * i / steps
            val x = centre + (t - value) * perUnit
            if (x < 0f || x > size.width) continue
            val long = i % 5 == 0
            val lit = (t > minOf(zero, value) - 1e-4f && t < maxOf(zero, value) + 1e-4f) && value != zero
            val h = (if (long) 16.dp else 8.dp).toPx()
            drawLine(
                if (lit) accent else Color.White.copy(alpha = 0.45f),
                Offset(x, y - h / 2), Offset(x, y + h / 2), 1.5.dp.toPx(), StrokeCap.Round,
            )
        }
        drawLine(Color.White, Offset(centre, y - 15.dp.toPx()), Offset(centre, y + 15.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round)
        val zeroX = centre + (zero - value) * perUnit
        if (zeroX in 0f..size.width) drawCircle(Color.White.copy(alpha = 0.7f), 2.dp.toPx(), Offset(zeroX, size.height - 3.dp.toPx()))
    }
}

/** How much of the ruler's width the slider's whole range spans. */
private const val RulerSpan = 0.9f

// --- Shared ----------------------------------------------------------------------------------

/** The Colour Mixer's bands as colour circles, the open one ringed. */
@Composable
internal fun SwatchRow(band: ColorBand, onBand: (ColorBand) -> Unit, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        for (b in ColorBand.entries) {
            val label = stringResource(bandLabel(b))
            val ring = if (b == band) Modifier.border(2.dp, Color.White, CircleShape).padding(4.dp) else Modifier.padding(2.dp)
            Box(
                Modifier
                    .size(size)
                    .then(ring)
                    .clip(CircleShape)
                    .background(bandColor(b))
                    .pressable({ onBand(b) }, shape = CircleShape)
                    .semantics { contentDescription = label },
            )
        }
    }
}

/** Material's connected button group: the chosen one filled, with a check. */
@Composable
internal fun <T> SegmentedRow(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { i, option ->
            val chosen = option == selected
            val shape = RoundedCornerShape(
                topStart = if (i == 0) 20.dp else 8.dp, bottomStart = if (i == 0) 20.dp else 8.dp,
                topEnd = if (i == options.lastIndex) 20.dp else 8.dp, bottomEnd = if (i == options.lastIndex) 20.dp else 8.dp,
            )
            Row(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(shape)
                    .background(if (chosen) scheme.primary else scheme.surfaceContainerHighest)
                    .pressable({ onSelect(option) }, shape = shape),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (chosen) {
                    Icon(EditorIcons.Check, null, tint = scheme.onPrimary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(label(option), color = if (chosen) scheme.onPrimary else scheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** A slider with its name and amount above it (the wide layouts' lists). */
@Composable
internal fun LabeledSlider(label: String, value: Float, min: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, lit: Boolean = false) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            val color = if (lit) EditorAccent else Color.White
            Text(label, color = color, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(shownValue(value, signed = min < 0f), color = if (lit) EditorAccent else Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
        }
        EditorSlider(value = value, onValueChange = onChange, min = min)
    }
}

/** The photo's brightness histogram, as a soft filled shape. */
@Composable
internal fun Histogram(histogram: IntArray?, modifier: Modifier = Modifier) {
    val bars = remember(histogram) {
        histogram?.let { h ->
            val max = h.maxOrNull()?.takeIf { it > 0 } ?: 1
            FloatArray(h.size) { sqrt(h[it].toFloat() / max) }
        }
    }
    Canvas(modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.35f))) {
        val b = bars ?: return@Canvas
        val path = Path().apply {
            moveTo(0f, size.height)
            for (i in b.indices) lineTo(i / (b.size - 1f) * size.width, size.height - b[i] * size.height * 0.9f)
            lineTo(size.width, size.height)
            close()
        }
        drawPath(path, Color.White.copy(alpha = 0.35f))
    }
}

/** The dials for a sliders [EditorUi.tool], with Auto first for Light and the mixer last for Colour. */
@Composable
internal fun EditorUi.dials(): List<Dial> = buildList {
    val auto = onAuto
    if (tool == EditorTool.Light && auto != null) add(Dial(EditorIcons.Auto, stringResource(R.string.editor_auto), null, false, auto))
    for (adjustment in tool.adjustments) {
        add(
            Dial(
                EditorIcons.of(adjustment), stringResource(adjustmentLabel(adjustment)), level(adjustment),
                selected = !mixing && !feathering && adjustment == adjusting, onClick = { onAdjusting(adjustment) },
            ),
        )
    }
    if (tool == EditorTool.Colour) add(Dial(EditorIcons.Mixer, stringResource(R.string.editor_group_mixer), null, mixing, onMixing))
    (openMask()?.area as? com.subhashh.lumen.data.edit.MaskArea.Radial)?.let { radial ->
        add(Dial(EditorIcons.Feather, stringResource(R.string.editor_mask_feather), radial.feather, feathering, onFeathering))
    }
}

/** What the phone shows over the ruler: the slider's name in capitals and its amount. */
@Composable
internal fun EditorUi.currentName(): String = when {
    feather() != null -> stringResource(R.string.editor_mask_feather)
    mixing -> stringResource(bandLabel(band)) + " · " + stringResource(mixerLabel(mixerChannel))
    else -> stringResource(adjustmentLabel(adjusting))
}

/** The slider's lowest value for what's pointed at. */
internal fun EditorUi.currentMin(): Float = if (feather() != null) 0f else if (mixing) -1f else adjusting.min
