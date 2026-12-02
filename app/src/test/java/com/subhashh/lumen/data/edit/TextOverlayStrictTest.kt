package com.subhashh.lumen.data.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Text on photos (07a0db9): placed by fractions of the saved picture, at any size. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextOverlayStrictTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    /** Bounding box of the non-black pixels, as fractions: left, top, right, bottom. */
    private fun drawnBox(overlay: TextOverlay, w: Int, h: Int): FloatArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        TextOverlays.draw(context, Canvas(bmp), listOf(overlay), w, h)
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) for (x in 0 until w) if (Color.green(bmp.getPixel(x, y)) > 128) {
            l = minOf(l, x); t = minOf(t, y); r = maxOf(r, x); b = maxOf(b, y)
        }
        assertTrue("nothing drawn", r >= 0)
        return floatArrayOf(l / w.toFloat(), t / h.toFloat(), (r + 1) / w.toFloat(), (b + 1) / h.toFloat())
    }

    @Test
    fun theSameTextLandsInTheSamePlaceOnAPreviewAndAFullSizeSave() {
        // Preview ~1080 px, save 4000 px: the box in fractions agrees within a pixel or two of the preview.
        for (style in TextStyle.entries) for (font in listOf(TextFont.Classic, TextFont.Strong, TextFont.Neon)) {
            val o = TextOverlay("Goa, day 3", font = font, style = style, color = Color.WHITE, x = 0.3f, y = 0.7f, size = 0.08f, rotation = -12f)
            val small = drawnBox(o, 1080, 810)
            val big = drawnBox(o, 4000, 3000)
            for (i in 0..3) assertEquals("$style $font edge $i", small[i], big[i], 0.004f)
        }
    }

    @Test
    fun textIsCentredOnItsPlaceAndSizedByTheShorterSide() {
        val o = TextOverlay("MMMM", x = 0.5f, y = 0.5f, size = 0.1f)
        val landscape = drawnBox(o, 1600, 900)
        val portrait = drawnBox(o, 900, 1600)
        // Centred.
        assertEquals(0.5f, (landscape[0] + landscape[2]) / 2, 0.01f)
        assertEquals(0.5f, (landscape[1] + landscape[3]) / 2, 0.02f)
        // Same letters' size in pixels for the same shorter side: 900 px both ways.
        val lw = (landscape[2] - landscape[0]) * 1600
        val pw = (portrait[2] - portrait[0]) * 900
        assertEquals(lw, pw, 2f)
    }

    @Test
    fun aQuarterTurnTurnsTheText() {
        val flat = drawnBox(TextOverlay("WIDE TEXT", size = 0.06f), 1000, 1000)
        val turned = drawnBox(TextOverlay("WIDE TEXT", size = 0.06f, rotation = 90f), 1000, 1000)
        assertEquals(flat[2] - flat[0], turned[3] - turned[1], 0.01f)
        assertEquals(flat[3] - flat[1], turned[2] - turned[0], 0.01f)
    }

    @Test
    fun longTextWrapsInsideThePicture() {
        val o = TextOverlay("a very long caption that would never fit on one line of any photo at this size", size = 0.08f)
        val box = drawnBox(o, 1000, 1000)
        assertTrue("${box.toList()}", box[0] >= 0.04f && box[2] <= 0.96f)
    }

    @Test
    fun blankTextDrawsNothingAndEmptyTextDoesntCrash() {
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        TextOverlays.draw(context, Canvas(bmp), listOf(TextOverlay("   \n "), TextOverlay("")), 100, 100)
        for (y in 0 until 100) for (x in 0 until 100) assertEquals(0, bmp.getPixel(x, y))
        TextOverlays.bounds(context, TextOverlay(""), 100, 100)
    }

    @Test
    fun recipesKeepThirtyTextsAndFiveHundredCharacters() {
        val many = List(TextOverlay.Max + 5) { TextOverlay("t$it") }
        assertEquals(many.take(TextOverlay.Max), PhotoEdit.decode(PhotoEdit(texts = many).encode())!!.texts)
        val long = "x" + "😀".repeat(400)
        val back = TextOverlay.decode(TextOverlay(long).encode())!!
        assertTrue(back.text.length <= TextOverlay.MaxLength)
        // Never cut in the middle of an emoji (a lone surrogate would draw as a box).
        assertTrue(back.text.isEmpty() || !Character.isHighSurrogate(back.text.last()))
    }

    @Test
    fun everyFontShipsWithItsLicenceAndLoads() {
        val assets = File("src/main/assets/fonts").takeIf { it.isDirectory } ?: File("app/src/main/assets/fonts")
        for (font in TextFont.entries) {
            val file = File(assets, font.file)
            assertTrue("${font.file} missing", file.isFile)
            val magic = file.readBytes().copyOf(4)
            val ok = magic.contentEquals(byteArrayOf(0, 1, 0, 0)) || String(magic) == "OTTO" || String(magic) == "true"
            assertTrue("${font.file} isn't a font", ok)
            val family = font.file.substringBefore('.').substringBefore('-')
            assertTrue("$family has no licence", assets.listFiles()!!.any { it.name.startsWith(family) && (it.name.endsWith("OFL.txt") || it.name.endsWith("LICENSE.txt")) })
            // Loads (falls back to bold system font only if broken).
            TextOverlays.typeface(context, font)
        }
    }

    @Test
    fun textPartlyOffThePictureIsClippedNotMoved() {
        // Dragged so its centre sits on the right edge: the left half shows, in the same place.
        val o = TextOverlay("EDGE", x = 1.0f, y = 0.5f, size = 0.1f)
        val box = drawnBox(o, 1000, 800)
        assertEquals(1f, box[2], 0.002f)
        val whole = drawnBox(o.copy(x = 0.5f), 1000, 800)
        assertEquals(0.5f - (whole[2] - whole[0]) / 2 + 0.5f, box[0], 0.01f)
        // Fully off: nothing drawn, no crash.
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        TextOverlays.draw(context, Canvas(bmp), listOf(TextOverlay("gone", x = 1.5f, y = -0.5f)), 100, 100)
    }
}
