package com.subhashh.lumen.ui.places

import androidx.compose.ui.geometry.Offset
import com.subhashh.lumen.data.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun whatIsUnderTheFingerIsWhatIsDrawnThere() {
        val state = GlobeState().apply { face(GeoPoint(25.0, 78.0)) }
        val (x, y, _) = GlobeView(state.latitude, state.longitude).project(GeoPoint(40.0, 100.0))
        val back = state.pointAt(Offset(x * 300f, y * 300f), 300f)!!
        assertEquals(40.0, back.latitude, 0.05)
        assertEquals(100.0, back.longitude, 0.05)
        assertNull(state.pointAt(Offset(301f, 0f), 300f))
    }

    @Test
    fun turningStopsAtNoDateLineAndStaysTurned() {
        val state = GlobeState().apply { face(GeoPoint(0.0, 170.0)) }
        state.turn(Offset(-150f, 0f), 300f)
        assertTrue(state.longitude < -160.0) // over the date line, not past 180
        state.turn(Offset(150f, 0f), 300f)
        assertEquals(170.0, state.longitude, 0.01)
        // Turned by hand: it no longer follows the photos.
        state.face(GeoPoint(0.0, 0.0))
        assertEquals(170.0, state.longitude, 0.01)
    }

    @Test
    fun zoomStaysWithinItsLimits() {
        val state = GlobeState()
        state.zoom(0.1f, Offset.Zero, 300f)
        assertEquals(1f, state.zoom, 0f)
        repeat(20) { state.zoom(3f, Offset.Zero, 300f) }
        assertEquals(GlobeState.MaxZoom, state.zoom, 0f)
    }

    @Test
    fun theFlightStartsOnTheSmallGlobeAndEndsFullScreen() {
        val small = GlobeSpot(Offset(200f, 1100f), 180f, 78f, 0f)
        val full = GlobeSpot(Offset(610f, 1139f), 503f, 137f, 1f)
        for ((t, spot) in listOf(0f to small, 1f to full)) {
            val at = between(small, full, t)
            assertEquals(spot.center.x, at.center.x, 0.01f)
            assertEquals(spot.center.y, at.center.y, 0.01f)
            assertEquals(spot.radius, at.radius, 0.01f)
            assertEquals(spot.pin, at.pin, 0.01f)
            assertEquals(spot.counts, at.counts, 0.001f)
        }
        // A spring's little overshoot stays a globe.
        assertTrue(between(small, full, -0.03f).radius > 0f)
        assertEquals(1f, between(small, full, 1.04f).counts, 0f)
    }
}
