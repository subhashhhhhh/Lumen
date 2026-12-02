package com.subhashh.lumen.ui.editor

import androidx.compose.ui.geometry.Offset
import com.subhashh.lumen.data.edit.EditMask
import com.subhashh.lumen.data.edit.MaskArea
import com.subhashh.lumen.data.edit.MaskUniforms
import com.subhashh.lumen.data.edit.gl.Affine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The on-photo mask handles (afd2a05) against the maths that draws the mask. Plain JVM. */
class MaskHandlesTest {
    // A 4000×3000 photo shown 800×600, turned and moved so the screen isn't just a scale.
    private val w = 4000
    private val h = 3000
    private val toScreen = Affine().scaled(800.0, 600.0).rotated(90.0).translated(900.0, 100.0)
    private val toPhoto = toScreen.inverted()
    private val shapeX = 1f
    private val shapeY = 0.75f

    private fun screen(x: Float, y: Float) = Offset(toScreen.mapX(x.toDouble(), y.toDouble()).toFloat(), toScreen.mapY(x.toDouble(), y.toDouble()).toFloat())
    private fun photo(o: Offset) = toPhoto.mapX(o.x.toDouble(), o.y.toDouble()).toFloat() to toPhoto.mapY(o.x.toDouble(), o.y.toDouble()).toFloat()

    private fun assertSame(a: MaskArea.Radial, b: MaskArea.Radial) {
        assertEquals(a.x, b.x, 1e-4f); assertEquals(a.y, b.y, 1e-4f)
        assertEquals(a.width, b.width, 1e-4f); assertEquals(a.height, b.height, 1e-4f)
        assertEquals(((a.angle - b.angle) % 360f + 540f) % 360f - 180f, 0f, 1e-2f)
    }

    @Test
    fun grabbingAHandleWithoutMovingLeavesTheMaskWhereItWas() {
        val area = MaskArea.Radial(0.4f, 0.6f, 0.2f, 0.1f, angle = 30f, feather = 0.3f)
        for (handle in listOf(MaskHandles.Handle.Inside, MaskHandles.Handle.AxisX, MaskHandles.Handle.AxisY)) {
            // Find where that handle is on screen by grabbing around.
            val at = (0..800 step 2).flatMap { x -> (0..1000 step 2).map { y -> Offset(x.toFloat(), y.toFloat()) } }
                .firstOrNull { MaskHandles.grab(area, it, toScreen, w, h, 3f) == handle && handle != MaskHandles.Handle.Inside }
                ?: screen(area.x, area.y)
            val moved = MaskHandles.drag(area, handle, at, at, toPhoto, w, h) as MaskArea.Radial
            // At most the 3-pixel grab slack, which on an 800-pixel view is under 0.01.
            assertEquals(area.x, moved.x, 1e-4f); assertEquals(area.y, moved.y, 1e-4f)
            assertEquals("$handle width", area.width, moved.width, 0.01f)
            assertEquals("$handle height", area.height, moved.height, 0.01f)
        }
    }

    @Test
    fun theSizeHandleSitsOnTheMasksEdge() {
        // Drag the size handle to a spot: the mask's edge (where it has faded out) is there.
        val start = MaskArea.Radial(0.5f, 0.5f, 0.1f, 0.1f, feather = 0.4f)
        val target = screen(0.7f, 0.62f)
        val area = MaskHandles.drag(start, MaskHandles.Handle.AxisX, target, target, toPhoto, w, h) as MaskArea.Radial
        val mask = EditMask(area)
        val (px, py) = photo(target)
        assertEquals("at the handle", 0f, MaskUniforms.weight(mask, px, py, shapeX, shapeY, null), 0.02f)
        // Halfway from the centre to the handle: inside, untouched by the 40 % fade.
        val hx = (area.x + px) / 2; val hy = (area.y + py) / 2
        assertEquals("halfway", 1f, MaskUniforms.weight(mask, hx, hy, shapeX, shapeY, null), 1e-4f)
        // The other size handle: its edge too, at right angles.
        val other = MaskHandles.drag(area, MaskHandles.Handle.AxisY, screen(0.5f, 0.5f + 0.3f / shapeY), screen(0.5f, 0.5f), toPhoto, w, h) as MaskArea.Radial
        val angle = Math.toRadians(other.angle.toDouble())
        val ex = other.x - (Math.sin(angle) * other.height / shapeX).toFloat()
        val ey = other.y + (Math.cos(angle) * other.height / shapeY).toFloat()
        assertEquals("at the other handle", 0f, MaskUniforms.weight(EditMask(other), ex, ey, shapeX, shapeY, null), 0.02f)
        assertTrue(other.height > EditMask.MinSize)
    }

    @Test
    fun aSizeCanNeverReachZero() {
        val start = MaskArea.Radial(0.5f, 0.5f, 0.1f, 0.1f)
        val centre = screen(0.5f, 0.5f)
        for (handle in listOf(MaskHandles.Handle.AxisX, MaskHandles.Handle.AxisY)) {
            val a = MaskHandles.drag(start, handle, centre, centre, toPhoto, w, h) as MaskArea.Radial
            assertTrue("$handle $a", a.width >= EditMask.MinSize && a.height >= EditMask.MinSize)
            // And what it encodes comes back the same.
            assertEquals(EditMask(a), EditMask.decode(EditMask(a).encode()))
        }
    }

    @Test
    fun linearEndsLandWhereTheyAreDropped() {
        val start = MaskArea.Linear(0.5f, 0.1f, 0.5f, 0.4f)
        val dropFrom = screen(0.2f, 0.3f)
        val dropTo = screen(0.8f, 0.7f)
        var a = MaskHandles.drag(start, MaskHandles.Handle.From, dropFrom, screen(0.5f, 0.1f), toPhoto, w, h) as MaskArea.Linear
        a = MaskHandles.drag(a, MaskHandles.Handle.To, dropTo, screen(0.5f, 0.4f), toPhoto, w, h) as MaskArea.Linear
        assertEquals(0.2f, a.x0, 1e-4f); assertEquals(0.3f, a.y0, 1e-4f)
        assertEquals(0.8f, a.x1, 1e-4f); assertEquals(0.7f, a.y1, 1e-4f)
        val mask = EditMask(a)
        assertEquals(1f, MaskUniforms.weight(mask, 0.2f, 0.3f, shapeX, shapeY, null), 1e-4f)
        assertEquals(0f, MaskUniforms.weight(mask, 0.8f, 0.7f, shapeX, shapeY, null), 1e-4f)
        // Grabbing finds each end where it now is.
        assertEquals(MaskHandles.Handle.From, MaskHandles.grab(a, dropFrom, toScreen, w, h, 10f))
        assertEquals(MaskHandles.Handle.To, MaskHandles.grab(a, dropTo, toScreen, w, h, 10f))
    }
}
