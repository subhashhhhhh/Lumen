package com.subhashh.lumen.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When a window gets the wide (tablet) layout (0b245e4). A phone on its side is wide but short:
 * with the wide layout the viewer's action column sat on the video controls (Discord, "collapsed
 * buttons (v0.6)"). Plain JVM: runs on the build server.
 */
class WideWindowRuleTest {

    private fun auto(w: Int, h: Int) = wideWindow(w.dp, h.dp, DeviceLayout.Auto)

    @Test
    fun aPhoneOnItsSideStaysAPhone() {
        // Common phones in landscape: about 850–950 dp wide, 360–430 dp tall.
        for ((w, h) in listOf(900 to 400, 915 to 412, 851 to 393, 960 to 430, 2000 to 479)) {
            assertFalse("${w}x$h got the tablet layout", auto(w, h))
        }
    }

    @Test
    fun tabletsFoldablesAndDesktopWindowsAreWide() {
        for ((w, h) in listOf(800 to 1200, 1280 to 800, 673 to 841, 1920 to 1080, 600 to 480)) {
            assertTrue("${w}x$h didn't get the tablet layout", auto(w, h))
        }
    }

    @Test
    fun theEdgesAreExact() {
        assertTrue(auto(600, 480))
        assertFalse("599 wide", auto(599, 1000))
        assertFalse("479 tall", auto(1000, 479))
        assertFalse("a phone upright", auto(411, 914))
    }

    @Test
    fun phoneIsNeverWide() {
        for ((w, h) in listOf(411 to 914, 900 to 400, 1280 to 800, 2560 to 1600)) {
            assertFalse("${w}x$h", wideWindow(w.dp, h.dp, DeviceLayout.Phone))
        }
    }

    @Test
    fun tabletIsWideWheneverThereIsRoomAcross() {
        assertTrue("a phone on its side, asked for", wideWindow(900.dp, 400.dp, DeviceLayout.Tablet))
        assertTrue(wideWindow(600.dp, 200.dp, DeviceLayout.Tablet))
        // Still not on an upright phone: there's no room for the side column.
        assertFalse(wideWindow(411.dp, 914.dp, DeviceLayout.Tablet))
        assertFalse(wideWindow(599.dp, 1000.dp, DeviceLayout.Tablet))
    }

    @Test
    fun automaticNeverGivesMoreThanTabletNorLessThanPhone() {
        for (w in 300..2600 step 37) for (h in 200..1800 step 41) {
            val a = auto(w, h)
            if (a) assertTrue("${w}x$h: Auto wide but Tablet not", wideWindow(w.dp, h.dp, DeviceLayout.Tablet))
        }
    }
}
