package com.subhashh.lumen.data

import android.content.Context
import android.graphics.ImageDecoder
import android.os.Build
import android.util.LruCache
import com.subhashh.lumen.data.vault.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Ultra HDR photos: an ordinary image plus a gain map that tells HDR screens how much brighter
 * each part may go. Pixels and recent Samsungs shoot them; the viewer switches the window to HDR
 * for these only, since HDR mode changes how the whole screen is driven.
 */
object UltraHdr {

    /** Formats that can carry a gain map Android understands. */
    private val Candidates = setOf("image/jpeg", "image/heic", "image/heif")

    /**
     * How much brighter than normal white [item] wants to go at full HDR (its gain map's
     * display ratio), or null when it has no gain map. Android 14+ only. A tiny decode is enough for
     * a JPEG, but a HEIC is decoded whole whatever the size, so each file's answer is kept, and the
     * viewer and its details sheet asking together share one decode.
     */
    suspend fun fullHdrRatio(context: Context, item: MediaItem): Float? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        if (item.isVideo || item.mimeType !in Candidates) return null
        val key = "${item.uri}@${item.modified}"
        known[key]?.let { return it.ratio }
        return reading.withLock {
            known[key] ?: Known(read(context, item)).also { known.put(key, it) }
        }.ratio
    }

    /** [fullHdrRatio]'s answer if it was already found; null also when there's no gain map. */
    fun cached(item: MediaItem): Float? = known["${item.uri}@${item.modified}"]?.ratio

    private class Known(val ratio: Float?)
    private val known = LruCache<String, Known>(200)
    private val reading = Mutex()

    private suspend fun read(context: Context, item: MediaItem): Float? {
        return withContext(Dispatchers.IO) {
            runCatching {
                val source = when {
                    // Encrypted Hidden: decrypted in memory, as the viewer does to show it.
                    Vault.isVault(item) -> {
                        val bytes = java.io.ByteArrayOutputStream()
                        if (!Vault.decrypt(item, bytes)) return@runCatching null
                        ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes.toByteArray()))
                    }
                    item.uri.scheme == "file" -> ImageDecoder.createSource(java.io.File(item.uri.path!!))
                    else -> ImageDecoder.createSource(context.contentResolver, item.uri)
                }
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.setTargetSampleSize(32)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }.gainmap?.displayRatioForFullHdr
            }.getOrNull()
        }
    }
}
