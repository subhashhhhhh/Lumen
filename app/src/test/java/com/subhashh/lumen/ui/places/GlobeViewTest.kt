package com.subhashh.lumen.ui.places

import com.subhashh.lumen.data.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plain JVM: where points land on the globe. */
class GlobeViewTest {

    @Test
    fun centreIsInTheMiddleFacingTheViewer() {
        val (x, y, near) = GlobeView(GeoPoint(34.0, 5.0)).project(GeoPoint(34.0, 5.0))
        assertEquals(0f, x, 1e-3f)
        assertEquals(0f, y, 1e-3f)
        assertEquals(1f, near, 1e-3f)
    }

    @Test
    fun eastIsRightAndNorthIsUp() {
        val view = GlobeView(GeoPoint(0.0, 0.0))
        assertTrue(view.project(GeoPoint(0.0, 30.0)).first > 0f)
        assertTrue(view.project(GeoPoint(30.0, 0.0)).second < 0f)
    }

    @Test
    fun theFarSideFacesAway() {
        assertTrue(GlobeView(GeoPoint(0.0, 80.0)).project(GeoPoint(0.0, -100.0)).third < 0f)
        // Across the date line is still near.
        assertTrue(GlobeView(GeoPoint(0.0, 179.0)).project(GeoPoint(0.0, -179.0)).third > 0.99f)
    }
}
