package com.subhashh.lumen.data

import android.provider.MediaStore
import androidx.compose.ui.unit.dp
import com.subhashh.lumen.ui.components.settingsFitSplit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Albums know which storage they're on (#66), and Settings splits only with room for both panes (#61). */
@RunWith(RobolectricTestRunner::class)
class VolumesTest {

    @Test
    fun anAlbumOnTheCardIsToldFromItsNamesakeOnThePhone() {
        val phone = media(1, bucketId = 1)
        val card = media(2, bucketId = 2).copy(volume = "1234-5678")
        val albums = MediaCollections.folders(listOf(phone, card)).associateBy { it.cover?.id }
        assertEquals(albums[1L]?.relativePath, albums[2L]?.relativePath)
        assertEquals(MediaStore.VOLUME_EXTERNAL_PRIMARY, albums[1L]?.volume)
        assertEquals("1234-5678", albums[2L]?.volume)
    }

    @Test
    fun settingsSplitsOnlyWithRoomForBoth() {
        // The tablet in #61: about 660 dp upright, 108 dp of it the side bar.
        assertFalse(settingsFitSplit((660 - 108).dp))
        assertFalse(settingsFitSplit((800 - 108).dp))
        assertTrue(settingsFitSplit((1000 - 108).dp))
    }
}
