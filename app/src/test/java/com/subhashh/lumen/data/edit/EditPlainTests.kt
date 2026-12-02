package com.subhashh.lumen.data.edit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Properties

/**
 * The plain parts of editor batch 0 (7817066): kept originals, an edit surviving the screen being
 * recreated, and what a saved edit must keep from its file. Plain JVM: runs on the build server.
 */
class EditPlainTests {

    @get:Rule
    val temp = TemporaryFolder()

    // ---- Kept originals (Revert) ----

    private fun contents(bytes: ByteArray) = temp.newFile().apply { writeBytes(bytes) }

    @Test
    fun theFirstOriginalIsKeptAndNeverOverwritten() {
        val folder = temp.newFolder("originals")
        val camera = ByteArray(4000) { it.toByte() }
        EditOriginals.keep(folder, 42, "jpg", contents(camera), mapOf("name" to "IMG_1.jpg"))
        // Edited again: the camera's picture is still the original, not the first edit.
        EditOriginals.keep(folder, 42, "jpg", contents(ByteArray(10) { 7 }), mapOf("name" to "IMG_1.jpg"))
        val kept = EditOriginals.original(folder, 42)!!
        assertEquals("42.jpg", kept.name)
        assertArrayEquals(camera, kept.readBytes())
    }

    @Test
    fun aHalfWrittenOriginalNeverCounts() {
        val folder = temp.newFolder("originals")
        File(folder, "42.jpg.part").writeBytes(ByteArray(10))
        assertNull(EditOriginals.original(folder, 42))
        // And keeping one afterwards still works.
        EditOriginals.keep(folder, 42, "jpg", contents(ByteArray(100) { 1 }), emptyMap())
        assertEquals(100L, EditOriginals.original(folder, 42)!!.length())
    }

    @Test
    fun originalsAreFoundByTheirOwnIdOnly() {
        val folder = temp.newFolder("originals")
        EditOriginals.keep(folder, 123, "jpg", contents(ByteArray(5)), emptyMap())
        assertNull("12 matched 123's original", EditOriginals.original(folder, 12))
        assertNull(EditOriginals.original(folder, 1234))
        assertTrue(EditOriginals.original(folder, 123) != null)
    }

    @Test
    fun theDetailsAreKeptBesideTheOriginal() {
        val folder = temp.newFolder("originals")
        val details = mapOf("name" to "IMG_1.jpg", "relativePath" to "DCIM/Camera/", "mimeType" to "image/jpeg", "takenAt" to "1700000000000")
        EditOriginals.keep(folder, 42, "jpg", contents(ByteArray(5)), details)
        val props = Properties().apply { File(folder, "42.properties").inputStream().use { load(it) } }
        for ((k, v) in details) assertEquals(k, v, props.getProperty(k))
        assertNull(EditOriginals.original(folder, 42)!!.name.takeIf { it.endsWith(".properties") })
    }

    // ---- An edit kept while Android recreates the screen ----

    @Test
    fun aPhotoEditComesBackWhole() {
        val edit = PhotoEdit(
            quarterTurns = 3, flipped = true, straighten = -12.5f,
            crop = CropRect(0.1f, 0.2f, 0.85f, 0.9f),
            adjustments = mapOf(Adjustment.Vignette to 0.4f) + Adjustment.entries.filter { it != Adjustment.Vignette }.take(2).associateWith { -0.3f },
            filter = PhotoFilter.Sepia,
        )
        assertEquals(edit, PhotoEdit.decode(edit.encode()))
        assertEquals(PhotoEdit(), PhotoEdit.decode(PhotoEdit().encode()))
        for (filter in PhotoFilter.entries) assertEquals(filter, PhotoEdit.decode(PhotoEdit(filter = filter).encode())!!.filter)
    }

    @Test
    fun aPhotoEditThatIsntOneDecodesToNothing() {
        for (text in listOf("", "garbage", "2|0|0|0|0,0,1,1|None|", "1|0|0|0|0,0,1|None|", "1|x|0|0|0,0,1,1|None|", "1|0|0|0|0,0,1,1|None|Nope=1")) {
            assertNull("\"$text\" decoded", PhotoEdit.decode(text))
        }
        // An unknown filter name (d5a3be4) opens the edit without a filter rather than losing it.
        assertEquals(PhotoFilter.None, PhotoEdit.decode("1|0|0|0|0,0,1,1|NoSuchFilter|")!!.filter)
    }

    @Test
    fun aDecodedPhotoEditIsWithinLimits() {
        val edit = PhotoEdit.decode("1|7|0|90|0,0,1,1|None|Vignette=-1")!!
        assertEquals(3, edit.quarterTurns)
        assertEquals(PhotoEdit.MaxStraighten, edit.straighten)
        assertEquals(0f, edit.adjustments[Adjustment.Vignette])
        assertEquals(1, PhotoEdit.decode("1|-3|0|0|0,0,1,1|None|")!!.quarterTurns)
    }

    @Test
    fun aVideoEditComesBackWhole() {
        for (edit in listOf(VideoEdit(), VideoEdit(startMs = 1500, endMs = 9000, muted = true, quarterTurns = 1), VideoEdit(startMs = 0, endMs = null, muted = false, quarterTurns = 2))) {
            assertEquals(edit, VideoEdit.decode(edit.encode()))
        }
        for (text in listOf("", "1|a|b|0|0", "2|0||0|0", "1|0||0")) assertNull("\"$text\"", VideoEdit.decode(text))
        assertEquals(0L, VideoEdit.decode("1|-50||0|5")!!.startMs)
        assertEquals(1, VideoEdit.decode("1|0||0|5")!!.quarterTurns)
    }

    // ---- What a saved edit keeps from the file ----

    private fun riff(vararg chunks: Pair<String, Int>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((fourcc, size) in chunks) {
            body.write(fourcc.toByteArray(Charsets.US_ASCII))
            body.write(byteArrayOf(size.toByte(), (size shr 8).toByte(), (size shr 16).toByte(), (size shr 24).toByte()))
            body.write(ByteArray(size + (size and 1)))
        }
        val b = body.toByteArray()
        val n = b.size + 4
        return "RIFF".toByteArray() + byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte()) + "WEBP".toByteArray() + b
    }

    private fun lossless(bytes: ByteArray) = EditFormats.isLosslessWebp(ByteArrayInputStream(bytes))

    @Test
    fun losslessWebpIsToldFromLossy() {
        assertTrue(lossless(riff("VP8L" to 20)))
        assertFalse(lossless(riff("VP8 " to 20)))
        assertTrue("extended, with an odd-sized ICC chunk first", lossless(riff("VP8X" to 10, "ICCP" to 7, "VP8L" to 20)))
        assertFalse("lossy with alpha", lossless(riff("VP8X" to 10, "ALPH" to 5, "VP8 " to 20)))
        assertFalse("animated", lossless(riff("VP8X" to 10, "ANIM" to 6, "ANMF" to 30)))
    }

    @Test
    fun notAWebpOrCutShortIsNotLossless() {
        assertFalse(lossless(ByteArray(0)))
        assertFalse(lossless("RIFF\u0000\u0000\u0000\u0000WAVEfmt ".toByteArray()))
        assertFalse(lossless(riff("VP8X" to 10, "ICCP" to 4000, "VP8L" to 20).copyOf(40)))
        assertFalse(lossless(riff("VP8L" to 20).copyOf(14)))
    }

    @Test
    fun xmpDescribingPartsTheEditDropsIsntCopied() {
        assertFalse(EditFormats.xmpCanCarryOver("""<x:xmpmeta><rdf:Description hdrgm:Version="1.0"/></x:xmpmeta>"""))
        assertFalse(EditFormats.xmpCanCarryOver("""<Container:Directory><rdf:Seq/></Container:Directory>"""))
        assertFalse(EditFormats.xmpCanCarryOver("""GCamera:MotionPhoto="1" GCamera:MotionPhotoVersion="1""""))
        assertFalse(EditFormats.xmpCanCarryOver("""GCamera:MicroVideo="1" GCamera:MicroVideoOffset="2000000""""))
        assertTrue(EditFormats.xmpCanCarryOver("""<x:xmpmeta><rdf:Description dc:title="Beach" xmp:Rating="5"/></x:xmpmeta>"""))
        assertTrue(EditFormats.xmpCanCarryOver(""))
    }
}
