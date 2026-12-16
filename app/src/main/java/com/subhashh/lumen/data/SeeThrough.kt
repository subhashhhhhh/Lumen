package com.subhashh.lumen.data

import android.graphics.Bitmap

/**
 * Pictures with see-through parts: they show on the theme's own background (white, black, or
 * Material's surface), in the viewer and in their thumbnails.
 */
object SeeThrough {
    /**
     * Images of these types can have see-through pixels. Screenshots never do. HEIC can too, but
     * camera photos are HEIC and practically never are: checking each one meant decoding the whole
     * photo for every grid cell.
     */
    private val AlphaTypes = setOf("image/png", "image/webp", "image/gif", "image/avif")

    fun possible(item: MediaItem): Boolean = !item.isVideo && item.mimeType in AlphaTypes && !item.isScreenshot

    /** Whether any pixel of [bitmap] is see-through: its thumbnail then can't be a JPEG. */
    fun any(bitmap: Bitmap): Boolean {
        if (!bitmap.hasAlpha() || bitmap.config == Bitmap.Config.HARDWARE) return false
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.any { it ushr 24 != 0xFF }
    }
}
