package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Undo and redo in the editor (69d07c2): a drag is one step, a tap is one step, 100 at most. Plain JVM. */
class EditHistoryTest {

    private val window = EditHistory.MergeWindowMs

    @Test
    fun aNewHistoryHasNothingToUndoOrRedo() {
        val h = EditHistory.start("a")
        assertEquals("a", h.current)
        assertFalse(h.canUndo)
        assertFalse(h.canRedo)
        assertSame(h, h.undo())
        assertSame(h, h.redo())
    }

    @Test
    fun separateChangesAreSeparateSteps() {
        val h = EditHistory.start(0).record(1, 1000, false).record(2, 1001, false).record(3, 1002, false)
        assertEquals(listOf(0, 1, 2), h.past)
        assertEquals(2, h.undo().current)
        assertEquals(0, h.undo().undo().undo().current)
        assertFalse(h.undo().undo().undo().canUndo)
    }

    @Test
    fun aDragIsOneStep() {
        var h = EditHistory.start(0).record(5, 1000, false)
        for (i in 1..50) h = h.record(5 + i, 1000L + i * 16, true) // a slider, at 60 fps
        assertEquals(55, h.current)
        assertEquals(listOf(0, 5), h.past)
        assertEquals("undo takes back the whole drag", 5, h.undo().current)
    }

    @Test
    fun aPauseOfTheWindowOrMoreStartsANewStep() {
        val h = EditHistory.start(0)
            .record(1, 1000, true)
            .record(2, 1000 + window - 1, true) // joins
            .record(3, 1000 + window - 1 + window, true) // exactly the window: a new step
        assertEquals(listOf(0, 2), h.past)
        assertEquals(3, h.current)
    }

    @Test
    fun aTapAfterADragIsItsOwnStepAndADragAfterATapToo() {
        val h = EditHistory.start(0)
            .record(1, 1000, true)
            .record(2, 1010, false) // a tap (a filter) right after a drag
            .record(3, 1020, true) // a drag starting right after the tap
            .record(4, 1030, true)
        assertEquals(listOf(0, 1, 2), h.past)
        assertEquals(4, h.current)
    }

    @Test
    fun recordingTheSameValueChangesNothing() {
        val h = EditHistory.start(0).record(1, 1000, false)
        assertSame(h, h.record(1, 5000, false))
        assertSame(h, h.record(1, 1001, true))
        val withRedo = h.undo()
        assertSame("the same value cleared redo", withRedo, withRedo.record(0, 9000, false))
        assertTrue(withRedo.canRedo)
    }

    @Test
    fun undoAndRedoRoundTrip() {
        val h = EditHistory.start("a").record("b", 1, false).record("c", 2, false).record("d", 3, false)
        val back = h.undo().undo()
        assertEquals("b", back.current)
        assertEquals(listOf("c", "d"), back.future)
        val forth = back.redo().redo()
        assertEquals("d", forth.current)
        assertEquals(h.past, forth.past)
        assertFalse(forth.canRedo)
        assertSame(forth, forth.redo())
    }

    @Test
    fun aChangeAfterUndoClearsRedo() {
        val h = EditHistory.start(0).record(1, 1, false).record(2, 2, false).undo()
        assertTrue(h.canRedo)
        val changed = h.record(9, 3, false)
        assertFalse(changed.canRedo)
        assertEquals(listOf(0, 1), changed.past)
        assertEquals(1, changed.undo().current)
    }

    @Test
    fun aDragRightAfterAnUndoDoesntSwallowTheUndoneStep() {
        // Drag to 5, undo (back to 1), drag again at once: a new step, so Undo returns to 1.
        val h = EditHistory.start(0).record(1, 1000, false).record(5, 1010, true)
        val undone = h.undo()
        assertEquals(1, undone.current)
        val dragged = undone.record(7, 1020, true).record(8, 1030, true)
        assertEquals(listOf(0, 1), dragged.past)
        assertEquals(1, dragged.undo().current)
    }

    @Test
    fun aRedoThenDragStartsANewStep() {
        val h = EditHistory.start(0).record(1, 1000, true).record(2, 2000, false).undo().redo()
        val dragged = h.record(3, 2001, true)
        assertEquals(2, dragged.undo().current)
    }

    @Test
    fun atMostAHundredStepsAreKept() {
        var h = EditHistory.start(0)
        for (i in 1..250) h = h.record(i, i * 10_000L, false)
        assertEquals(EditHistory.MaxSteps, h.past.size)
        assertEquals(250, h.current)
        assertEquals("the oldest steps go first", (150 until 250).toList(), h.past)
        var u = h
        repeat(EditHistory.MaxSteps) { u = u.undo() }
        assertEquals(150, u.current)
        assertFalse(u.canUndo)
        // Redo all the way back.
        repeat(EditHistory.MaxSteps) { u = u.redo() }
        assertEquals(250, u.current)
    }
}
