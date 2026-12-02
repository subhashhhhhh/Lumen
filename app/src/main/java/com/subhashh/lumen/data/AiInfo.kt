package com.subhashh.lumen.data

import android.content.Context
import android.net.Uri
import java.io.FileInputStream
import java.nio.ByteBuffer

/**
 * What a file says about how it was made, from the labels AI tools write into it, shown like
 * Google Photos' "How this was made": made with AI, edited with AI tools, edited with other tools,
 * each with who said so (the organisation that signed the Content Credentials).
 *
 * Read from C2PA Content Credentials (PNG `caBX`, JPEG APP11, WebP `C2PA`) when the file has
 * them, with every manifest in its history; otherwise from IPTC's DigitalSourceType in XMP (no
 * signer). Only what the file itself says: a screenshot or a re-saved copy loses it, and a file
 * without one may still be AI-made. Signatures aren't checked.
 */
data class AiInfo(
    val made: Fact? = null,
    val editedWithAi: Fact? = null,
    val editedOther: Fact? = null,
    /** From Content Credentials (not a bare XMP label). */
    val credentials: Boolean = false,
) {
    /** One kind of change, and who said so ("Google LLC"), when the file is signed. */
    data class Fact(val signer: String?)

    /** Whether AI made or changed it: the viewer's pill and Details' section show only then. */
    val isAi: Boolean get() = made != null || editedWithAi != null

    companion object {
        /** [uri]'s AI info, or null when it says nothing about AI. Reads up to 3 MB of the file. */
        fun read(context: Context, uri: Uri): AiInfo? = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                    val size = channel.size()
                    val head = read(channel, 0, minOf(size, HeadBytes))
                    of(head) ?: if (size > HeadBytes) {
                        // Overlapping the head by a label's length, so one across the join is still found.
                        val from = maxOf(HeadBytes - Overlap, size - TailBytes)
                        IptcLabel.of(read(channel, from, size - from))
                    } else null
                }
            }
        }.getOrNull()?.takeIf { it.isAi }

        /** From the start of a file: its Content Credentials, else an IPTC label in it. */
        internal fun of(head: ByteArray): AiInfo? =
            ContentCredentials.store(head)?.let { runCatching { ContentCredentials.info(it) }.getOrNull() }
                ?: IptcLabel.of(head)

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

        private const val HeadBytes = 2L * 1024 * 1024
        private const val TailBytes = 1L * 1024 * 1024
        private const val Overlap = 64L
    }
}

/** IPTC's DigitalSourceType words anywhere in some bytes (XMP), without a signer. */
internal object IptcLabel {
    fun of(bytes: ByteArray): AiInfo? = when {
        indexOf(bytes, Made) >= 0 -> AiInfo(made = AiInfo.Fact(null))
        indexOf(bytes, Edited) >= 0 -> AiInfo(editedWithAi = AiInfo.Fact(null))
        else -> null
    }

    fun indexOf(bytes: ByteArray, pattern: ByteArray, from: Int = 0): Int {
        val first = pattern[0]
        val last = bytes.size - pattern.size
        var i = from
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
}

/**
 * Just enough of C2PA to say how a picture was made: finds the manifest store in the file, walks
 * its JUMBF boxes, reads each manifest's actions (CBOR) and its signer's organisation (the leaf
 * certificate's subject, DER). Signatures and hashes aren't checked.
 */
internal object ContentCredentials {

    /** The manifest store (a JUMBF superbox) in the start of a PNG, JPEG or WebP file; null if none. */
    fun store(file: ByteArray): ByteArray? = when {
        file.size > 8 && file[0] == 0x89.toByte() && file[1] == 'P'.code.toByte() -> png(file)
        file.size > 4 && file[0] == 0xFF.toByte() && file[1] == 0xD8.toByte() -> jpeg(file)
        file.size > 12 && String(file, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(file, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> webp(file)
        else -> null
    }

    private fun png(b: ByteArray): ByteArray? {
        var i = 8
        while (i + 8 <= b.size) {
            val length = int32(b, i)
            val type = String(b, i + 4, 4, Charsets.ISO_8859_1)
            if (length < 0 || i + 12 + length > b.size) return null
            if (type == "caBX") return b.copyOfRange(i + 8, i + 8 + length)
            if (type == "IEND") return null
            i += 12 + length
        }
        return null
    }

    /** JPEG: APP11 segments of JUMBF ("JP"), one box split over several in order; the box header repeats in each. */
    private fun jpeg(b: ByteArray): ByteArray? {
        var i = 2
        val parts = sortedMapOf<Long, ByteArray>()
        var instance = -1
        while (i + 4 <= b.size && b[i] == 0xFF.toByte()) {
            val marker = b[i + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) break
            val length = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            if (length < 2 || i + 2 + length > b.size) break
            if (marker == 0xEB && length > 16 && b[i + 4] == 'J'.code.toByte() && b[i + 5] == 'P'.code.toByte()) {
                val en = ((b[i + 6].toInt() and 0xFF) shl 8) or (b[i + 7].toInt() and 0xFF)
                val z = int32(b, i + 8).toLong() and 0xFFFFFFFFL
                if (instance < 0) instance = en
                if (en == instance) {
                    val start = i + 12
                    val end = i + 2 + length
                    parts[z] = b.copyOfRange(start, end)
                }
            }
            i += 2 + length
        }
        if (parts.isEmpty()) return null
        val out = java.io.ByteArrayOutputStream()
        // Every part after the lowest z repeats the box's 8-byte header (segments may come in any order).
        parts.values.forEachIndexed { k, p -> if (k == 0) out.write(p) else if (p.size > 8) out.write(p, 8, p.size - 8) }
        return out.toByteArray()
    }

    private fun webp(b: ByteArray): ByteArray? {
        var i = 12
        while (i + 8 <= b.size) {
            val type = String(b, i, 4, Charsets.ISO_8859_1)
            val length = (b[i + 4].toInt() and 0xFF) or ((b[i + 5].toInt() and 0xFF) shl 8) or ((b[i + 6].toInt() and 0xFF) shl 16) or ((b[i + 7].toInt() and 0xFF) shl 24)
            if (length < 0 || i + 8 + length > b.size) return null
            if (type == "C2PA") return b.copyOfRange(i + 8, i + 8 + length)
            i += 8 + length + (length and 1)
        }
        return null
    }

    /** A JUMBF box: its label (from its description box) and, for a superbox, its children; else its type and body. */
    class Box(val type: String, val label: String?, val body: ByteArray, val children: List<Box>)

    fun boxes(b: ByteArray, from: Int = 0, to: Int = b.size): List<Box> {
        val out = ArrayList<Box>()
        var i = from
        while (i + 8 <= to) {
            var size = int32(b, i).toLong() and 0xFFFFFFFFL
            val type = String(b, i + 4, 4, Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L) { size = long64(b, i + 8); header = 16 }
            if (size == 0L) size = (to - i).toLong()
            if (size < header || i + size > to) break
            val end = (i + size).toInt()
            if (type == "jumb") {
                val children = boxes(b, i + header, end)
                val label = children.firstOrNull { it.type == "jumd" }?.label
                out += Box(type, label, ByteArray(0), children.filter { it.type != "jumd" })
            } else if (type == "jumd") {
                // 16-byte type UUID, a toggles byte, then the label (null-terminated) when toggled on.
                val body = b.copyOfRange(i + header, end)
                val label = if (body.size > 17 && (body[16].toInt() and 0x02) != 0) {
                    val stop = (17 until body.size).firstOrNull { body[it] == 0.toByte() } ?: body.size
                    String(body, 17, stop - 17, Charsets.UTF_8)
                } else null
                out += Box(type, label, body, emptyList())
            } else {
                out += Box(type, null, b.copyOfRange(i + header, end), emptyList())
            }
            i = end
        }
        return out
    }

    /** How the picture was made, from every manifest in [store]. */
    fun info(store: ByteArray): AiInfo? {
        val root = boxes(store).firstOrNull { it.label == "c2pa" } ?: return null
        var made: AiInfo.Fact? = null
        var editedWithAi: AiInfo.Fact? = null
        var editedOther: AiInfo.Fact? = null
        for (manifest in root.children.filter { it.type == "jumb" }) {
            val signer = manifest.children.firstOrNull { it.label == "c2pa.signature" }?.let { signer(it) }
            val assertions = manifest.children.firstOrNull { it.label == "c2pa.assertions" } ?: continue
            for (assertion in assertions.children.filter { it.label?.startsWith("c2pa.actions") == true }) {
                val cbor = assertion.children.firstOrNull { it.type == "cbor" } ?: continue
                val actions = (Cbor.decode(cbor.body) as? Map<*, *>)?.get("actions") as? List<*> ?: continue
                for (action in actions.filterIsInstance<Map<*, *>>()) {
                    val name = action["action"] as? String ?: continue
                    val source = (action["digitalSourceType"] as? String).orEmpty()
                    val ai = source.endsWith("/trainedAlgorithmicMedia") || source.endsWith("/compositeWithTrainedAlgorithmicMedia")
                    val fact = AiInfo.Fact(signer)
                    when {
                        name == "c2pa.created" -> if (source.endsWith("/trainedAlgorithmicMedia")) made = made ?: fact
                        name in NotEdits -> Unit
                        ai -> editedWithAi = editedWithAi ?: fact
                        else -> editedOther = editedOther ?: fact
                    }
                }
            }
        }
        return AiInfo(made, editedWithAi, editedOther, credentials = true)
    }

    /** Actions that don't change the picture. */
    private val NotEdits = setOf("c2pa.opened", "c2pa.placed", "c2pa.published", "c2pa.repackaged", "c2pa.transcoded", "c2pa.removed")

    /** The signing certificate's organisation (or common name), from a manifest's COSE signature. */
    private fun signer(signature: Box): String? = runCatching {
        val cose = signature.children.firstOrNull { it.type == "cbor" }?.body ?: return null
        val sign1 = (Cbor.decode(cose) as? Cbor.Tagged)?.value as? List<*> ?: Cbor.decode(cose) as? List<*> ?: return null
        val protected = (sign1.getOrNull(0) as? ByteArray)?.let { Cbor.decode(it) as? Map<*, *> }
        val unprotected = sign1.getOrNull(1) as? Map<*, *>
        val chain = protected?.get(33L) ?: unprotected?.get(33L) ?: return null
        val leaf = (chain as? ByteArray) ?: (chain as? List<*>)?.firstOrNull() as? ByteArray ?: return null
        Der.subjectName(leaf)
    }.getOrNull()

    private fun int32(b: ByteArray, i: Int) =
        ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)

    private fun long64(b: ByteArray, i: Int): Long {
        var v = 0L
        for (k in 0 until 8) v = (v shl 8) or (b[i + k].toLong() and 0xFF)
        return v
    }
}

/** A small CBOR reader: maps, arrays, text, bytes, integers, tags, simple values and floats. */
internal object Cbor {
    class Tagged(val tag: Long, val value: Any?)

    fun decode(b: ByteArray): Any? = Reader(b).next()

    private class Reader(val b: ByteArray) {
        var i = 0

        fun next(): Any? {
            val initial = b[i++].toInt() and 0xFF
            val major = initial shr 5
            val info = initial and 31
            return when (major) {
                0 -> argument(info)
                1 -> -1 - argument(info)
                2 -> if (info == 31) chunks { it as ByteArray }.let { parts -> parts.fold(ByteArray(0)) { a, p -> a + p } } else bytes(argument(info).toInt())
                3 -> if (info == 31) chunks { it as String }.joinToString("") else String(bytes(argument(info).toInt()), Charsets.UTF_8)
                4 -> if (info == 31) chunks { it } else List(argument(info).toInt()) { next() }
                5 -> {
                    val map = LinkedHashMap<Any?, Any?>()
                    if (info == 31) {
                        while (b[i] != 0xFF.toByte()) { val k = next(); map[k] = next() }
                        i++
                    } else repeat(argument(info).toInt()) { val k = next(); map[k] = next() }
                    map
                }
                6 -> Tagged(argument(info), next())
                else -> when (info) {
                    20 -> false
                    21 -> true
                    22, 23 -> null
                    25 -> { i += 2; 0.0 }
                    26 -> java.lang.Float.intBitsToFloat(argument(26).toInt()).toDouble()
                    27 -> java.lang.Double.longBitsToDouble(argument(27))
                    else -> null
                }
            }
        }

        fun <T> chunks(cast: (Any?) -> T): List<T> {
            val out = ArrayList<T>()
            while (b[i] != 0xFF.toByte()) out += cast(next())
            i++
            return out
        }

        fun bytes(n: Int): ByteArray {
            require(n >= 0 && i + n <= b.size) { "CBOR runs past its end" }
            return b.copyOfRange(i, i + n).also { i += n }
        }

        fun argument(info: Int): Long = when {
            info < 24 -> info.toLong()
            info in 24..27 -> {
                val n = 1 shl (info - 24)
                var v = 0L
                repeat(n) { v = (v shl 8) or (b[i++].toLong() and 0xFF) }
                v
            }
            else -> error("Unsupported CBOR length")
        }
    }
}

/** Just enough DER to read an X.509 certificate's subject. */
internal object Der {
    /** The subject's organisation (O), else its common name (CN). */
    fun subjectName(certificate: ByteArray): String? {
        val cert = read(certificate, 0) ?: return null
        val tbs = children(certificate, cert).firstOrNull() ?: return null
        var fields = children(certificate, tbs)
        // An explicit version ([0]) comes first when present.
        if (fields.firstOrNull()?.tag == 0xA0) fields = fields.drop(1)
        // serial, signature algorithm, issuer, validity, subject
        val subject = fields.getOrNull(4) ?: return null
        var organisation: String? = null
        var common: String? = null
        for (set in children(certificate, subject)) for (pair in children(certificate, set)) {
            val (oid, value) = children(certificate, pair).takeIf { it.size >= 2 } ?: continue
            val id = certificate.copyOfRange(oid.start, oid.end)
            val text = when (value.tag) {
                0x0C, 0x13, 0x16 -> String(certificate, value.start, value.end - value.start, Charsets.UTF_8)
                else -> null
            } ?: continue
            if (id.contentEquals(Organisation)) organisation = text
            if (id.contentEquals(CommonName)) common = text
        }
        return organisation ?: common
    }

    class Tlv(val tag: Int, val start: Int, val end: Int)

    private fun read(b: ByteArray, at: Int): Tlv? {
        if (at + 2 > b.size) return null
        val tag = b[at].toInt() and 0xFF
        var i = at + 1
        var length = b[i++].toInt() and 0xFF
        if (length and 0x80 != 0) {
            val n = length and 0x7F
            if (n == 0 || n > 4) return null
            length = 0
            repeat(n) { length = (length shl 8) or (b[i++].toInt() and 0xFF) }
        }
        if (length < 0 || i + length > b.size) return null
        return Tlv(tag, i, i + length)
    }

    private fun children(b: ByteArray, parent: Tlv): List<Tlv> {
        val out = ArrayList<Tlv>()
        var i = parent.start
        while (i < parent.end) {
            val t = read(b, i) ?: break
            out += t
            i = t.end
        }
        return out
    }

    private val Organisation = byteArrayOf(0x55, 0x04, 0x0A)
    private val CommonName = byteArrayOf(0x55, 0x04, 0x03)
}
