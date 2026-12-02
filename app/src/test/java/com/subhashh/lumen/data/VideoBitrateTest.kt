package com.subhashh.lumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoBitrateTest {
    @Test
    fun aSensibleReportedBitrateIsKept() {
        assertEquals(8_000_000L, MediaDetailsLoader.sensibleBitrate(8_000_000L, 10_000_000L, 10_000L))
    }

    @Test
    fun anImpossibleOneIsWorkedOutFromSizeAndLength() {
        // A fragmented MP4 with no length in its header: Android reports Long.MAX_VALUE.
        assertEquals(8_000_000L, MediaDetailsLoader.sensibleBitrate(Long.MAX_VALUE, 10_000_000L, 10_000L))
        assertEquals(8_000_000L, MediaDetailsLoader.sensibleBitrate(0L, 10_000_000L, 10_000L))
    }

    @Test
    fun withoutALengthThereIsNoBitrate() {
        assertNull(MediaDetailsLoader.sensibleBitrate(Long.MAX_VALUE, 10_000_000L, 0L))
        assertNull(MediaDetailsLoader.sensibleBitrate(null, 0L, 10_000L))
    }
}
