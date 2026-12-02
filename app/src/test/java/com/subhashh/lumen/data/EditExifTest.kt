package com.subhashh.lumen.data

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What an edited copy takes from its original (7817066): the camera, lens, exposure, place and
 * who made it. Never the orientation (the pixels are upright now) or the picture's size.
 */
@RunWith(RobolectricTestRunner::class)
class EditExifTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun jpeg() = temp.newFile("p.jpg").apply {
        writeBytes(javaClass.classLoader!!.getResourceAsStream("edit/tiny.jpg")!!.readBytes())
    }

    @Test
    fun theNewTagsCarryOverToACopy() {
        val original = jpeg()
        val values = mapOf(
            ExifInterface.TAG_LENS_MODEL to "Pixel 9 back camera 6.9mm f/1.68",
            ExifInterface.TAG_LENS_MAKE to "Google",
            ExifInterface.TAG_ARTIST to "Mai",
            ExifInterface.TAG_COPYRIGHT to "© Mai 2026",
            ExifInterface.TAG_IMAGE_DESCRIPTION to "Sunrise",
            ExifInterface.TAG_GPS_IMG_DIRECTION to "123/1",
            ExifInterface.TAG_GPS_IMG_DIRECTION_REF to "T",
            ExifInterface.TAG_SUBSEC_TIME_ORIGINAL to "042",
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "+05:30",
            ExifInterface.TAG_EXPOSURE_TIME to "0.008",
            ExifInterface.TAG_FOCAL_LENGTH to "690/100",
        )
        ExifInterface(original).apply { values.forEach { (k, v) -> setAttribute(k, v) }; saveAttributes() }
        for (tag in values.keys) assertTrue("$tag isn't copied", tag in ImageExport.CopiedTags)

        val source = ExifInterface(original)
        val copy = temp.newFile("copy.jpg").apply { writeBytes(jpeg().readBytes()) }
        val out = ExifInterface(copy)
        for (tag in ImageExport.CopiedTags) source.getAttribute(tag)?.let { out.setAttribute(tag, it) }
        out.saveAttributes()
        val back = ExifInterface(copy)
        for ((tag, value) in values) assertEquals(tag, source.getAttribute(tag), back.getAttribute(tag))
    }

    @Test
    fun theOrientationAndSizeAreNeverCopied() {
        // An edit is saved upright and at its own size: copying these would turn or squash it.
        for (tag in listOf(
            ExifInterface.TAG_ORIENTATION, ExifInterface.TAG_IMAGE_WIDTH, ExifInterface.TAG_IMAGE_LENGTH,
            ExifInterface.TAG_PIXEL_X_DIMENSION, ExifInterface.TAG_PIXEL_Y_DIMENSION,
            ExifInterface.TAG_JPEG_INTERCHANGE_FORMAT, ExifInterface.TAG_JPEG_INTERCHANGE_FORMAT_LENGTH,
            ExifInterface.TAG_MAKER_NOTE,
        )) assertFalse("$tag is copied", tag in ImageExport.CopiedTags)
        assertEquals("a tag listed twice", ImageExport.CopiedTags.size, ImageExport.CopiedTags.toSet().size)
    }
}
