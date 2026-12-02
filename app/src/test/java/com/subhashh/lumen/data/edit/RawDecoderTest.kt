package com.subhashh.lumen.data.edit

import com.subhashh.lumen.data.media
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Camera RAW in the editor (c027d52): which files go to LibRaw, when it develops at half size, and
 * that a phone without the library falls back quietly. Plus the LGPL paperwork for libraw.so.
 */
@RunWith(RobolectricTestRunner::class)
class RawDecoderTest {

    @Test
    fun rawFilesAreKnownByTypeOrName() {
        for (mime in listOf("image/x-adobe-dng", "image/x-canon-cr2", "image/x-canon-cr3", "image/x-nikon-nef", "image/x-sony-arw",
            "image/x-fuji-raf", "image/x-panasonic-rw2", "image/x-olympus-orf", "image/x-pentax-pef", "image/x-samsung-srw", "image/x-dcraw")) {
            assertTrue(mime, RawDecoder.isRaw(mime, "photo"))
        }
        for (name in listOf("IMG_1.CR3", "a.dng", "b.Nef", "c.arw", "d.raf", "e.rw2", "f.orf", "PXL_2026.RAW-01.dng")) {
            assertTrue(name, RawDecoder.isRaw("application/octet-stream", name))
        }
    }

    @Test
    fun otherPicturesAreNotRaw() {
        for ((mime, name) in listOf(
            "image/jpeg" to "IMG_1.jpg", "image/heic" to "a.heic", "image/x-ms-bmp" to "b.bmp", "image/x-icon" to "c.ico",
            "image/png" to "dng", "image/jpeg" to "photo.dng.jpg", "image/webp" to "x.webp", "image/jxl" to "y.jxl",
            "image/x-portable-pixmap" to "z.ppm",
        )) assertFalse("$mime $name", RawDecoder.isRaw(mime, name))
    }

    @Test
    fun previewsDevelopAtHalfSizeAndSavesOnlyWhenMemoryIsShort() {
        val plenty = 8L shl 30
        // A 24 MP RAW for a 2048 px preview: half size (3000 px) is still bigger than needed.
        assertTrue(RawDecoder.halfSize(6000, 4000, 2048, plenty))
        // The same photo saved at full size, with room.
        assertFalse(RawDecoder.halfSize(6000, 4000, Int.MAX_VALUE, plenty))
        // At the edge: half of the long side exactly the size asked for is enough.
        assertTrue(RawDecoder.halfSize(4096, 3000, 2048, plenty))
        assertFalse(RawDecoder.halfSize(4094, 3000, 2048, plenty))
        // fe6a3f6: a full develop needs BytesPerPixel a pixel within half of free memory.
        val pixels = 6000L * 4000
        assertFalse(RawDecoder.halfSize(6000, 4000, Int.MAX_VALUE, pixels * RawDecoder.BytesPerPixel * 2))
        assertTrue(RawDecoder.halfSize(6000, 4000, Int.MAX_VALUE, pixels * RawDecoder.BytesPerPixel * 2 - 2))
        // The owner's case: a 20 MP RAW saves at full size on an 8 GB phone with ~3 GB free.
        assertFalse(RawDecoder.halfSize(5472, 3648, Int.MAX_VALUE, 3L shl 30))
    }

    @Test
    fun withoutTheLibraryRawFallsBackQuietly() {
        // No libraw.so on the test machine: the editor must get null (Android's decoder), never a crash.
        assertFalse(RawDecoder.available)
        val context = RuntimeEnvironment.getApplication()
        val raw = media(3, name = "IMG_3.dng", mimeType = "image/x-adobe-dng")
        assertNull(runBlocking { RawDecoder.decode(context, raw, 2048) })
        assertNull(runBlocking { RawDecoder.decode(context, media(4), 2048) })
    }

    // ---- LGPL paperwork ----

    private val app = listOf(File("."), File("app")).first { File(it, "src/main/res/values/strings.xml").isFile }
    private val repo = app.canonicalFile.parentFile

    @Test
    fun libRawIsCreditedWithItsExactSource() {
        val cmake = File(app, "src/main/cpp/CMakeLists.txt").readText()
        val url = Regex("URL (https://\\S+LibRaw\\S+\\.tar\\.gz)").find(cmake)!!.groupValues[1]
        val version = Regex("tags/([0-9.]+)\\.tar\\.gz").find(url)!!.groupValues[1]
        assertTrue("the download isn't checked", Regex("URL_HASH SHA256=[0-9a-f]{64}").containsMatchIn(cmake))
        val notice = File(repo, "NOTICE").readText()
        assertTrue("NOTICE doesn't name LibRaw $version", notice.contains("LibRaw $version"))
        assertTrue("NOTICE doesn't give the licence", notice.contains("Lesser General Public License 2.1"))
        assertTrue("NOTICE doesn't link the source that's built", notice.contains(url))
        val licenses = File(app, "src/main/java/com/subhashh/lumen/ui/settings/LicensesScreen.kt").readText()
        assertTrue("Licences screen doesn't credit LibRaw $version", licenses.contains("\"LibRaw $version\""))
        assertTrue("Licences screen doesn't link the source that's built", licenses.contains("\"$url\""))
        assertTrue(licenses.contains("LGPL 2.1"))
    }

    @Test
    fun libRawStaysItsOwnReplaceableLibrary() {
        val cmake = File(app, "src/main/cpp/CMakeLists.txt").readText()
        assertTrue("libraw must be a shared library", Regex("add_library\\(raw SHARED").containsMatchIn(cmake))
        assertFalse("LibRaw sources kept in the repository", File(app, "src/main/cpp").walkTopDown().any { it.name == "libraw.h" || it.name.startsWith("libraw_") })
        // Lumen's wrapper calls LibRaw only through its C interface.
        val wrapper = File(app, "src/main/cpp/lumen_raw.cpp").readText()
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//[^\n]*"), "")
        assertTrue(wrapper.contains("libraw/libraw.h") || wrapper.contains("libraw.h"))
        assertFalse("the wrapper uses LibRaw's C++ class", Regex("new\\s+LibRaw\\b|\\bLibRaw\\s*[*&]|\\bLibRaw\\s+\\w+\\s*[;(]").containsMatchIn(wrapper))
    }

    @Test
    fun theLgplTextAndCopyrightShipInTheApp() {
        // LGPL 2.1 §6: the library comes with a copy of the licence (5416064).
        val folder = File(app, "src/main/assets/licenses")
        val lgpl = File(folder, "LibRaw-LICENSE.LGPL.txt")
        val copyright = File(folder, "LibRaw-COPYRIGHT.txt")
        assertTrue(lgpl.readText().contains("GNU LESSER GENERAL PUBLIC LICENSE") && lgpl.readText().contains("Version 2.1"))
        assertTrue(lgpl.length() > 20_000)
        assertTrue(copyright.readText().contains("LibRaw LLC"))
        val notice = File(repo, "NOTICE").readText()
        assertTrue("NOTICE doesn't say where the LGPL text is", notice.contains(lgpl.name))
        assertTrue("NOTICE doesn't say where the copyright is", notice.contains(copyright.name))
    }
}
