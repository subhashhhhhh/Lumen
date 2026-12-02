package com.subhashh.lumen.data.edit

import android.graphics.Bitmap
import com.subhashh.lumen.data.edit.gl.Affine
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A part of the photo covered for sharing: a face, a line of text or an area drawn by hand.
 *
 * Its place is a parallelogram in the upright photo's fractions (0–1, before crop): corner [x0],[y0],
 * then the corners along its top ([x1],[y1]) and down its left side ([x2],[y2]), so a slanted line
 * of text is covered along its slant. [oval] fills the ellipse inside it instead (faces).
 *
 * Text is always covered by a solid box ([fill] is forced to [Fill.Solid]): blurred or pixelated
 * text can be read back with public tools. Faces may be pixelated or blurred, strongly.
 */
data class Redaction(
    val target: Target,
    val x0: Float, val y0: Float,
    val x1: Float, val y1: Float,
    val x2: Float, val y2: Float,
    val oval: Boolean = false,
    val fill: Fill = Fill.Solid,
    /** The solid box's colour (ARGB); opaque always. */
    val color: Int = Black,
) {
    enum class Target { Face, Text, Area }
    enum class Fill { Solid, Pixelate, Blur }

    /** The fill actually used: text is never anything but solid. */
    val safeFill: Fill get() = if (target == Target.Text) Fill.Solid else fill

    fun encode(): String = listOf(
        target.name,
        listOf(x0, y0, x1, y1, x2, y2).joinToString(","),
        if (oval) "1" else "0",
        safeFill.name,
        "%08x".format(color or OpaqueAlpha),
    ).joinToString(":")

    companion object {
        const val Black = 0xFF000000.toInt()
        private const val OpaqueAlpha = 0xFF000000.toInt()

        /** As many as a recipe keeps (a screenshot can have a hundred lines). */
        const val Max = 400

        /** An axis-aligned box ([left], [top], [right], [bottom] in photo fractions). */
        fun box(target: Target, left: Float, top: Float, right: Float, bottom: Float, oval: Boolean = false, fill: Fill = Fill.Solid, color: Int = Black) =
            Redaction(target, left, top, right, top, left, bottom, oval, fill, color)

        /**
         * A line of text from its corners (top-left, top-right, bottom-right, bottom-left: x, y
         * pairs in pixels of a [width]×[height] upright photo), grown by [grow] of its height on
         * every side so ascenders, descenders and anti-aliased edges are covered too.
         */
        fun textLine(corners: FloatArray, width: Int, height: Int, grow: Float = 0.2f, color: Int = Black): Redaction {
            val tlx = corners[0] / width; val tly = corners[1] / height
            val trx = corners[2] / width; val try_ = corners[3] / height
            val blx = corners[6] / width; val bly = corners[7] / height
            // Along the line and down it, in fractions; grown by a share of the height both ways.
            val ux = trx - tlx; val uy = try_ - tly
            val vx = blx - tlx; val vy = bly - tly
            val along = hypot(ux * width, uy * height).coerceAtLeast(1e-6f)
            val down = hypot(vx * width, vy * height).coerceAtLeast(1e-6f)
            val g = grow * down
            val gu = g / along
            val gv = g / down
            return Redaction(
                Target.Text,
                tlx - gu * ux - gv * vx, tly - gu * uy - gv * vy,
                trx + gu * ux - gv * vx, try_ + gu * uy - gv * vy,
                blx - gu * ux + gv * vx, bly - gu * uy + gv * vy,
                color = color,
            )
        }

        /** A redaction from [encode]; null if [text] isn't one or its numbers aren't finite. */
        fun decode(text: String): Redaction? = runCatching {
            val (target, place, oval, fill, color) = text.split(":")
            val n = place.split(",").map { it.toFloat().takeIf(Float::isFinite) ?: return null }
            if (n.size != 6) return null
            Redaction(
                Target.valueOf(target), n[0], n[1], n[2], n[3], n[4], n[5],
                oval = oval == "1",
                fill = Fill.valueOf(fill),
                color = color.toLong(16).toInt() or OpaqueAlpha,
            )
        }.getOrNull()
    }
}

/**
 * Covers [Redaction]s in a bitmap's own pixels. Runs on the photo as read, before any other step
 * of the edit, so nothing later (colours, blurs, Fit's backdrop, the save) ever sees what was
 * under them. The preview, the CPU save and every tile of the GPU save go through here.
 */
object Redactor {
    /** Blocks across a pixelated face's shorter side: few enough that no face can be made out. */
    const val PixelBlocks = 7

    /** A blurred face's blur radius as a share of its shorter side (three box passes). */
    const val BlurShare = 0.22f

    /**
     * Covers [redactions] in [bitmap] (which must be mutable, ARGB_8888). [pixelToPhoto] maps its
     * pixels to the upright photo's fractions. Returns whether anything was changed.
     */
    fun apply(bitmap: Bitmap, redactions: List<Redaction>, pixelToPhoto: Affine): Boolean {
        if (redactions.isEmpty()) return false
        require(bitmap.isMutable) { "The bitmap must be mutable" }
        val photoToPixel = pixelToPhoto.inverted()
        var changed = false
        for (r in redactions) {
            val region = Region.of(r, photoToPixel, bitmap.width, bitmap.height) ?: continue
            val pixels = IntArray(region.width * region.height)
            bitmap.getPixels(pixels, 0, region.width, region.left, region.top, region.width, region.height)
            cover(pixels, region, r)
            bitmap.setPixels(pixels, 0, region.width, region.left, region.top, region.width, region.height)
            changed = true
        }
        return changed
    }

    /** One redaction's parallelogram in pixels: corner [ax],[ay], edges [u] and [v], and its bounding box. */
    internal class Region(
        val ax: Double, val ay: Double,
        val ux: Double, val uy: Double,
        val vx: Double, val vy: Double,
        val left: Int, val top: Int, val width: Int, val height: Int,
    ) {
        private val det = ux * vy - uy * vx

        /** The pixel at ([x], [y]) (the bitmap's, centre) in the parallelogram's own 0–1 coordinates. */
        fun uv(x: Int, y: Int, out: DoubleArray) {
            val px = x + 0.5 - ax
            val py = y + 0.5 - ay
            out[0] = (px * vy - py * vx) / det
            out[1] = (ux * py - uy * px) / det
        }

        val lengthU: Double get() = hypot(ux, uy)
        val lengthV: Double get() = hypot(vx, vy)

        companion object {
            fun of(r: Redaction, photoToPixel: Affine, width: Int, height: Int): Region? {
                val ax = photoToPixel.mapX(r.x0.toDouble(), r.y0.toDouble())
                val ay = photoToPixel.mapY(r.x0.toDouble(), r.y0.toDouble())
                val bx = photoToPixel.mapX(r.x1.toDouble(), r.y1.toDouble())
                val by = photoToPixel.mapY(r.x1.toDouble(), r.y1.toDouble())
                val dx = photoToPixel.mapX(r.x2.toDouble(), r.y2.toDouble())
                val dy = photoToPixel.mapY(r.x2.toDouble(), r.y2.toDouble())
                val ux = bx - ax; val uy = by - ay
                val vx = dx - ax; val vy = dy - ay
                if (abs(ux * vy - uy * vx) < 1e-9) return null
                val xs = doubleArrayOf(ax, bx, dx, bx + vx)
                val ys = doubleArrayOf(ay, by, dy, by + vy)
                // Every pixel the shape touches, so its edge never leaves a half-covered pixel.
                val left = max(0, floor(xs.min()).toInt())
                val top = max(0, floor(ys.min()).toInt())
                val right = min(width, ceil(xs.max()).toInt() + 1)
                val bottom = min(height, ceil(ys.max()).toInt() + 1)
                if (right <= left || bottom <= top) return null
                return Region(ax, ay, ux, uy, vx, vy, left, top, right - left, bottom - top)
            }
        }
    }

    /** Whether ([u], [v]) is inside [r]'s shape, with half a pixel's slack at the edge ([slackU], [slackV]). */
    private fun inside(r: Redaction, u: Double, v: Double, slackU: Double, slackV: Double): Boolean =
        if (r.oval) {
            val du = (2 * u - 1) / (1 + 2 * slackU)
            val dv = (2 * v - 1) / (1 + 2 * slackV)
            du * du + dv * dv <= 1.0
        } else {
            u >= -slackU && u <= 1 + slackU && v >= -slackV && v <= 1 + slackV
        }

    internal fun cover(pixels: IntArray, region: Region, r: Redaction) {
        val w = region.width
        val h = region.height
        // Half a pixel either way: a pixel the edge passes through is covered, never left showing.
        val slackU = 0.75 / region.lengthU.coerceAtLeast(1.0)
        val slackV = 0.75 / region.lengthV.coerceAtLeast(1.0)
        val uv = DoubleArray(2)
        val mask = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            region.uv(region.left + x, region.top + y, uv)
            mask[y * w + x] = inside(r, uv[0], uv[1], slackU, slackV)
        }
        when (r.safeFill) {
            Redaction.Fill.Solid -> {
                val color = r.color or 0xFF000000.toInt()
                for (i in mask.indices) if (mask[i]) pixels[i] = color
            }
            Redaction.Fill.Pixelate -> pixelate(pixels, mask, region)
            Redaction.Fill.Blur -> blur(pixels, mask, region)
        }
    }

    /** Blocks laid out in the shape's own coordinates (so they turn with it and look the same at any size), each its average. */
    private fun pixelate(pixels: IntArray, mask: BooleanArray, region: Region) {
        val w = region.width
        val short = min(region.lengthU, region.lengthV).coerceAtLeast(1.0)
        val blocksU = max(1, (PixelBlocks * region.lengthU / short).roundToInt())
        val blocksV = max(1, (PixelBlocks * region.lengthV / short).roundToInt())
        val count = blocksU * blocksV
        val sums = LongArray(count * 3)
        val counts = IntArray(count)
        val block = IntArray(pixels.size)
        val uv = DoubleArray(2)
        for (i in pixels.indices) {
            if (!mask[i]) continue
            region.uv(region.left + i % w, region.top + i / w, uv)
            val bu = (uv[0] * blocksU).toInt().coerceIn(0, blocksU - 1)
            val bv = (uv[1] * blocksV).toInt().coerceIn(0, blocksV - 1)
            val b = bv * blocksU + bu
            block[i] = b
            val p = pixels[i]
            sums[3 * b] += ((p shr 16) and 0xFF).toLong()
            sums[3 * b + 1] += ((p shr 8) and 0xFF).toLong()
            sums[3 * b + 2] += (p and 0xFF).toLong()
            counts[b]++
        }
        val colors = IntArray(count) { b ->
            val n = counts[b].coerceAtLeast(1)
            (0xFF shl 24) or ((sums[3 * b] / n).toInt() shl 16) or ((sums[3 * b + 1] / n).toInt() shl 8) or (sums[3 * b + 2] / n).toInt()
        }
        for (i in pixels.indices) if (mask[i]) pixels[i] = colors[block[i]]
    }

    /** A strong blur (three box passes, radius [BlurShare] of the shorter side) inside the shape. */
    private fun blur(pixels: IntArray, mask: BooleanArray, region: Region) {
        val w = region.width
        val h = region.height
        val radius = max(2, (BlurShare * min(region.lengthU, region.lengthV)).roundToInt())
        val channels = Array(3) { c -> FloatArray(w * h) { i -> ((pixels[i] shr (16 - 8 * c)) and 0xFF).toFloat() } }
        val scratch = FloatArray(max(w, h))
        repeat(3) {
            for (ch in channels) {
                for (y in 0 until h) boxLine(ch, y * w, 1, w, radius, scratch)
                for (x in 0 until w) boxLine(ch, x, w, h, radius, scratch)
            }
        }
        for (i in pixels.indices) {
            if (!mask[i]) continue
            val r = channels[0][i].roundToInt().coerceIn(0, 255)
            val g = channels[1][i].roundToInt().coerceIn(0, 255)
            val b = channels[2][i].roundToInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** One box blur pass along a line of [n] values from [start], [step] apart; edges repeat. */
    private fun boxLine(values: FloatArray, start: Int, step: Int, n: Int, radius: Int, scratch: FloatArray) {
        for (i in 0 until n) scratch[i] = values[start + i * step]
        var sum = 0f
        for (k in -radius..radius) sum += scratch[k.coerceIn(0, n - 1)]
        val size = 2 * radius + 1
        for (i in 0 until n) {
            values[start + i * step] = sum / size
            sum += scratch[(i + radius + 1).coerceAtMost(n - 1)] - scratch[(i - radius).coerceAtLeast(0)]
        }
    }
}
