package com.subhashh.lumen.ui.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.subhashh.lumen.data.edit.EditMask
import com.subhashh.lumen.data.edit.MaskArea
import com.subhashh.lumen.data.edit.gl.Affine
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * The on-photo handles of radial and linear masks. Masks live in the upright photo's fractions;
 * `toScreen` maps those to the screen as the photo is drawn (with its crop, turns and zoom), so
 * the handles sit on the photo whatever its geometry.
 *
 * Radial: drag inside to move it, the right-hand handle to size and turn it, the top one to size
 * it the other way. Linear: drag either end, or the middle line to move both.
 */
internal object MaskHandles {
    enum class Handle { Inside, AxisX, AxisY, From, To, Middle }

    /** A photo [width]×[height]'s sides over its longer side (sizes are fractions of that). */
    fun shape(width: Int, height: Int): FloatArray {
        val longest = max(width, height).toFloat()
        return floatArrayOf(width / longest, height / longest)
    }

    private fun Affine.at(x: Float, y: Float) = Offset(mapX(x.toDouble(), y.toDouble()).toFloat(), mapY(x.toDouble(), y.toDouble()).toFloat())

    /** A radial mask's handles, in photo fractions: centre, end of its own x axis, end of its y axis. */
    private fun radialPoints(a: MaskArea.Radial, shape: FloatArray): Triple<Offset, Offset, Offset> {
        val angle = Math.toRadians(a.angle.toDouble())
        val c = cos(angle).toFloat()
        val s = sin(angle).toFloat()
        return Triple(
            Offset(a.x, a.y),
            Offset(a.x + c * a.width / shape[0], a.y + s * a.width / shape[1]),
            Offset(a.x - s * a.height / shape[0], a.y + c * a.height / shape[1]),
        )
    }

    /** The handle under [at] (screen pixels), within [reach]; null if none. */
    fun grab(area: MaskArea, at: Offset, toScreen: Affine, width: Int, height: Int, reach: Float): Handle? {
        val shape = shape(width, height)
        fun near(p: Offset) = (toScreen.at(p.x, p.y) - at).getDistance() < reach
        return when (area) {
            is MaskArea.Radial -> {
                val (centre, axisX, axisY) = radialPoints(area, shape)
                when {
                    near(axisX) -> Handle.AxisX
                    near(axisY) -> Handle.AxisY
                    near(centre) -> Handle.Inside
                    else -> {
                        // Anywhere inside the ellipse moves it.
                        val p = toScreen.inverted().let { Offset(it.mapX(at.x.toDouble(), at.y.toDouble()).toFloat(), it.mapY(at.x.toDouble(), at.y.toDouble()).toFloat()) }
                        val angle = Math.toRadians(area.angle.toDouble())
                        val dx = (p.x - area.x) * shape[0]
                        val dy = (p.y - area.y) * shape[1]
                        val u = (cos(angle) * dx + sin(angle) * dy) / area.width
                        val v = (-sin(angle) * dx + cos(angle) * dy) / area.height
                        if (u * u + v * v < 1.0) Handle.Inside else null
                    }
                }
            }
            is MaskArea.Linear -> {
                val from = Offset(area.x0, area.y0)
                val to = Offset(area.x1, area.y1)
                when {
                    near(from) -> Handle.From
                    near(to) -> Handle.To
                    else -> {
                        // Near the middle line (across the photo, halfway between the ends).
                        val a = toScreen.at(from.x, from.y)
                        val b = toScreen.at(to.x, to.y)
                        val dir = (b - a).let { it / max(it.getDistance(), 1e-3f) }
                        val mid = (a + b) / 2f
                        if (abs((at - mid).x * dir.x + (at - mid).y * dir.y) < reach) Handle.Middle else null
                    }
                }
            }
            else -> null
        }
    }

    /** [area] after [handle] moved from [previous] to [at] (screen pixels). */
    fun drag(area: MaskArea, handle: Handle, at: Offset, previous: Offset, toPhoto: Affine, width: Int, height: Int): MaskArea {
        val shape = shape(width, height)
        val p = toPhoto.at(at.x, at.y)
        val delta = p - toPhoto.at(previous.x, previous.y)
        fun clamp(o: Offset) = Offset(o.x.coerceIn(0f, 1f), o.y.coerceIn(0f, 1f))
        return when (area) {
            is MaskArea.Radial -> when (handle) {
                Handle.Inside -> clamp(Offset(area.x, area.y) + delta).let { area.copy(x = it.x, y = it.y) }
                Handle.AxisX -> {
                    val vx = (p.x - area.x) * shape[0]
                    val vy = (p.y - area.y) * shape[1]
                    area.copy(
                        width = hypot(vx, vy).coerceIn(EditMask.MinSize, 2f),
                        angle = Math.toDegrees(atan2(vy, vx).toDouble()).toFloat(),
                    )
                }
                Handle.AxisY -> {
                    val angle = Math.toRadians(area.angle.toDouble())
                    val vx = (p.x - area.x) * shape[0]
                    val vy = (p.y - area.y) * shape[1]
                    area.copy(height = abs(-sin(angle).toFloat() * vx + cos(angle).toFloat() * vy).coerceIn(EditMask.MinSize, 2f))
                }
                else -> area
            }
            is MaskArea.Linear -> when (handle) {
                Handle.From -> clamp(p).let { area.copy(x0 = it.x, y0 = it.y) }
                Handle.To -> clamp(p).let { area.copy(x1 = it.x, y1 = it.y) }
                Handle.Middle -> area.copy(x0 = area.x0 + delta.x, y0 = area.y0 + delta.y, x1 = area.x1 + delta.x, y1 = area.y1 + delta.y)
                else -> area
            }
            else -> area
        }
    }

    /** [area]'s outline and handles (clip to the photo first). */
    fun DrawScope.drawHandles(area: MaskArea, toScreen: Affine, width: Int, height: Int) {
        val line = 1.5.dp.toPx()
        val shadow = Color.Black.copy(alpha = 0.45f)
        fun handle(at: Offset, big: Boolean = false) {
            val radius = (if (big) 8.dp else 6.dp).toPx()
            drawCircle(shadow, radius + line, at)
            drawCircle(Color.White, radius, at)
        }
        fun stroke(path: Path, dashed: Boolean = false) {
            val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())) else null
            drawPath(path, shadow, style = Stroke(line * 2.5f, pathEffect = effect))
            drawPath(path, Color.White, style = Stroke(line, pathEffect = effect))
        }
        when (area) {
            is MaskArea.Radial -> {
                val shape = shape(width, height)
                val angle = Math.toRadians(area.angle.toDouble())
                fun ellipse(scale: Float) = Path().apply {
                    for (k in 0..72) {
                        val t = 2 * Math.PI * k / 72
                        val u = cos(t) * area.width * scale
                        val v = sin(t) * area.height * scale
                        val x = area.x + ((cos(angle) * u - sin(angle) * v) / shape[0]).toFloat()
                        val y = area.y + ((sin(angle) * u + cos(angle) * v) / shape[1]).toFloat()
                        val o = toScreen.at(x, y)
                        if (k == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
                    }
                }
                stroke(ellipse(1f))
                // Where the fade starts.
                if (area.feather > 0.02f) stroke(ellipse(1f - area.feather), dashed = true)
                val (centre, axisX, axisY) = radialPoints(area, shape)
                handle(toScreen.at(centre.x, centre.y), big = true)
                handle(toScreen.at(axisX.x, axisX.y))
                handle(toScreen.at(axisY.x, axisY.y))
            }
            is MaskArea.Linear -> {
                val a = toScreen.at(area.x0, area.y0)
                val b = toScreen.at(area.x1, area.y1)
                val dir = (b - a).let { it / max(it.getDistance(), 1e-3f) }
                val across = Offset(-dir.y, dir.x) * (size.width + size.height)
                fun across(at: Offset, dashed: Boolean) = stroke(Path().apply { moveTo((at - across).x, (at - across).y); lineTo((at + across).x, (at + across).y) }, dashed)
                across(a, dashed = false)
                across((a + b) / 2f, dashed = true)
                across(b, dashed = false)
                handle(a, big = true)
                handle(b)
            }
            else -> Unit
        }
    }
}
