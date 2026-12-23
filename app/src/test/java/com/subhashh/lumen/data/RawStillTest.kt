package com.subhashh.lumen.data

import android.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Test

/** RAW photos come out of Android's decoder as the sensor saw them; what's left to turn. Plain JVM. */
class RawStillTest {

    @Test
    fun aPortraitDecodedOnItsSideIsTurned() {
        // The owner's DNG: 4080x3056, orientation 6.
        assertEquals(ExifInterface.ORIENTATION_ROTATE_90, RawStill.turnLeft(4080, 3056, ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals(ExifInterface.ORIENTATION_ROTATE_270, RawStill.turnLeft(6000, 4000, ExifInterface.ORIENTATION_ROTATE_270))
    }

    @Test
    fun aPortraitAlreadyUprightIsLeftAlone() {
        assertEquals(ExifInterface.ORIENTATION_NORMAL, RawStill.turnLeft(3056, 4080, ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals(ExifInterface.ORIENTATION_NORMAL, RawStill.turnLeft(4000, 6000, ExifInterface.ORIENTATION_ROTATE_270))
    }

    @Test
    fun landscapesKeepTheirOrientation() {
        assertEquals(ExifInterface.ORIENTATION_NORMAL, RawStill.turnLeft(6000, 4000, ExifInterface.ORIENTATION_NORMAL))
        assertEquals(ExifInterface.ORIENTATION_ROTATE_180, RawStill.turnLeft(6000, 4000, ExifInterface.ORIENTATION_ROTATE_180))
    }
}
