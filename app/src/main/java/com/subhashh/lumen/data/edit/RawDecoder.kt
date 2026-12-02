package com.subhashh.lumen.data.edit

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.util.Log
import com.subhashh.lumen.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Camera RAW photos (DNG, CR2, CR3, NEF, ARW, RAF, RW2, ORF…) developed by LibRaw (libraw.so, LGPL
 * 2.1, through lumen_raw.cpp) for the editor: 16-bit linear light in an RGBA_F16 bitmap, so
 * Exposure and Highlights work on the sensor's own range rather than an 8-bit preview. Without
 * the library (it failed to load, or a 32-bit phone), [decode] returns null and the editor uses
 * Android's own decoder, as before.
 */
object RawDecoder {

    /** File extensions LibRaw is asked about. */
    val Extensions = setOf(
        "dng", "cr2", "cr3", "crw", "nef", "nrw", "arw", "srf", "sr2", "raf", "rw2", "orf", "pef", "srw",
        "x3f", "erf", "kdc", "dcr", "mrw", "3fr", "iiq", "rwl", "mos", "mef",
    )

    /** Whether [item] is a camera RAW file, by its type or, failing that, its extension. Plain logic. */
    fun isRaw(mimeType: String, name: String): Boolean =
        mimeType == "image/x-adobe-dng" || mimeType.startsWith("image/x-") && mimeType.substringAfter("image/x-").let { type ->
            RawMimeTypes.any { type.startsWith(it) }
        } || name.substringAfterLast('.', "").lowercase() in Extensions

    fun isRaw(item: MediaItem): Boolean = isRaw(item.mimeType, item.name)

    private val RawMimeTypes = listOf(
        "canon-", "nikon-", "sony-", "fuji-", "panasonic-", "olympus-", "pentax-", "samsung-", "sigma-",
        "epson-", "kodak-", "minolta-", "hasselblad-", "phaseone-", "leica-", "dcraw",
    )

    /** Whether libraw.so and Lumen's wrapper loaded. */
    val available: Boolean by lazy {
        runCatching {
            System.loadLibrary("raw")
            System.loadLibrary("lumen_raw")
        }.onFailure { Log.w(Tag, "RAW developing unavailable; Android's decoder is used instead", it) }.isSuccess
    }

    /**
     * Whether to develop at half size: always for previews ([maxSide] at most half the photo),
     * and for saves when a full-size develop wouldn't fit in half of free memory (LibRaw keeps
     * about [BytesPerPixel] bytes a pixel at its peak).
     */
    fun halfSize(width: Int, height: Int, maxSide: Int, availableBytes: Long): Boolean {
        val pixels = width.toLong() * height
        return max(width, height) / 2 >= maxSide || pixels * BytesPerPixel > availableBytes / 2
    }

    /**
     * [item] developed, upright, no longer than [maxSide] on its long side (never enlarged), as an
     * RGBA_F16 bitmap in linear extended sRGB; null if it isn't RAW, the library is missing or
     * LibRaw can't read it.
     */
    suspend fun decode(context: Context, item: MediaItem, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (!isRaw(item) || !available) return@withContext null
        val fd = runCatching { context.contentResolver.openFileDescriptor(item.uri, "r") }.getOrNull() ?: return@withContext null
        fd.use {
            val size = IntArray(2)
            val handle = nativeOpen("/proc/self/fd/${fd.fd}", size)
            if (handle == 0L) return@withContext null
            try {
                val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
                val half = halfSize(size[0], size[1], maxSide, memory.availMem)
                if (!nativeDevelop(handle, half, size)) return@withContext null
                val developed = Bitmap.createBitmap(
                    size[0], size[1], Bitmap.Config.RGBA_F16, false, ColorSpace.get(ColorSpace.Named.LINEAR_EXTENDED_SRGB),
                )
                if (!nativeCopy(handle, developed)) {
                    developed.recycle()
                    return@withContext null
                }
                val longest = max(developed.width, developed.height)
                if (longest <= maxSide) return@withContext developed
                val scale = maxSide.toFloat() / longest
                Bitmap.createScaledBitmap(
                    developed,
                    max(1, (developed.width * scale).roundToInt()), max(1, (developed.height * scale).roundToInt()), true,
                ).also { if (it !== developed) developed.recycle() }
            } catch (e: Throwable) {
                Log.w(Tag, "Couldn't develop ${item.name}", e)
                null
            } finally {
                nativeClose(handle)
            }
        }
    }

    /**
     * LibRaw's peak memory per pixel developing at full size: its raw data, 16-bit working image and
     * developed copy (lumen_raw.cpp lets the first two go before the bitmap is made).
     */
    const val BytesPerPixel = 16L

    private const val Tag = "RawDecoder"

    @JvmStatic private external fun nativeOpen(path: String, size: IntArray): Long
    @JvmStatic private external fun nativeDevelop(handle: Long, half: Boolean, size: IntArray): Boolean
    @JvmStatic private external fun nativeCopy(handle: Long, bitmap: Bitmap): Boolean
    @JvmStatic private external fun nativeClose(handle: Long)
}
