package com.subhashh.lumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import kotlin.random.Random

/**
 * FragmentedMp4 (8188599) on the shapes ffmpeg and screen recorders write, and on files that
 * aren't what they claim. Fixtures made with ffmpeg 7 (lavfi testsrc + sine, 64×48, 10 fps, AAC):
 *  - frag-audio-longer: frag_keyframe+empty_moov, video 3 s, audio 5 s (ffprobe 5.023 s)
 *  - frag-mid-gop: empty_moov+default_base_moof, -frag_duration 0.3 s, so fragments start between keyframes (4.023 s)
 *  - frag-separate: frag_keyframe+empty_moov+separate_moof, one track per moof (4.023 s)
 *  - plain: +faststart, not fragmented (2.0 s)
 */
class FragmentedMp4StrictTest {
    private fun resource(name: String) = File(javaClass.classLoader!!.getResource(name).toURI())
    private fun index(file: File) = FileChannel.open(file.toPath(), StandardOpenOption.READ).use { FragmentedMp4.index(it) }
    private fun index(bytes: ByteArray): FragmentedMp4.Index? {
        val f = File.createTempFile("frag", ".mp4").apply { writeBytes(bytes); deleteOnExit() }
        return try { index(f) } finally { f.delete() }
    }

    private fun assertOrdered(i: FragmentedMp4.Index, what: String) {
        assertEquals(what, i.offsets.size, i.timesUs.size)
        for (k in 1 until i.offsets.size) {
            assertTrue("$what: offsets ${i.offsets.toList()}", i.offsets[k] > i.offsets[k - 1])
            assertTrue("$what: times ${i.timesUs.toList()}", i.timesUs[k] > i.timesUs[k - 1])
        }
        assertTrue(what, i.timesUs.first() >= 0)
        assertTrue(what, i.timesUs.last() < i.durationMs * 1000)
    }

    @Test
    fun theLongestTrackSetsTheLengthEvenWhenItIsTheAudio() {
        val i = index(resource("video/frag-audio-longer.mp4"))!!
        assertTrue("${i.durationMs}", i.durationMs in 4_950..5_100)
        assertOrdered(i, "audio longer")
    }

    @Test
    fun fragmentsThatStartBetweenKeyframesStillAddUp() {
        val i = index(resource("video/frag-mid-gop.mp4"))!!
        assertTrue("${i.durationMs}", i.durationMs in 3_950..4_100)
        assertOrdered(i, "mid gop")
        // A fragment every 0.3 s or so.
        assertTrue("${i.offsets.size}", i.offsets.size >= 10)
    }

    @Test
    fun oneTrackPerFragmentGivesOneSeekPointPerMoment() {
        val i = index(resource("video/frag-separate.mp4"))!!
        assertTrue("${i.durationMs}", i.durationMs in 3_950..4_100)
        assertOrdered(i, "separate")
    }

    @Test
    fun aNormalMp4IsLeftToAndroid() {
        assertNull(index(resource("video/plain.mp4")))
    }

    @Test
    fun aFileCutShortGivesWhatItHasWithoutThrowing() {
        val full = resource("video/frag-audio-longer.mp4").readBytes()
        val whole = index(full)!!
        for (cut in listOf(0.2, 0.5, 0.8, 0.95)) {
            val i = index(full.copyOf((full.size * cut).toInt()))
            if (i != null) {
                assertTrue("cut $cut: ${i.durationMs}", i.durationMs in 1..whole.durationMs)
                assertOrdered(i, "cut $cut")
            }
        }
    }

    private fun box(type: String, body: ByteArray, size: Long? = null): ByteArray {
        val b = ByteBuffer.allocate(8 + body.size).order(ByteOrder.BIG_ENDIAN)
        b.putInt((size ?: (8L + body.size)).toInt()); b.put(type.toByteArray()); b.put(body)
        return b.array()
    }

    @Test
    fun aBoxClaimingGigabytesIsNotRead() {
        // moov says 3 GB in a 1 KB file: no 3 GB allocation, no length.
        val head = box("ftyp", "iso5\u0000\u0000\u0000\u0000".toByteArray())
        val start = System.nanoTime()
        assertNull(index(head + box("moov", ByteArray(1000), size = 3_000_000_000L)))
        assertNull(index(head + box("moof", ByteArray(1000), size = 3_000_000_000L)))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2_000)
    }

    @Test
    fun aRunClaimingBillionsOfSamplesEndsQuickly() {
        // Take a real file and set the first video trun's sample count to 0xFFFFFFFF.
        val bytes = resource("video/frag-audio-longer.mp4").readBytes()
        val at = String(bytes, Charsets.ISO_8859_1).indexOf("trun")
        assertTrue(at > 0)
        ByteBuffer.wrap(bytes).putInt(at + 8, -1)
        val start = System.nanoTime()
        val i = index(bytes)
        assertTrue("took ${(System.nanoTime() - start) / 1_000_000} ms", (System.nanoTime() - start) / 1_000_000 < 2_000)
        if (i != null) assertTrue(i.durationMs > 0)
    }

    @Test(timeout = 60_000)
    fun anyBytesAtAllNeitherThrowNorHang() {
        val seeds = listOf("video/frag-audio-longer.mp4", "video/frag-mid-gop.mp4", "video/frag-separate.mp4").map { resource(it).readBytes() }
        val random = Random(20261202)
        repeat(600) { n ->
            val bytes = seeds[n % seeds.size].copyOf()
            repeat(1 + random.nextInt(12)) {
                val p = random.nextInt(minOf(bytes.size, 4_000))
                bytes[p] = random.nextInt(256).toByte()
            }
            val i = index(bytes)
            if (i != null) {
                assertTrue("fuzz $n: ${i.durationMs}", i.durationMs >= 0)
                assertEquals(i.offsets.size, i.timesUs.size)
            }
        }
    }
}
