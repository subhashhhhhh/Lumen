package com.subhashh.lumen.data

import android.content.Context
import android.net.Uri
import java.io.FileInputStream
import java.nio.ByteBuffer

/**
 * What a file says about AI having made it or changed it, from the labels AI tools write into it:
 * IPTC's DigitalSourceType in XMP, and the same words in a C2PA Content Credentials manifest
 * (ChatGPT, Adobe Firefly, Gemini; phones' AI edits). Only what the file itself says: a screenshot
 * or a re-saved copy loses the label, and a file without one may still be AI-made.
 */
enum class AiLabel {
    /** Made by an AI model (`trainedAlgorithmicMedia`). */
    Made,

    /** A photo changed with AI (`compositeWithTrainedAlgorithmicMedia`): an object erased, a sky swapped. */
    Edited;

    companion object {
        /** [uri]'s label, or null. Reads the start of the file and, for a big one, its end too. */
        fun read(context: Context, uri: Uri): AiLabel? = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                    val size = channel.size()
                    val head = read(channel, 0, minOf(size, HeadBytes))
                    of(head) ?: if (size > HeadBytes) of(read(channel, maxOf(HeadBytes, size - TailBytes), minOf(size - HeadBytes, TailBytes))) else null
                }
            }
        }.getOrNull()

        /** The label in [bytes] (part of a file), or null. */
        internal fun of(bytes: ByteArray): AiLabel? = when {
            indexOf(bytes, Made) >= 0 -> AiLabel.Made
            indexOf(bytes, Edited) >= 0 -> AiLabel.Edited
            else -> null
        }

        private fun read(channel: java.nio.channels.FileChannel, at: Long, count: Long): ByteArray {
            val buffer = ByteBuffer.allocate(count.toInt())
            var position = at
            while (buffer.hasRemaining()) {
                val n = channel.read(buffer, position)
                if (n <= 0) break
                position += n
            }
            return buffer.array().copyOf(buffer.position())
        }

        internal fun indexOf(bytes: ByteArray, pattern: ByteArray): Int {
            val first = pattern[0]
            val last = bytes.size - pattern.size
            var i = 0
            outer@ while (i <= last) {
                if (bytes[i] != first) { i++; continue }
                for (k in 1 until pattern.size) if (bytes[i + k] != pattern[k]) { i++; continue@outer }
                return i
            }
            return -1
        }

        // "compositeWithTrainedAlgorithmicMedia" has a capital T, so it never matches [Made].
        private val Made = "trainedAlgorithmicMedia".toByteArray()
        private val Edited = "compositeWithTrainedAlgorithmicMedia".toByteArray()
        private const val HeadBytes = 2L * 1024 * 1024
        private const val TailBytes = 1L * 1024 * 1024
    }
}
