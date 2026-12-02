package com.subhashh.lumen.data.edit

import android.graphics.Bitmap
import com.subhashh.lumen.data.edit.gl.Affine

/**
 * The editor's histogram: how much of the photo, with the edit, is at each brightness (256 bins,
 * sRGB-encoded luminance). Worked out on a small copy of the photo ([Sample]) with the CPU copy
 * of the colour maths ([EditColor.pixel]), so Detail and Effects aren't in it; pixels the crop
 * cuts away aren't counted.
 */
object EditHistogram {

    /** A small copy of the photo: [linear] red, green, blue per pixel, row by row. */
    class Sample(val width: Int, val height: Int, val linear: FloatArray)

    /** [photo] (the editor's preview) shrunk to [side] at most, in linear light. */
    fun sample(photo: Bitmap, side: Int = Side): Sample {
        val scale = minOf(1f, side.toFloat() / maxOf(photo.width, photo.height))
        val small = Bitmap.createScaledBitmap(photo, maxOf(1, (photo.width * scale).toInt()), maxOf(1, (photo.height * scale).toInt()), true)
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        val sample = Sample(small.width, small.height, linear(pixels))
        if (small !== photo) small.recycle()
        return sample
    }

    /** ARGB pixels to linear red, green, blue. */
    fun linear(pixels: IntArray) = FloatArray(pixels.size * 3) { k ->
        val c = pixels[k / 3]
        EditColor.toLinear(((c shr (16 - 8 * (k % 3))) and 0xFF) / 255f)
    }

    /** The bins for [sample] with [edit]. */
    fun of(sample: Sample, edit: PhotoEdit): IntArray {
        val params = EditColor.params(edit)
        // Sample pixel centres to the cropped frame, 0 to 1 inside it.
        val toFrame = if (edit.crop == CropRect.Full && edit.straighten == 0f) null
        else Affine.of(edit, sample.width.toDouble(), sample.height.toDouble(), edit.crop, 1.0, 1.0)
        val bins = IntArray(256)
        for (y in 0 until sample.height) for (x in 0 until sample.width) {
            if (toFrame != null) {
                val u = toFrame.mapX(x + 0.5, y + 0.5)
                val v = toFrame.mapY(x + 0.5, y + 0.5)
                if (u < 0.0 || u > 1.0 || v < 0.0 || v > 1.0) continue
            }
            val k = (y * sample.width + x) * 3
            val c = EditColor.pixel(params, sample.linear[k], sample.linear[k + 1], sample.linear[k + 2])
            val l = EditColor.Rec709R * c[0] + EditColor.Rec709G * c[1] + EditColor.Rec709B * c[2]
            bins[(l * 255f + 0.5f).toInt().coerceIn(0, 255)]++
        }
        return bins
    }

    const val Side = 160
}
