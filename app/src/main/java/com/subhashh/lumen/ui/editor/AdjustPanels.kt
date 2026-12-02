package com.subhashh.lumen.ui.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.subhashh.lumen.R
import com.subhashh.lumen.data.edit.AdjustGroup
import com.subhashh.lumen.data.edit.Adjustment
import com.subhashh.lumen.data.edit.ColorBand
import com.subhashh.lumen.data.edit.CurveChannel
import com.subhashh.lumen.data.edit.CurvePoint
import com.subhashh.lumen.data.edit.MixerChannel
import com.subhashh.lumen.data.edit.MixerKey
import com.subhashh.lumen.data.edit.PhotoEdit
import com.subhashh.lumen.data.edit.ToneCurve
import com.subhashh.lumen.ui.components.pressable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The Adjust tab's groups: the sliders by kind, the Colour Mixer and Curves. */
internal enum class EditorGroup(@StringRes val label: Int, val sliders: AdjustGroup?) {
    Light(R.string.editor_group_light, AdjustGroup.Light),
    Colour(R.string.editor_group_colour, AdjustGroup.Colour),
    Mixer(R.string.editor_group_mixer, null),
    Curves(R.string.editor_group_curves, null),
    Detail(R.string.editor_group_detail, AdjustGroup.Detail),
    Effects(R.string.editor_group_effects, AdjustGroup.Effects),
}

/**
 * The Adjust tab: the group chips, then the group's controls. [onEdit]'s second value: the change
 * is part of a drag (one undo step for the whole drag).
 */
@Composable
internal fun AdjustPanel(
    edit: PhotoEdit,
    group: EditorGroup,
    onGroup: (EditorGroup) -> Unit,
    adjusting: Adjustment,
    onPick: (Adjustment) -> Unit,
    band: ColorBand,
    onBand: (ColorBand) -> Unit,
    mixerChannel: MixerChannel,
    onMixerChannel: (MixerChannel) -> Unit,
    curveChannel: CurveChannel,
    onCurveChannel: (CurveChannel) -> Unit,
    histogram: IntArray?,
    onAuto: (() -> Unit)?,
    onEdit: (PhotoEdit, Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ChipRow {
            for (g in EditorGroup.entries) EditorChip(stringResource(g.label), selected = g == group, onClick = { onGroup(g) })
        }
        val sliders = group.sliders
        when {
            sliders != null -> {
                ChipRow {
                    if (group == EditorGroup.Light && onAuto != null) EditorChip(stringResource(R.string.editor_auto), selected = false, onClick = onAuto)
                    for (adjustment in sliders.adjustments) {
                        val amount = (edit.level(adjustment) * 100).roundToInt()
                        EditorChip(
                            stringResource(adjustmentLabel(adjustment)),
                            selected = adjustment == adjusting,
                            onClick = { onPick(adjustment) },
                            detail = amountText(amount),
                        )
                    }
                }
                EditorSlider(
                    value = edit.level(adjusting),
                    onValueChange = { onEdit(edit.with(adjusting, it), true) },
                    min = adjusting.min,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            group == EditorGroup.Mixer -> {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    for (b in ColorBand.entries) {
                        val label = stringResource(bandLabel(b))
                        Box(
                            Modifier
                                .size(30.dp)
                                .then(if (b == band) Modifier.border(2.dp, Color.White, CircleShape).padding(4.dp) else Modifier.padding(2.dp))
                                .clip(CircleShape)
                                .background(bandColor(b))
                                .pressable({ onBand(b) }, shape = CircleShape)
                                .semantics { contentDescription = label },
                        )
                    }
                }
                ChipRow {
                    for (channel in MixerChannel.entries) {
                        val amount = (edit.level(MixerKey(band, channel)) * 100).roundToInt()
                        EditorChip(stringResource(mixerLabel(channel)), selected = channel == mixerChannel, onClick = { onMixerChannel(channel) }, detail = amountText(amount))
                    }
                }
                val key = MixerKey(band, mixerChannel)
                EditorSlider(
                    value = edit.level(key),
                    onValueChange = { onEdit(edit.with(key, it), true) },
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            group == EditorGroup.Curves -> {
                ChipRow {
                    for (channel in CurveChannel.entries) {
                        EditorChip(stringResource(curveLabel(channel)), selected = channel == curveChannel, onClick = { onCurveChannel(channel) })
                    }
                }
                CurveEditor(
                    points = edit.curve(curveChannel),
                    color = curveColor(curveChannel),
                    histogram = histogram,
                    onChange = { points, continuous -> onEdit(edit.with(curveChannel, points), continuous) },
                    modifier = Modifier.fillMaxWidth().height(CurveHeight).padding(horizontal = 20.dp),
                )
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

private fun amountText(amount: Int): String? = if (amount != 0) (if (amount > 0) "+$amount" else "$amount") else null

/**
 * A point curve over the photo's histogram. Press anywhere and drag: the nearest point moves,
 * or, away from the points, a new one appears on the line under the finger and follows it. A tap
 * adds a point on the line. The ends move only up and down; a middle point dragged off the top or
 * bottom goes away.
 */
@Composable
private fun CurveEditor(
    points: List<CurvePoint>,
    color: Color,
    histogram: IntArray?,
    onChange: (List<CurvePoint>, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(points)
    val currentOnChange by rememberUpdatedState(onChange)
    val lut = remember(points) { ToneCurve.lut(points) }
    val bars = remember(histogram) {
        histogram?.let { h ->
            val max = h.maxOrNull()?.takeIf { it > 0 } ?: 1
            FloatArray(h.size) { sqrt(h[it].toFloat() / max) }
        }
    }
    Canvas(
        modifier.pointerInput(Unit) {
            val reach = 28.dp.toPx()
            val slop = viewConfiguration.touchSlop
            fun toPoint(o: Offset) = CurvePoint((o.x / size.width).coerceIn(0f, 1f), (1f - o.y / size.height).coerceIn(0f, 1f))
            awaitEachGesture {
                val down = awaitFirstDown()
                val start = current
                val nearest = start.indices.minByOrNull { i ->
                    val p = start[i]
                    val dx = p.x * size.width - down.position.x
                    val dy = (1f - p.y) * size.height - down.position.y
                    dx * dx + dy * dy
                }?.takeIf { i ->
                    val p = start[i]
                    abs(p.x * size.width - down.position.x) < reach && abs((1f - p.y) * size.height - down.position.y) < reach
                }
                // A new point on the line under the finger, unless one is already that close.
                val downX = (down.position.x / size.width).coerceIn(0f, 1f)
                val added = if (nearest == null && start.none { abs(it.x - downX) < MinGap * 2 }) {
                    CurvePoint(downX, ToneCurve.read(ToneCurve.lut(start), downX))
                } else {
                    null
                }
                var points = start
                var index = nearest
                var moved = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    if (!moved && (change.position - down.position).getDistance() > slop) {
                        moved = true
                        if (index == null && added != null) {
                            points = (start + added).sortedBy { it.x }
                            index = points.indexOf(added)
                        }
                    }
                    val i = index
                    if (moved && i != null) {
                        change.consume()
                        val end = i == 0 || i == points.lastIndex
                        val p = toPoint(change.position)
                        val removing = !end && (change.position.y < -reach || change.position.y > size.height + reach)
                        val x = if (end) points[i].x else p.x.coerceIn(points[i - 1].x + MinGap, points[i + 1].x - MinGap)
                        val next = points.toMutableList().apply { if (removing) removeAt(i) else set(i, CurvePoint(x, p.y)) }
                        currentOnChange(next, true)
                    }
                }
                if (!moved && added != null) currentOnChange((start + added).sortedBy { it.x }, false)
            }
        },
    ) {
        val w = size.width
        val h = size.height
        drawRoundRect(Color(0xFF111318), cornerRadius = CornerRadius(16.dp.toPx()))
        bars?.let { b ->
            val path = Path().apply {
                moveTo(0f, h)
                for (i in b.indices) lineTo(i / (b.size - 1f) * w, h - b[i] * h * 0.9f)
                lineTo(w, h)
                close()
            }
            drawPath(path, Color.White.copy(alpha = 0.12f))
        }
        val grid = Color.White.copy(alpha = 0.12f)
        for (k in 1..3) {
            drawLine(grid, Offset(w * k / 4f, 0f), Offset(w * k / 4f, h), 1.dp.toPx())
            drawLine(grid, Offset(0f, h * k / 4f), Offset(w, h * k / 4f), 1.dp.toPx())
        }
        drawLine(Color.White.copy(alpha = 0.3f), Offset(0f, h), Offset(w, 0f), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f)))
        val line = Path().apply {
            for (k in lut.indices) {
                val x = k / (lut.size - 1f) * w
                val y = (1f - lut[k]) * h
                if (k == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(line, color, style = Stroke(2.5.dp.toPx()))
        for (p in points) {
            val c = Offset(p.x * w, (1f - p.y) * h)
            drawCircle(Color.Black, 8.dp.toPx(), c)
            drawCircle(color, 6.dp.toPx(), c)
        }
        drawRoundRect(Color.White.copy(alpha = 0.2f), size = Size(w, h), cornerRadius = CornerRadius(16.dp.toPx()), style = Stroke(1.dp.toPx()))
    }
}

@StringRes
internal fun adjustmentLabel(adjustment: Adjustment): Int = when (adjustment) {
    Adjustment.Exposure -> R.string.editor_exposure
    Adjustment.Brilliance -> R.string.editor_brilliance
    Adjustment.Highlights -> R.string.editor_highlights
    Adjustment.Shadows -> R.string.editor_shadows
    Adjustment.Contrast -> R.string.editor_contrast
    Adjustment.Whites -> R.string.editor_whites
    Adjustment.Blacks -> R.string.editor_blacks
    Adjustment.Brightness -> R.string.editor_brightness
    Adjustment.Warmth -> R.string.editor_temperature
    Adjustment.Tint -> R.string.editor_tint
    Adjustment.Vibrance -> R.string.editor_vibrance
    Adjustment.Saturation -> R.string.editor_saturation
    Adjustment.Clarity -> R.string.editor_clarity
    Adjustment.Texture -> R.string.editor_texture
    Adjustment.Sharpen -> R.string.editor_sharpen
    Adjustment.NoiseReduction -> R.string.editor_noise_reduction
    Adjustment.Vignette -> R.string.editor_vignette
    Adjustment.Grain -> R.string.editor_grain
    Adjustment.GrainSize -> R.string.editor_grain_size
}

@StringRes
private fun mixerLabel(channel: MixerChannel): Int = when (channel) {
    MixerChannel.Hue -> R.string.editor_hue
    MixerChannel.Saturation -> R.string.editor_saturation
    MixerChannel.Luminance -> R.string.editor_luminance
}

@StringRes
private fun curveLabel(channel: CurveChannel): Int = when (channel) {
    CurveChannel.Rgb -> R.string.editor_curve_rgb
    CurveChannel.Red -> R.string.editor_band_red
    CurveChannel.Green -> R.string.editor_band_green
    CurveChannel.Blue -> R.string.editor_band_blue
}

@StringRes
private fun bandLabel(band: ColorBand): Int = when (band) {
    ColorBand.Red -> R.string.editor_band_red
    ColorBand.Orange -> R.string.editor_band_orange
    ColorBand.Yellow -> R.string.editor_band_yellow
    ColorBand.Green -> R.string.editor_band_green
    ColorBand.Aqua -> R.string.editor_band_aqua
    ColorBand.Blue -> R.string.editor_band_blue
    ColorBand.Purple -> R.string.editor_band_purple
    ColorBand.Magenta -> R.string.editor_band_magenta
}

private fun bandColor(band: ColorBand): Color = when (band) {
    ColorBand.Red -> Color(0xFFE5484D)
    ColorBand.Orange -> Color(0xFFF2913D)
    ColorBand.Yellow -> Color(0xFFE9C53A)
    ColorBand.Green -> Color(0xFF46A758)
    ColorBand.Aqua -> Color(0xFF3DB9CF)
    ColorBand.Blue -> Color(0xFF3E7BFA)
    ColorBand.Purple -> Color(0xFF8E4EC6)
    ColorBand.Magenta -> Color(0xFFD6409F)
}

private fun curveColor(channel: CurveChannel): Color = when (channel) {
    CurveChannel.Rgb -> Color.White
    CurveChannel.Red -> Color(0xFFFF6B6B)
    CurveChannel.Green -> Color(0xFF5FD38D)
    CurveChannel.Blue -> Color(0xFF6BA6FF)
}

/** Points closer than this (in x) would make a step, not a curve. */
private const val MinGap = 0.02f
internal val CurveHeight = 220.dp
