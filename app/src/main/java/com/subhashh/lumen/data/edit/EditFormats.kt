package com.subhashh.lumen.data.edit

import java.io.InputStream

/** What a saved edit must keep from the original file: lossless stays lossless, XMP carries over. */
object EditFormats {

    /**
     * Whether a WebP file holds a lossless picture (a `VP8L` image chunk), read from its first
     * bytes. Simple files start with the image chunk; extended ones (`VP8X`) list colour profile,
     * metadata and alpha chunks first, which are skipped.
     */
    fun isLosslessWebp(input: InputStream): Boolean {
        val header = ByteArray(12)
        if (input.readNBytesCompat(header) != 12) return false
        if (String(header, 0, 4, Charsets.US_ASCII) != "RIFF" || String(header, 8, 4, Charsets.US_ASCII) != "WEBP") return false
        val chunk = ByteArray(8)
        repeat(MaxChunks) {
            if (input.readNBytesCompat(chunk) != 8) return false
            when (String(chunk, 0, 4, Charsets.US_ASCII)) {
                "VP8L" -> return true
                "VP8 " -> return false
                // Animated files: their frames say, but Lumen doesn't edit those.
                "ANIM", "ANMF" -> return false
            }
            val size = (chunk[4].toLong() and 0xFF) or ((chunk[5].toLong() and 0xFF) shl 8) or
                ((chunk[6].toLong() and 0xFF) shl 16) or ((chunk[7].toLong() and 0xFF) shl 24)
            // Chunks are padded to an even length.
            if (!input.skipFully(size + (size and 1))) return false
        }
        return false
    }

    /**
     * Whether an original's XMP can be copied into an edited picture as it is. Not when it describes
     * parts of the original file the edit doesn't carry over (an Ultra HDR gain map, a Motion
     * Photo's video): copied, it would point at data that isn't there.
     */
    fun xmpCanCarryOver(xmp: String): Boolean = ContainerMarks.none { xmp.contains(it, ignoreCase = true) }

    private val ContainerMarks = listOf("Container:Directory", "hdrgm:", "GCamera:MicroVideo", "GCamera:MotionPhoto", "MotionPhoto")

    private const val MaxChunks = 16

    private fun InputStream.readNBytesCompat(into: ByteArray): Int {
        var read = 0
        while (read < into.size) {
            val n = read(into, read, into.size - read)
            if (n < 0) break
            read += n
        }
        return read
    }

    private fun InputStream.skipFully(count: Long): Boolean {
        var left = count
        while (left > 0) {
            val skipped = skip(left)
            if (skipped <= 0) {
                if (read() < 0) return false
                left--
            } else {
                left -= skipped
            }
        }
        return true
    }
}
