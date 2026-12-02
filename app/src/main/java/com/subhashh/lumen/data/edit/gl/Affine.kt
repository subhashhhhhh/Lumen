package com.subhashh.lumen.data.edit.gl

import com.subhashh.lumen.data.edit.CropRect
import com.subhashh.lumen.data.edit.PhotoEdit
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A 2D affine transform: `x' = a·x + b·y + c`, `y' = d·x + e·y + f`. Plain Kotlin, so the editor's
 * geometry can be checked without Android. [then] appends a step, like android.graphics.Matrix's
 * post-operations.
 */
data class Affine(
    val a: Double = 1.0, val b: Double = 0.0, val c: Double = 0.0,
    val d: Double = 0.0, val e: Double = 1.0, val f: Double = 0.0,
) {
    fun mapX(x: Double, y: Double) = a * x + b * y + c
    fun mapY(x: Double, y: Double) = d * x + e * y + f

    /** This transform, then [next]. */
    fun then(next: Affine) = Affine(
        a = next.a * a + next.b * d, b = next.a * b + next.b * e, c = next.a * c + next.b * f + next.c,
        d = next.d * a + next.e * d, e = next.d * b + next.e * e, f = next.d * c + next.e * f + next.f,
    )

    fun translated(x: Double, y: Double) = then(Affine(c = x, f = y))
    fun scaled(x: Double, y: Double) = then(Affine(a = x, e = y))

    /** Turned [degrees] clockwise on screen (y grows downwards), about the origin. */
    fun rotated(degrees: Double): Affine {
        val r = Math.toRadians(degrees)
        return then(Affine(a = cos(r), b = -sin(r), d = sin(r), e = cos(r)))
    }

    fun inverted(): Affine {
        val det = a * e - b * d
        require(det != 0.0) { "Not invertible" }
        return Affine(
            a = e / det, b = -b / det, c = (b * f - c * e) / det,
            d = -d / det, e = a / det, f = (c * d - a * f) / det,
        )
    }

    /** Row-major 3×3, for a GL uniform uploaded with transpose. */
    fun toMat3(): FloatArray = floatArrayOf(
        a.toFloat(), b.toFloat(), c.toFloat(),
        d.toFloat(), e.toFloat(), f.toFloat(),
        0f, 0f, 1f,
    )

    /** android.graphics.Matrix values (row-major 3×3). */
    fun toMatrixValues(): FloatArray = toMat3()

    /** The smallest pixel-aligned box holding the rectangle [left, top, right, bottom] after this transform. */
    fun bounds(left: Double, top: Double, right: Double, bottom: Double): PixelBox {
        val xs = listOf(mapX(left, top), mapX(right, top), mapX(left, bottom), mapX(right, bottom))
        val ys = listOf(mapY(left, top), mapY(right, top), mapY(left, bottom), mapY(right, bottom))
        return PixelBox(floor(xs.min()).toInt(), floor(ys.min()).toInt(), ceil(xs.max()).toInt(), ceil(ys.max()).toInt())
    }

    /** How many target pixels one source pixel spans, on average (the square root of the area scale). */
    val scale: Double get() = kotlin.math.sqrt(kotlin.math.abs(a * e - b * d))

    companion object {
        val Identity = Affine()

        /**
         * Where [edit] puts the pixels of a [sourceWidth]×[sourceHeight] upright picture: the
         * [region] of its frame stretched over a box [width]×[height] at the origin. The same steps
         * as PhotoEditRenderer.draw: centre to the origin, flip, turn and straighten, onto the
         * frame's centre, then the region onto the box.
         */
        fun of(edit: PhotoEdit, sourceWidth: Double, sourceHeight: Double, region: CropRect, width: Double, height: Double): Affine {
            val (frameWidth, frameHeight) = edit.frameSize(sourceWidth.toFloat(), sourceHeight.toFloat())
            var m = Identity.translated(-sourceWidth / 2, -sourceHeight / 2)
            if (edit.flipped) m = m.scaled(-1.0, 1.0)
            m = m.rotated(90.0 * edit.quarterTurns + edit.straighten)
                .translated(frameWidth / 2.0, frameHeight / 2.0)
                .translated(-region.left * frameWidth.toDouble(), -region.top * frameHeight.toDouble())
                .scaled(width / (region.width * frameWidth), height / (region.height * frameHeight))
            return m
        }

        /**
         * From a file's stored pixels ([width]×[height]) to the picture upright, for an EXIF
         * [orientation] (1 to 8; anything else counts as 1). Region decoders read the stored
         * pixels, which the camera may have saved on their side.
         */
        fun exifOrientation(orientation: Int, width: Double, height: Double): Affine = when (orientation) {
            2 -> Affine(a = -1.0, c = width) // mirrored
            3 -> Affine(a = -1.0, c = width, e = -1.0, f = height) // upside down
            4 -> Affine(e = -1.0, f = height) // mirrored upside down
            5 -> Affine(a = 0.0, b = 1.0, d = 1.0, e = 0.0) // mirrored, then a quarter turn
            6 -> Affine(a = 0.0, b = -1.0, c = height, d = 1.0, e = 0.0) // a quarter turn clockwise
            7 -> Affine(a = 0.0, b = -1.0, c = height, d = -1.0, e = 0.0, f = width) // mirrored, then three quarters
            8 -> Affine(a = 0.0, b = 1.0, d = -1.0, e = 0.0, f = width) // a quarter turn anticlockwise
            else -> Identity
        }

        /** Whether an EXIF [orientation] swaps width and height. */
        fun swapsSides(orientation: Int) = orientation in 5..8
    }
}

/** A box of whole pixels; [right] and [bottom] are exclusive. */
data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val isEmpty get() = width <= 0 || height <= 0

    fun expanded(by: Int) = PixelBox(left - by, top - by, right + by, bottom + by)
    fun clamped(width: Int, height: Int) = PixelBox(max(0, left), max(0, top), min(width, right), min(height, bottom))
}

/** How an export is cut into tiles the GPU draws one at a time. */
object Tiles {
    /** [width]×[height] in tiles of at most [size]×[size], row by row. */
    fun of(width: Int, height: Int, size: Int): List<PixelBox> {
        require(size > 0)
        val out = ArrayList<PixelBox>()
        var top = 0
        while (top < height) {
            var left = 0
            val bottom = min(height, top + size)
            while (left < width) {
                out += PixelBox(left, top, min(width, left + size), bottom)
                left += size
            }
            top = bottom
        }
        return out
    }

    /**
     * The power-of-two sample size to decode a source at, when one source pixel becomes [scale]
     * output pixels: the largest that still gives at least one decoded pixel per output pixel.
     */
    fun sampleSize(scale: Double): Int {
        var sample = 1
        while (scale * sample * 2 <= 1.0 && sample < 64) sample *= 2
        return sample
    }
}
