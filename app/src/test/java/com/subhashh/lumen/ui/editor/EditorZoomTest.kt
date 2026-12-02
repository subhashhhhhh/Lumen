package com.subhashh.lumen.ui.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** The editor's pinch and double-tap zoom (6c8593c, maths in 42fc01c). */
class EditorZoomTest {

    private val canvas = Size(1000f, 1600f)
    /** A landscape photo fitted across the canvas: narrower than it is tall. */
    private val fitted = Size(1000f, 750f)
    private val centre = Offset(500f, 800f)

    /** The photo point (in fitted pixels from its centre) shown at [screen]. */
    private fun EditorZoom.photoAt(screen: Offset) = (screen - centre - pan) / zoom

    private fun assertNear(want: Offset, got: Offset, what: String) {
        assertTrue("$what: $want vs $got", abs(want.x - got.x) < 0.01f && abs(want.y - got.y) < 0.01f)
    }

    /** True if the zoomed photo leaves a gap at an edge it's big enough to cover. */
    private fun EditorZoom.leavesAGap(): Boolean {
        val w = fitted.width * zoom
        val h = fitted.height * zoom
        val left = centre.x + pan.x - w / 2
        val top = centre.y + pan.y - h / 2
        val gapX = if (w >= canvas.width) left > 0.01f || left + w < canvas.width - 0.01f else abs(pan.x) > 0.01f
        val gapY = if (h >= canvas.height) top > 0.01f || top + h < canvas.height - 0.01f else abs(pan.y) > 0.01f
        return gapX || gapY
    }

    @Test
    fun thePointUnderTheFingersStaysUnderThem() {
        // Zoomed far enough that clamping doesn't come in, fingers near the middle.
        var z = EditorZoom(4f)
        val random = Random(1)
        repeat(200) {
            val focus = centre + Offset(random.nextFloat() * 200 - 100, random.nextFloat() * 200 - 100)
            val before = z.photoAt(focus)
            val next = z.step(focus, 0.9f + random.nextFloat() * 0.2f, Offset.Zero, fitted, canvas)
            if (next.zoom in 3f..5f) assertNear(before, next.photoAt(focus), "step $it")
            z = if (next.zoom in 3f..5f) next else EditorZoom(4f)
        }
    }

    @Test
    fun aDragMovesThePhotoWithTheFingers() {
        val z = EditorZoom(4f)
        val moved = z.step(centre, 1f, Offset(30f, -20f), fitted, canvas)
        assertEquals(4f, moved.zoom, 0f)
        assertNear(z.pan + Offset(30f, -20f), moved.pan, "pan")
    }

    @Test
    fun zoomStaysBetweenFitAndMax() {
        var z = EditorZoom()
        repeat(100) { z = z.step(centre, 1.5f, Offset.Zero, fitted, canvas) }
        assertEquals(EditorZoom.Max, z.zoom, 0f)
        repeat(100) { z = z.step(centre, 0.5f, Offset.Zero, fitted, canvas) }
        assertEquals(1f, z.zoom, 0f)
        assertTrue("fitted again but moved: $z", z.isFitted)
    }

    @Test
    fun theFittedPhotoCantBeDragged() {
        val z = EditorZoom().step(Offset(100f, 100f), 1f, Offset(300f, 300f), fitted, canvas)
        assertTrue("$z", z.isFitted)
    }

    @Test
    fun neverAGapThePhotoCouldFill() {
        val random = Random(2)
        var z = EditorZoom()
        repeat(2000) {
            val focus = Offset(random.nextFloat() * canvas.width, random.nextFloat() * canvas.height)
            z = z.step(focus, 0.8f + random.nextFloat() * 0.45f, Offset(random.nextFloat() * 400 - 200, random.nextFloat() * 400 - 200), fitted, canvas)
            assertTrue("gap at step $it: $z", !z.leavesAGap())
        }
    }

    @Test
    fun doubleTapZoomsInAroundTheTapAndBackOut() {
        val tap = centre + Offset(60f, -40f)
        val before = EditorZoom().photoAt(tap)
        val inside = EditorZoom().doubleTap(tap, fitted, canvas)
        assertEquals(EditorZoom.DoubleTap, inside.zoom, 0f)
        assertNear(before, inside.photoAt(tap), "tap point moved")
        assertTrue(!inside.leavesAGap())
        assertTrue("second double tap didn't fit it again", inside.doubleTap(tap, fitted, canvas).isFitted)
    }

    @Test
    fun doubleTapNearACornerStillLeavesNoGap() {
        val z = EditorZoom().doubleTap(Offset(2f, centre.y - fitted.height / 2 + 2f), fitted, canvas)
        assertTrue("$z", !z.leavesAGap())
        assertTrue("didn't move towards the corner: $z", z.pan.x > 0f)
    }
}
