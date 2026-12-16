package com.subhashh.lumen.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** 0.5.1: squares behind see-through pictures (#27), metadata editing (#9), and the new settings. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ZeroFiveOneTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()
    private val raw = context.getSharedPreferences("lumen", Context.MODE_PRIVATE)

    // --- See-through pictures (#27) ---

    @Test
    fun onlyPicturesThatCanBeSeeThroughCount() {
        assertTrue(SeeThrough.possible(media(1, name = "sig.png", mimeType = "image/png", relativePath = "Download/")))
        assertTrue(SeeThrough.possible(media(2, name = "s.webp", mimeType = "image/webp")))
        assertFalse(SeeThrough.possible(media(3, name = "a.jpg", mimeType = "image/jpeg")))
        assertFalse(SeeThrough.possible(media(4, name = "v.mp4")))
        // Screenshots are PNGs that are never see-through.
        assertFalse(SeeThrough.possible(media(5, name = "Screenshot_1.png", mimeType = "image/png", relativePath = "Pictures/Screenshots/")))
        // Camera photos: checking each would decode the whole photo for its grid cell.
        assertFalse(SeeThrough.possible(media(6, name = "IMG_1.heic", mimeType = "image/heic")))
    }

    @Test
    fun onlyRealSeeThroughPixelsKeepTransparency() {
        val bitmap = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        assertTrue(bitmap.hasAlpha())
        assertFalse(SeeThrough.any(bitmap))
        bitmap.setPixel(39, 29, Color.TRANSPARENT)
        assertTrue(SeeThrough.any(bitmap))
    }

    // --- All Metadata editing (#9) ---

    @Test
    fun onlyFilesExifCanBeSavedIntoAreEditable() {
        assertTrue(AllMetadata.editable(media(1, name = "a.jpg")))
        assertTrue(AllMetadata.editable(media(2, name = "a.png", mimeType = "image/png")))
        assertTrue(AllMetadata.editable(media(3, name = "a.webp", mimeType = "image/webp")))
        assertFalse(AllMetadata.editable(media(4, name = "a.heic", mimeType = "image/heic")))
        assertFalse(AllMetadata.editable(media(5, name = "a.gif", mimeType = "image/gif")))
        assertFalse(AllMetadata.editable(media(6, name = "a.dng", mimeType = "image/x-adobe-dng")))
        assertFalse(AllMetadata.editable(media(7, name = "a.jxl", mimeType = "image/jxl")))
        assertFalse(AllMetadata.editable(media(8, name = "v.mp4")))
    }

    // --- New settings ---

    @Test
    fun newSettingsStartAsBefore() {
        raw.edit().clear().commit()
        val prefs = LumenPrefs(context)
        // Updating to 0.5.1 must not stop any indexing step or move downloads elsewhere.
        assertTrue(prefs.indexSearch)
        assertTrue(prefs.indexText)
        assertTrue(prefs.indexVideoText)
        assertTrue(prefs.indexFaces)
        assertFalse(prefs.modelMirror)
        assertEquals(MapStyle.MatchApp, prefs.mapStyle)
        assertEquals(emptySet<String>(), prefs.shownFolders)
        assertFalse(prefs.discordAsked)
    }

    @Test
    fun mapStyleFollowsTheAppOnlyWhenAskedTo() {
        assertTrue(MapStyle.MatchApp.dark(appDark = true))
        assertFalse(MapStyle.MatchApp.dark(appDark = false))
        assertFalse(MapStyle.Light.dark(appDark = true))
        assertTrue(MapStyle.Dark.dark(appDark = false))
        raw.edit().clear().putString("map_style", "Sepia").commit()
        assertEquals(MapStyle.MatchApp, LumenPrefs(context).mapStyle)
    }

    @Test
    fun exclusionsAreBothListsTogether() {
        raw.edit().clear().commit()
        val prefs = LumenPrefs(context)
        prefs.excludedFolders = setOf("Download/")
        prefs.shownFolders = setOf("Download/Telegram/")
        val rules = LumenPrefs(context).exclusions
        assertTrue(rules.covers("Download/Other/"))
        assertFalse(rules.covers("Download/Telegram/"))
    }

    @Test
    fun shownFoldersAndTheNewSwitchesSurviveABackup() {
        raw.edit().clear().commit()
        val prefs = LumenPrefs(context)
        prefs.excludedFolders = setOf("Download/")
        prefs.shownFolders = setOf("Download/Telegram/", "Download/Ünïcode Folder/")
        prefs.indexFaces = false
        prefs.modelMirror = true
        prefs.mapStyle = MapStyle.Light
        val file = temp.newFile("backup.json")
        assertTrue(runBlocking { SettingsBackup.export(context, emptyList(), Uri.fromFile(file)) })

        raw.edit().clear().commit()
        runBlocking { SettingsBackup.import(context, Uri.fromFile(file)) }
        val back = LumenPrefs(context)
        assertEquals(setOf("Download/Telegram/", "Download/Ünïcode Folder/"), back.shownFolders)
        assertFalse(back.indexFaces)
        assertTrue(back.modelMirror)
        assertEquals(MapStyle.Light, back.mapStyle)
        assertFalse(back.exclusions.covers("Download/Telegram/"))
    }
}
