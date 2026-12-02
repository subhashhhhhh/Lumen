package com.subhashh.lumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.StandardOpenOption
import java.nio.channels.FileChannel

class FragmentedMp4Test {
    private fun file(name: String) = File(javaClass.classLoader!!.getResource(name).toURI())

    @Test
    fun aFragmentedMp4WithNoLengthInItsHeaderGetsItFromItsFragments() {
        // ffmpeg -movflags frag_keyframe+empty_moov: 2 s of video and audio, moov says 0, no sidx or mehd.
        val ms = FileChannel.open(file("video/fragmented.mp4").toPath(), StandardOpenOption.READ).use { FragmentedMp4.durationMs(it) }
        assertTrue("$ms", ms != null && ms in 1_950..2_150)
    }

    @Test
    fun eachFragmentIsASeekPointInOrder() {
        val index = FileChannel.open(file("video/fragmented.mp4").toPath(), StandardOpenOption.READ).use { FragmentedMp4.index(it) }!!
        // A keyframe every 15 frames at 30 fps: a fragment about every 0.5 s.
        assertTrue("${index.offsets.size}", index.offsets.size in 3..6)
        assertEquals(0L, index.timesUs.first())
        for (i in 1 until index.offsets.size) {
            assertTrue(index.offsets[i] > index.offsets[i - 1])
            assertTrue(index.timesUs[i] > index.timesUs[i - 1])
        }
        assertTrue(index.timesUs.last() < index.durationMs * 1000)
    }

    @Test
    fun somethingElseHasNoLength() {
        val junk = File.createTempFile("junk", ".mp4").apply { writeBytes(ByteArray(64) { it.toByte() }); deleteOnExit() }
        assertNull(FileChannel.open(junk.toPath(), StandardOpenOption.READ).use { FragmentedMp4.durationMs(it) })
    }
}
