package com.subhashh.lumen.data.edit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What fills the canvas around a fitted photo. */
enum class PaddingFill { Blur, Edge, White, Black }

/**
 * Fit: the whole (cropped) photo on a canvas [ratio] wide over high, so a site that crops to a
 * shape (Instagram's 4:5 and 9:16) shows all of it. The photo keeps its own pixels; the canvas
 * grows around it by [margin] and then to the shape, and the rest is [fill]ed.
 */
data class Padding(
    /** The canvas's width over its height. */
    val ratio: Float,
    val fill: PaddingFill = PaddingFill.Blur,
    /** Space around the photo, 0 to 1 ([MaxMargin] of its longer side at 1). */
    val margin: Float = 0f,
    /** Rounded photo corners, 0 to 1 ([MaxCorner] of its shorter side at 1). */
    val corners: Float = 0f,
) {
    /** A canvas [width]×[height] with the photo's top left corner at [left], [top]. */
    data class Layout(val width: Int, val height: Int, val left: Int, val top: Int)

    /** Where a [photoWidth]×[photoHeight] photo goes, at its own size. */
    fun layout(photoWidth: Int, photoHeight: Int): Layout {
        val pad = (margin * MaxMargin * max(photoWidth, photoHeight)).roundToInt()
        var width = photoWidth + 2 * pad
        var height = photoHeight + 2 * pad
        if (width.toFloat() / height < ratio) width = max(width, (height * ratio).roundToInt())
        else height = max(height, (width / ratio).roundToInt())
        return Layout(width, height, (width - photoWidth) / 2, (height - photoHeight) / 2)
    }

    /** The photo's corner radius when it's drawn [width]×[height]. */
    fun cornerRadius(width: Float, height: Float): Float = corners * MaxCorner * min(width, height)

    fun encode(): String = "$ratio,${fill.name},$margin,$corners"

    companion object {
        const val MaxMargin = 0.15f
        const val MaxCorner = 0.08f

        /** The shapes offered, width over height: 1:1, 4:5, 3:4, 9:16, 16:9. */
        val Ratios = listOf(1f, 4f / 5f, 3f / 4f, 9f / 16f, 16f / 9f)

        fun decode(text: String): Padding? = runCatching {
            val (ratio, fill, margin, corners) = text.split(",")
            Padding(
                ratio.toFloat().coerceIn(0.1f, 10f),
                PaddingFill.valueOf(fill),
                margin.toFloat().coerceIn(0f, 1f),
                corners.toFloat().coerceIn(0f, 1f),
            )
        }.getOrNull()
    }
}

/**
 * The fill around a fitted photo, made from a small copy of the edited photo so the preview and
 * the saved file get the same one: a plain colour, or the photo blurred to cover the canvas.
 */
sealed interface PaddingBackdrop {
    data class Plain(val color: Int) : PaddingBackdrop
    class Picture(val bitmap: Bitmap) : PaddingBackdrop

    /**
     * Paints itself over a canvas [width]×[height]. [behind]: only where nothing is drawn yet (the
     * photo, drawn first, stays on top, its rounded corners blending into the fill).
     */
    fun paint(canvas: Canvas, width: Float, height: Float, behind: Boolean) {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            if (behind) xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER)
        }
        when (this) {
            is Plain -> {
                paint.color = color
                canvas.drawRect(0f, 0f, width, height, paint)
            }
            is Picture -> canvas.drawBitmap(bitmap, null, cover(bitmap.width, bitmap.height, width, height), paint)
        }
    }

    companion object {
        /** Long side of the photo copy the fill is made from. */
        const val SourceSide = 256

        /**
         * [edit]'s fill for [source] (the photo before the edit, any size; not recycled here).
         * Null without a fit. Off the main thread: it draws the edit on the CPU.
         */
        fun of(source: Bitmap, edit: PhotoEdit): PaddingBackdrop? {
            val padding = edit.padding ?: return null
            when (padding.fill) {
                PaddingFill.White -> return Plain(0xFFFFFFFF.toInt())
                PaddingFill.Black -> return Plain(0xFF000000.toInt())
                else -> Unit
            }
            val scale = min(1f, SourceSide.toFloat() / max(source.width, source.height))
            val small = if (scale >= 1f) source else Bitmap.createScaledBitmap(
                source, max(1, (source.width * scale).roundToInt()), max(1, (source.height * scale).roundToInt()), true,
            )
            val photo = PhotoEditRenderer.render(small, edit.copy(padding = null))
            if (small !== source) small.recycle()
            val width = photo.width
            val height = photo.height
            val pixels = IntArray(width * height)
            photo.getPixels(pixels, 0, width, 0, 0, width, height)
            photo.recycle()
            return if (padding.fill == PaddingFill.Edge) {
                Plain(edgeColor(pixels, width, height))
            } else {
                // Blurred at a fixed share of its size, so the fill looks the same at any canvas size.
                val side = BlurSide
                val s = side.toFloat() / max(width, height)
                val w = max(1, (width * s).roundToInt())
                val h = max(1, (height * s).roundToInt())
                val tiny = Bitmap.createScaledBitmap(Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888), w, h, true)
                val out = IntArray(w * h)
                tiny.getPixels(out, 0, w, 0, 0, w, h)
                tiny.recycle()
                blur(out, w, h, max(1, side / 16))
                Picture(Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888))
            }
        }

        private const val BlurSide = 64

        /** Where a [width]×[height] picture covers a [canvasWidth]×[canvasHeight] canvas, centred. */
        internal fun cover(width: Int, height: Int, canvasWidth: Float, canvasHeight: Float): RectF {
            val scale = max(canvasWidth / width, canvasHeight / height)
            val w = width * scale
            val h = height * scale
            return RectF((canvasWidth - w) / 2f, (canvasHeight - h) / 2f, (canvasWidth + w) / 2f, (canvasHeight + h) / 2f)
        }

        /** The average colour of the outermost [ring] pixels (opaque); black for nothing. */
        internal fun edgeColor(pixels: IntArray, width: Int, height: Int, ring: Int = 2): Int {
            var r = 0L; var g = 0L; var b = 0L; var n = 0L
            for (y in 0 until height) for (x in 0 until width) {
                if (x >= ring && y >= ring && x < width - ring && y < height - ring) continue
                val c = pixels[y * width + x]
                r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF; n++
            }
            if (n == 0L) return 0xFF000000.toInt()
            return (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
        }

        /** Three box blurs of [radius] across and down, in place (close to a Gaussian); opaque out. */
        internal fun blur(pixels: IntArray, width: Int, height: Int, radius: Int) {
            val channels = Array(3) { c -> FloatArray(width * height) { i -> ((pixels[i] shr (16 - 8 * c)) and 0xFF).toFloat() } }
            val line = FloatArray(max(width, height))
            for (channel in channels) repeat(3) {
                for (y in 0 until height) boxLine(channel, y * width, 1, width, radius, line)
                for (x in 0 until width) boxLine(channel, x, width, height, radius, line)
            }
            for (i in pixels.indices) {
                val r = channels[0][i].roundToInt().coerceIn(0, 255)
                val g = channels[1][i].roundToInt().coerceIn(0, 255)
                val b = channels[2][i].roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        /** One box blur along a line of [count] values from [start], [step] apart; edges repeat. */
        private fun boxLine(values: FloatArray, start: Int, step: Int, count: Int, radius: Int, scratch: FloatArray) {
            for (i in 0 until count) scratch[i] = values[start + i * step]
            var sum = 0f
            for (k in -radius..radius) sum += scratch[k.coerceIn(0, count - 1)]
            val size = 2 * radius + 1
            for (i in 0 until count) {
                values[start + i * step] = sum / size
                sum += scratch[(i + radius + 1).coerceAtMost(count - 1)] - scratch[(i - radius).coerceAtLeast(0)]
            }
        }
    }
}
