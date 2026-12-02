package com.subhashh.lumen.data

import android.content.Context
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

/**
 * "How this was made" (07fe4ff): Content Credentials read from PNG, JPEG and WebP, with the signer,
 * and an IPTC label as the fallback. The files here are built by hand to the C2PA layout (JUMBF
 * boxes, CBOR assertions, a COSE signature with a DER certificate). The parser reads files from
 * anywhere, so it must also survive any bytes at all.
 */
@RunWith(RobolectricTestRunner::class)
class AiInfoTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val trained = "http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia"
    private val composite = "http://cv.iptc.org/newscodes/digitalsourcetype/compositeWithTrainedAlgorithmicMedia"

    // --- Building files ---

    private fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    private fun box(type: String, body: ByteArray) = be32(8 + body.size) + type.toByteArray(Charsets.ISO_8859_1) + body

    /** A JUMBF superbox labelled [label] holding [children]. */
    private fun jumb(label: String, vararg children: ByteArray): ByteArray {
        val description = ByteArray(16) + byteArrayOf(0x03) + label.toByteArray() + byteArrayOf(0)
        return box("jumb", box("jumd", description) + children.fold(ByteArray(0)) { a, c -> a + c })
    }

    /** Just enough CBOR to write: maps, lists, text, bytes, small and two-byte integers, tags. */
    private fun cbor(v: Any?): ByteArray = when (v) {
        is Int -> if (v < 24) byteArrayOf(v.toByte()) else byteArrayOf(0x18, v.toByte())
        is String -> v.toByteArray().let { head(3, it.size) + it }
        is ByteArray -> head(2, v.size) + v
        is List<*> -> v.fold(head(4, v.size)) { a, x -> a + cbor(x) }
        is Map<*, *> -> v.entries.fold(head(5, v.size)) { a, (k, x) -> a + cbor(k) + cbor(x) }
        is Pair<*, *> -> byteArrayOf((0xC0 or (v.first as Int)).toByte()) + cbor(v.second)
        null -> byteArrayOf(0xF6.toByte())
        else -> error("$v")
    }

    private fun head(major: Int, n: Int): ByteArray = when {
        n < 24 -> byteArrayOf(((major shl 5) or n).toByte())
        n < 256 -> byteArrayOf(((major shl 5) or 24).toByte(), n.toByte())
        else -> byteArrayOf(((major shl 5) or 25).toByte(), (n shr 8).toByte(), n.toByte())
    }

    private fun der(tag: Int, body: ByteArray): ByteArray = byteArrayOf(tag.toByte()) + when {
        body.size < 128 -> byteArrayOf(body.size.toByte())
        body.size < 256 -> byteArrayOf(0x81.toByte(), body.size.toByte())
        else -> byteArrayOf(0x82.toByte(), (body.size shr 8).toByte(), body.size.toByte())
    } + body

    /** A certificate whose subject has [organisation] (O) and/or [common] (CN). */
    private fun certificate(organisation: String?, common: String? = "Signer") : ByteArray {
        fun rdn(oid: Int, text: String) = der(0x31, der(0x30, der(0x06, byteArrayOf(0x55, 0x04, oid.toByte())) + der(0x0C, text.toByteArray())))
        val subject = der(0x30, (common?.let { rdn(0x03, it) } ?: ByteArray(0)) + (organisation?.let { rdn(0x0A, it) } ?: ByteArray(0)))
        val issuer = der(0x30, rdn(0x0A, "Some CA"))
        val tbs = der(0x30, der(0xA0, der(0x02, byteArrayOf(2))) + der(0x02, byteArrayOf(1)) + der(0x30, ByteArray(0)) + issuer + der(0x30, ByteArray(0)) + subject)
        return der(0x30, tbs + der(0x30, ByteArray(0)) + der(0x03, byteArrayOf(0)))
    }

    /** A manifest store: one manifest per entry of actions (name to digital source type), signed by [signer]'s certificate. */
    private fun store(vararg manifests: Pair<List<Pair<String, String?>>, ByteArray?>): ByteArray {
        val boxes = manifests.mapIndexed { n, (actions, cert) ->
            val list = actions.map { (name, source) -> if (source == null) mapOf("action" to name) else mapOf("action" to name, "digitalSourceType" to source) }
            val assertions = jumb("c2pa.assertions", jumb("c2pa.actions.v2", box("cbor", cbor(mapOf("actions" to list)))))
            val signature = cert?.let {
                // COSE_Sign1 (tag 18): protected header {33: x5chain}, unprotected {}, payload, signature.
                jumb("c2pa.signature", box("cbor", cbor(18 to listOf(cbor(mapOf(33 to listOf(it))), emptyMap<Any, Any>(), null, ByteArray(4)))))
            }
            jumb("urn:c2pa:manifest-$n", *listOfNotNull(assertions, signature).toTypedArray())
        }
        return jumb("c2pa", *boxes.toTypedArray())
    }

    private fun png(store: ByteArray, extra: ByteArray = ByteArray(0)): ByteArray {
        fun chunk(type: String, body: ByteArray) = be32(body.size) + type.toByteArray(Charsets.ISO_8859_1) + body + ByteArray(4)
        return byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10) +
            chunk("IHDR", ByteArray(13)) + chunk("caBX", store) + chunk("IDAT", extra) + chunk("IEND", ByteArray(0))
    }

    /** A JPEG with [store] split over APP11 segments of at most [part] bytes, written in [order]. */
    private fun jpeg(store: ByteArray, part: Int = 64, order: (List<ByteArray>) -> List<ByteArray> = { it }): ByteArray {
        val header = store.copyOfRange(0, 8)
        val pieces = ArrayList<ByteArray>()
        var at = 0
        var z = 1
        while (at < store.size) {
            val end = minOf(store.size, at + part)
            val body = (if (at == 0) ByteArray(0) else header) + store.copyOfRange(at, end)
            val payload = "JP".toByteArray() + byteArrayOf(0, 1) + be32(z++) + body
            val length = payload.size + 2
            pieces += byteArrayOf(0xFF.toByte(), 0xEB.toByte(), (length shr 8).toByte(), length.toByte()) + payload
            at = end
        }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        out.write(byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0, 4, 0, 0))
        order(pieces).forEach { out.write(it) }
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2))
        out.write(ByteArray(100))
        return out.toByteArray()
    }

    private fun webp(store: ByteArray): ByteArray {
        fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v ushr 24).toByte())
        val chunk = "C2PA".toByteArray() + le32(store.size) + store + (if (store.size % 2 == 1) byteArrayOf(0) else ByteArray(0))
        val vp8 = "VP8 ".toByteArray() + le32(10) + ByteArray(10)
        val body = "WEBP".toByteArray() + vp8 + chunk
        return "RIFF".toByteArray() + le32(body.size) + body
    }

    private fun read(bytes: ByteArray): AiInfo? =
        AiInfo.read(context, Uri.fromFile(File.createTempFile("aiinfo", ".bin", context.cacheDir).apply { writeBytes(bytes) }))

    // --- Content Credentials ---

    @Test
    fun aGeneratedPngWithItsSigner() {
        val info = read(png(store(listOf("c2pa.created" to trained) to certificate("Google LLC"))))!!
        assertEquals("Google LLC", info.made?.signer)
        assertNull(info.editedWithAi)
        assertTrue(info.credentials)
        assertTrue(info.isAi)
    }

    @Test
    fun theSignersNameFallsBackToItsCommonName() {
        val info = read(png(store(listOf("c2pa.created" to trained) to certificate(null, "Firefly Signer"))))!!
        assertEquals("Firefly Signer", info.made?.signer)
    }

    @Test
    fun unsignedStillSaysHowButNotWho() {
        val info = read(png(store(listOf("c2pa.created" to trained) to null)))!!
        assertNotNull(info.made)
        assertNull(info.made!!.signer)
    }

    @Test
    fun aPhotoEditedWithAiAndWithOtherTools() {
        val info = AiInfo.of(png(store(
            listOf("c2pa.created" to "http://cv.iptc.org/newscodes/digitalsourcetype/digitalCapture") to certificate("Samsung"),
            listOf("c2pa.edited" to composite, "c2pa.color_adjustments" to null, "c2pa.opened" to null) to certificate("Adobe Inc."),
        )))!!
        assertNull("a camera photo counted as made with AI", info.made)
        assertEquals("Adobe Inc.", info.editedWithAi?.signer)
        assertEquals("Adobe Inc.", info.editedOther?.signer)
        assertTrue(info.isAi)
    }

    @Test
    fun onlyNonAiEditsIsNoAiInfo() {
        val bytes = png(store(listOf("c2pa.opened" to null, "c2pa.cropped" to null) to certificate("Adobe Inc.")))
        val info = AiInfo.of(bytes)!!
        assertNotNull(info.editedOther)
        assertFalse(info.isAi)
        assertNull("a pill for a plain crop", read(bytes))
    }

    @Test
    fun aJpegsStoreAcrossSeveralSegmentsInAnyOrder() {
        val s = store(listOf("c2pa.created" to trained) to certificate("OpenAI"))
        assertTrue("the test store must span segments", s.size > 200)
        assertEquals("OpenAI", read(jpeg(s))?.made?.signer)
        assertEquals("OpenAI", read(jpeg(s) { it.reversed() })?.made?.signer)
    }

    @Test
    fun aWebp() {
        assertEquals("Google LLC", read(webp(store(listOf("c2pa.created" to trained) to certificate("Google LLC"))))?.made?.signer)
    }

    // --- IPTC, as before ---

    @Test
    fun anIptcLabelWithoutCredentials() {
        val xmp = "<x:xmpmeta><Iptc4xmpExt:DigitalSourceType>$trained</Iptc4xmpExt:DigitalSourceType></x:xmpmeta>".toByteArray()
        val info = read(byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + xmp + ByteArray(1000))!!
        assertNotNull(info.made)
        assertNull(info.made!!.signer)
        assertFalse(info.credentials)
        assertEquals(AiInfo(editedWithAi = AiInfo.Fact(null)), IptcLabel.of(composite.toByteArray()))
    }

    @Test
    fun anIptcLabelAcrossTheTwoMegabyteJoin() {
        val mb = 1024 * 1024
        val bytes = ByteArray(2 * mb + 500_000) { (it % 251).toByte() }
        val word = trained.length - "trainedAlgorithmicMedia".length
        trained.toByteArray().copyInto(bytes, 2 * mb - 10 - word)
        assertNotNull(read(bytes)?.made)
    }

    @Test
    fun aLabelAtTheEndOfABigFile() {
        val bytes = ByteArray(8 * 1024 * 1024) { (it % 251).toByte() }
        composite.toByteArray().copyInto(bytes, bytes.size - 500)
        assertNotNull(read(bytes)?.editedWithAi)
    }

    // --- Any bytes at all ---

    @Test(timeout = 60_000)
    fun brokenFilesNeverCrashOrHang() {
        val good = listOf(
            png(store(listOf("c2pa.created" to trained) to certificate("Google LLC"))),
            jpeg(store(listOf("c2pa.edited" to composite) to certificate("Adobe Inc."))),
            webp(store(listOf("c2pa.created" to trained) to certificate("OpenAI"))),
        )
        val random = Random(17)
        repeat(1500) { n ->
            val bytes = good[n % good.size].copyOf()
            when (n % 3) {
                0 -> repeat(1 + random.nextInt(8)) { bytes[random.nextInt(bytes.size)] = random.nextInt(256).toByte() }
                1 -> repeat(1 + random.nextInt(4)) { val at = 8 + random.nextInt(bytes.size - 12); be32(random.nextInt()).copyInto(bytes, at) }
                else -> Unit
            }
            val cut = if (n % 5 == 0) bytes.copyOf(random.nextInt(bytes.size)) else bytes
            runCatching { read(cut) }.onFailure { throw AssertionError("file $n threw", it) }
        }
    }

    @Test(timeout = 30_000)
    fun hostileShapesAreTurnedAway() {
        // An array that claims two billion items; a map that claims as many; deep nesting.
        val hugeArray = byteArrayOf(0x9A.toByte(), 0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        val hugeMap = byteArrayOf(0xBA.toByte(), 0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        val deepArrays = ByteArray(1_000_000) { 0x81.toByte() }
        for (cborBody in listOf(hugeArray, hugeMap, deepArrays)) {
            val s = jumb("c2pa", jumb("urn:m", jumb("c2pa.assertions", jumb("c2pa.actions", box("cbor", cborBody)))))
            assertNull(read(png(s)))
        }
        // Boxes inside boxes, 100,000 deep.
        val depth = 100_000
        val nested = ByteArray(8 * depth)
        for (j in 0 until depth) { be32(8 * (depth - j)).copyInto(nested, 8 * j); "jumb".toByteArray().copyInto(nested, 8 * j + 4) }
        assertNull(read(png(nested)))
    }
}
