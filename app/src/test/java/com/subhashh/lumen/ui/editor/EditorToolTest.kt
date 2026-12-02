package com.subhashh.lumen.ui.editor

import com.subhashh.lumen.data.edit.AdjustGroup
import com.subhashh.lumen.data.edit.Adjustment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The redesigned editor's tool bar (67bdd4a): every slider reachable from exactly one tool. */
class EditorToolTest {

    @Test
    fun everySliderIsInExactlyOneTool() {
        // Masks (afd2a05) repeats Light, Colour and Detail on purpose: those are the mask's own.
        assertEquals(com.subhashh.lumen.data.edit.MaskAdjustments, EditorTool.Masks.adjustments)
        val shown = EditorTool.entries.filter { it != EditorTool.Masks }.flatMap { it.adjustments }
        assertEquals("a slider in two tools", shown.size, shown.toSet().size)
        assertEquals("a slider with no tool", Adjustment.entries.toSet() - Adjustment.Brightness, shown.toSet())
    }

    @Test
    fun theSliderToolsAreTheGroupsInOrder() {
        for (group in AdjustGroup.entries) {
            val tool = EditorTool.entries.single { it.adjustments == group.adjustments }
            assertTrue("$tool has no sliders", tool.sliders)
        }
        for (tool in listOf(EditorTool.Crop, EditorTool.Curves, EditorTool.Filters)) assertFalse("$tool", tool.sliders)
        assertEquals(EditorTool.Crop, EditorTool.entries.first())
    }

    @Test
    fun everyToolHasItsOwnLabelAndIcon() {
        assertEquals(EditorTool.entries.size, EditorTool.entries.map { it.label }.toSet().size)
        assertEquals(EditorTool.entries.size, EditorTool.entries.map { it.icon }.toSet().size)
    }
}
