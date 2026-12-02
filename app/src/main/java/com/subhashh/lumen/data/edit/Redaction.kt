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
    /**
     * How strongly a pixelated or blurred cover hides, 0 to 1. Even 0 hides a face: it's the
     * weakest cover still considered safe ([Redactor.blocks], [Redactor.blurShare]).
     */
    val strength: Float = DefaultStrength,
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
        strength,
    ).joinToString(":")

    companion object {
        const val Black = 0xFF000000.toInt()
        /** What covers had before the slider: 7 blocks across a face, a blur of 0.22 of it. */
        const val DefaultStrength = 0.25f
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
            val parts = text.split(":")
            if (parts.size != 5 && parts.size != 6) return null
            val (target, place, oval, fill, color) = parts
            // Older recipes have no strength: the cover they were made with.
            val strength = if (parts.size == 6) parts[5].toFloat().takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: return null else DefaultStrength
            val n = place.split(",").map { it.toFloat().takeIf(Float::isFinite) ?: return null }
            if (n.size != 6) return null
            Redaction(
                Target.valueOf(target), n[0], n[1], n[2], n[3], n[4], n[5],
                oval = oval == "1",
                fill = Fill.valueOf(fill),
                color = color.toLong(16).toInt() or OpaqueAlpha,
                strength = strength,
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
    /** Blocks across a pixelated face's shorter side at the default strength. */
    const val PixelBlocks = 7

    /** A blurred face's blur radius as a share of its shorter side at the default strength (three box passes). */
    const val BlurShare = 0.22f

    /** Blocks across the shorter side at the weakest (still safe) strength, and at the strongest. */
    const val WeakestBlocks = 8f
    const val StrongestBlocks = 4f

    /** Blur radius share at the weakest (still safe) strength, and at the strongest. */
    const val WeakestBlur = 0.16f
    const val StrongestBlur = 0.40f

    /** Blocks across the shorter side for [strength] (0 to 1): 8 down to 4, 7 at the default. */
    fun blocks(strength: Float): Float = WeakestBlocks + (StrongestBlocks - WeakestBlocks) * strength.coerceIn(0f, 1f)

    /** Blur radius as a share of the shorter side for [strength]: 0.16 up to 0.40, 0.22 at the default. */
    fun blurShare(strength: Float): Float = WeakestBlur + (StrongestBlur - WeakestBlur) * strength.coerceIn(0f, 1f)

    /**
     * Covers [redactions] in [bitmap] (which must be mutable, ARGB_8888). [pixelToPhoto] maps its
     * pixels to the upright photo's fractions. [covers] (from [covers], one per redaction) paints
     * pixelated and blurred faces from the whole photo: a tile of it alone would average only its
     * own part of a face, and a face across two tiles would show a seam. Returns whether anything
     * was changed.
     */
    fun apply(bitmap: Bitmap, redactions: List<Redaction>, pixelToPhoto: Affine, covers: List<Cover?>? = null): Boolean {
        if (redactions.isEmpty()) return false
        require(bitmap.isMutable) { "The bitmap must be mutable" }
        val photoToPixel = pixelToPhoto.inverted()
        var changed = false
        for ((i, r) in redactions.withIndex()) {
            val region = Region.of(r, photoToPixel, bitmap.width, bitmap.height) ?: continue
            val pixels = IntArray(region.width * region.height)
            bitmap.getPixels(pixels, 0, region.width, region.left, region.top, region.width, region.height)
            cover(pixels, region, r, covers?.getOrNull(i), pixelToPhoto)
            bitmap.setPixels(pixels, 0, region.width, region.left, region.top, region.width, region.height)
            changed = true
        }
        return changed
    }

    /** A pixelated or blurred face worked out once from the whole photo, to paint into any part of it. */
    sealed interface Cover {
        /** Each block's colour, [blocksU] × [blocksV] in the shape's own coordinates. */
        class Blocks(val blocksU: Int, val blocksV: Int, val colors: IntArray) : Cover
        /** The blurred picture over [region] of the whole photo's [reference] pixels ([photoToReference]). */
        class Blurred(val region: Region, val pixels: IntArray, val photoToReference: Affine) : Cover
    }

    /**
     * [redactions]' pixelated and blurred covers (null for solid ones), from [reference]: the
     * whole photo, upright, any size ([referenceToPhoto] maps its pixels to fractions).
     */
    fun covers(reference: Bitmap, redactions: List<Redaction>, referenceToPhoto: Affine): List<Cover?> =
        covers(reference.width, reference.height, redactions, referenceToPhoto) { region, out ->
            reference.getPixels(out, 0, region.width, region.left, region.top, region.width, region.height)
        }

    /** [covers] from a [width]×[height] picture whose pixels in a region [read] gives. */
    internal fun covers(width: Int, height: Int, redactions: List<Redaction>, referenceToPhoto: Affine, read: (Region, IntArray) -> Unit): List<Cover?> {
        val photoToReference = referenceToPhoto.inverted()
        return redactions.map { r ->
            if (r.safeFill == Redaction.Fill.Solid) return@map null
            val region = Region.of(r, photoToReference, width, height) ?: return@map null
            val pixels = IntArray(region.width * region.height)
            read(region, pixels)
            val mask = maskOf(region, r)
            when (r.safeFill) {
                Redaction.Fill.Pixelate -> {
                    val (bu, bv) = blockGrid(region, r.strength)
                    Cover.Blocks(bu, bv, blockColors(pixels, mask, region, bu, bv))
                }
                else -> Cover.Blurred(region, blurred(pixels, region, r.strength), photoToReference)
            }
        }
    }

    /** One redaction's parallelogram in pixels: corner [ax],[ay], edges [u] and [v], and its bounding box. */
    class Region(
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

    /** Which of [region]'s pixels are inside [r]'s shape. */
    private fun maskOf(region: Region, r: Redaction): BooleanArray {
        val w = region.width
        // Half a pixel either way: a pixel the edge passes through is covered, never left showing.
        val slackU = 0.75 / region.lengthU.coerceAtLeast(1.0)
        val slackV = 0.75 / region.lengthV.coerceAtLeast(1.0)
        val uv = DoubleArray(2)
        val mask = BooleanArray(w * region.height)
        for (y in 0 until region.height) for (x in 0 until w) {
            region.uv(region.left + x, region.top + y, uv)
            mask[y * w + x] = inside(r, uv[0], uv[1], slackU, slackV)
        }
        return mask
    }

    internal fun cover(pixels: IntArray, region: Region, r: Redaction, precomputed: Cover? = null, pixelToPhoto: Affine? = null) {
        val mask = maskOf(region, r)
        when (r.safeFill) {
            Redaction.Fill.Solid -> {
                val color = r.color or 0xFF000000.toInt()
                for (i in mask.indices) if (mask[i]) pixels[i] = color
            }
            Redaction.Fill.Pixelate -> {
                val blocks = precomputed as? Cover.Blocks
                val (bu, bv) = if (blocks != null) blocks.blocksU to blocks.blocksV else blockGrid(region, r.strength)
                val colors = blocks?.colors ?: blockColors(pixels, mask, region, bu, bv)
                paintBlocks(pixels, mask, region, bu, bv, colors)
            }
            Redaction.Fill.Blur -> {
                val blurredCover = precomputed as? Cover.Blurred
                if (blurredCover != null && pixelToPhoto != null) {
                    paintBlurred(pixels, mask, region, blurredCover, pixelToPhoto)
                } else {
                    val smooth = blurred(pixels, region, r.strength)
                    for (i in pixels.indices) if (mask[i]) pixels[i] = smooth[i]
                }
            }
        }
    }

    /** Blocks laid out in the shape's own coordinates, so they turn with it and look the same at any size. */
    private fun blockGrid(region: Region, strength: Float): Pair<Int, Int> {
        val short = min(region.lengthU, region.lengthV).coerceAtLeast(1.0)
        val n = blocks(strength)
        return max(1, (n * region.lengthU / short).roundToInt()) to max(1, (n * region.lengthV / short).roundToInt())
    }

    private fun blockOf(region: Region, x: Int, y: Int, bu: Int, bv: Int, uv: DoubleArray): Int {
        region.uv(x, y, uv)
        return (uv[1] * bv).toInt().coerceIn(0, bv - 1) * bu + (uv[0] * bu).toInt().coerceIn(0, bu - 1)
    }

    /** Each block's average colour, from the pixels inside the shape. */
    private fun blockColors(pixels: IntArray, mask: BooleanArray, region: Region, bu: Int, bv: Int): IntArray {
        val w = region.width
        val sums = LongArray(bu * bv * 3)
        val counts = IntArray(bu * bv)
        val uv = DoubleArray(2)
        for (i in pixels.indices) {
            if (!mask[i]) continue
            val b = blockOf(region, region.left + i % w, region.top + i / w, bu, bv, uv)
            val p = pixels[i]
            sums[3 * b] += ((p shr 16) and 0xFF).toLong()
            sums[3 * b + 1] += ((p shr 8) and 0xFF).toLong()
            sums[3 * b + 2] += (p and 0xFF).toLong()
            counts[b]++
        }
        return IntArray(bu * bv) { b ->
            val n = counts[b].coerceAtLeast(1)
            (0xFF shl 24) or ((sums[3 * b] / n).toInt() shl 16) or ((sums[3 * b + 1] / n).toInt() shl 8) or (sums[3 * b + 2] / n).toInt()
        }
    }

    private fun paintBlocks(pixels: IntArray, mask: BooleanArray, region: Region, bu: Int, bv: Int, colors: IntArray) {
        val w = region.width
        val uv = DoubleArray(2)
        for (i in pixels.indices) if (mask[i]) pixels[i] = colors[blockOf(region, region.left + i % w, region.top + i / w, bu, bv, uv)]
    }

    /** [region]'s pixels strongly blurred (three box passes, radius [BlurShare] of the shape's shorter side). */
    private fun blurred(pixels: IntArray, region: Region, strength: Float): IntArray {
        val w = region.width
        val h = region.height
        val radius = max(2, (blurShare(strength) * min(region.lengthU, region.lengthV)).roundToInt())
        val channels = Array(3) { c -> FloatArray(w * h) { i -> ((pixels[i] shr (16 - 8 * c)) and 0xFF).toFloat() } }
        val scratch = FloatArray(max(w, h))
        repeat(3) {
            for (ch in channels) {
                for (y in 0 until h) boxLine(ch, y * w, 1, w, radius, scratch)
                for (x in 0 until w) boxLine(ch, x, w, h, radius, scratch)
            }
        }
        return IntArray(w * h) { i ->
            val r = channels[0][i].roundToInt().coerceIn(0, 255)
            val g = channels[1][i].roundToInt().coerceIn(0, 255)
            val b = channels[2][i].roundToInt().coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** The whole photo's blurred face, read at each of these pixels' places (bilinear: it's smooth). */
    private fun paintBlurred(pixels: IntArray, mask: BooleanArray, region: Region, cover: Cover.Blurred, pixelToPhoto: Affine) {
        val toReference = pixelToPhoto.then(cover.photoToReference)
        val ref = cover.region
        val w = region.width
        for (i in pixels.indices) {
            if (!mask[i]) continue
            val x = region.left + i % w + 0.5
            val y = region.top + i / w + 0.5
            val fx = (toReference.mapX(x, y) - 0.5 - ref.left).coerceIn(0.0, ref.width - 1.0)
            val fy = (toReference.mapY(x, y) - 0.5 - ref.top).coerceIn(0.0, ref.height - 1.0)
            val x0 = fx.toInt(); val y0 = fy.toInt()
            val x1 = min(x0 + 1, ref.width - 1); val y1 = min(y0 + 1, ref.height - 1)
            val tx = fx - x0; val ty = fy - y0
            var out = 0xFF shl 24
            for (shift in intArrayOf(16, 8, 0)) {
                fun c(px: Int, py: Int) = (cover.pixels[py * ref.width + px] shr shift) and 0xFF
                val top = c(x0, y0) * (1 - tx) + c(x1, y0) * tx
                val bottom = c(x0, y1) * (1 - tx) + c(x1, y1) * tx
                out = out or ((top * (1 - ty) + bottom * ty).roundToInt().coerceIn(0, 255) shl shift)
            }
            pixels[i] = out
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
