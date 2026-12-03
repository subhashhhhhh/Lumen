package com.subhashh.lumen.data.edit

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest

/** Sky masks (e444ba8): one model-mask texture for subjects and sky, and the pinned download. Plain JVM. */
class SkyMaskPlainTest {

    @Test
    fun subjectsAndSkyOfDifferentSizesShareTheLargerOneWithoutMovingOrSwapping() {
        // Subjects 4×4: left half. Sky 2×2: top row.
        val subjects = FloatArray(16) { if (it % 4 < 2) 1f else 0f }
        val sky = floatArrayOf(1f, 1f, 0f, 0f)
        val m = AiMasks.of(4 to subjects, 2 to sky)!!
        assertEquals(4, m.side)
        assertArrayEquals(subjects, m.subjects, 0f)
        // The sky, resized, is still the top and not the subjects.
        assertEquals(1f, m.sky(0.5f, 0.1f), 1e-5f)
        assertEquals(0f, m.sky(0.5f, 0.9f), 1e-5f)
        assertEquals(1f, m.subject(0.1f, 0.9f), 1e-5f)
        assertEquals(0f, m.subject(0.9f, 0.1f), 1e-5f)
        // Sizes the other way round.
        val n = AiMasks.of(2 to floatArrayOf(1f, 0f, 1f, 0f), 8 to FloatArray(64) { if (it < 32) 1f else 0f })!!
        assertEquals(8, n.side)
        assertEquals(1f, n.subject(0.05f, 0.5f), 1e-5f)
        assertEquals(0f, n.subject(0.95f, 0.5f), 1e-5f)
        assertEquals(1f, n.sky(0.5f, 0.05f), 1e-5f)
        assertEquals(0f, n.sky(0.5f, 0.95f), 1e-5f)
    }

    @Test
    fun eitherMayBeMissingAndThatOneCoversNothing() {
        val onlySky = AiMasks.of(null, 2 to floatArrayOf(1f, 1f, 1f, 1f))!!
        assertNull(onlySky.subjects)
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Background()), 0.5f, 0.5f, 1f, 1f, onlySky), 1e-6f)
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Subject(), inverted = true), 0.5f, 0.5f, 1f, 1f, onlySky), 1e-6f)
        assertEquals(1f, MaskUniforms.weight(EditMask(MaskArea.Sky), 0.5f, 0.5f, 1f, 1f, onlySky), 1e-6f)
        val onlySubjects = AiMasks.of(2 to floatArrayOf(1f, 1f, 1f, 1f), null)!!
        assertEquals(0f, MaskUniforms.weight(EditMask(MaskArea.Sky, inverted = true), 0.5f, 0.5f, 1f, 1f, onlySubjects), 1e-6f)
        assertNull(AiMasks.of(null, null))
    }

    @Test
    fun completeKnowsWhichModelMaskEachEditStillNeeds() {
        val sky = PhotoEdit(masks = listOf(EditMask(MaskArea.Sky)))
        val both = PhotoEdit(masks = listOf(EditMask(MaskArea.Sky), EditMask(MaskArea.Background())))
        val subjectsOnly = AiMasks(2, FloatArray(4))
        assertFalse(EditAiMasks.complete(subjectsOnly, sky))
        assertFalse(EditAiMasks.complete(subjectsOnly, both))
        assertTrue(EditAiMasks.complete(AiMasks(2, null, FloatArray(4)), sky))
        assertTrue(EditAiMasks.complete(null, PhotoEdit(masks = listOf(EditMask(MaskArea.Radial(0.5f, 0.5f, 0.1f, 0.1f))))))
        assertTrue(EditAiMasks.needed(sky))
    }

    private fun serve(body: ByteArray, code: Int = 200, block: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/m") { ex ->
            ex.sendResponseHeaders(code, if (code == 200) body.size.toLong() else -1)
            if (code == 200) ex.responseBody.use { it.write(body) } else ex.close()
        }
        server.start()
        try { block("http://127.0.0.1:${server.address.port}/m") } finally { server.stop(0) }
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun dir() = File.createTempFile("sky", "dl").apply { delete(); mkdirs(); deleteOnExit() }

    @Test
    fun aGoodDownloadIsKept() {
        val body = ByteArray(300_000) { (it * 31).toByte() }
        val target = File(dir(), "models/sky/sky.tflite")
        var last = 0f
        serve(body) { url -> runBlocking { PinnedDownload.fetch(url, target, sha(body), body.size.toLong()) { last = it } } }
        assertArrayEquals(body, target.readBytes())
        assertEquals(1f, last, 0f)
        assertFalse(File(target.path + ".part").exists())
    }

    @Test
    fun aWrongOrFailedDownloadLeavesNothingBehind() {
        val body = ByteArray(100_000) { it.toByte() }
        for ((code, hash) in listOf(200 to "0".repeat(64), 404 to sha(body), 500 to sha(body))) {
            val target = File(dir(), "sky.tflite")
            serve(body, code) { url ->
                val error = runCatching { runBlocking { PinnedDownload.fetch(url, target, hash, body.size.toLong()) {} } }.exceptionOrNull()
                assertTrue("$code: should fail", error != null)
            }
            assertFalse("$code: kept a file", target.exists())
            assertFalse("$code: left a part", File(target.path + ".part").exists())
        }
    }

    @Test(timeout = 30_000)
    fun aServerSendingFarMoreThanTheModelIsCutOff() {
        // A broken or hostile mirror (Settings → mirror) streaming endlessly: the download stops
        // just past the model's size, keeps nothing, and the server can't push 200 MB.
        val expected = 100_000L
        val sent = java.util.concurrent.atomic.AtomicLong()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/m") { ex ->
            ex.sendResponseHeaders(200, 0) // chunked, no length
            val chunk = ByteArray(64 * 1024)
            runCatching { ex.responseBody.use { out -> while (sent.get() < 200L shl 20) { out.write(chunk); sent.addAndGet(chunk.size.toLong()) } } }
        }
        server.executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        server.start()
        val target = File(dir(), "sky.tflite")
        val error = try {
            runCatching { runBlocking { PinnedDownload.fetch("http://127.0.0.1:${server.address.port}/m", target, sha(ByteArray(expected.toInt())), expected) {} } }.exceptionOrNull()
        } finally {
            Thread.sleep(500)
            server.stop(0)
        }
        assertTrue("should fail", error != null)
        assertFalse(target.exists())
        assertFalse(File(target.path + ".part").exists())
        // Socket buffers hold a few MB at most; endless streaming would reach 200 MB.
        assertTrue("server pushed ${sent.get() shr 20} MB", sent.get() < 32L shl 20)
    }
}
