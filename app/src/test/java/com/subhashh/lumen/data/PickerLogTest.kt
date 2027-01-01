package com.subhashh.lumen.data

import com.subhashh.lumen.data.picker.PickerLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickerLogTest {
    @Test
    fun onlyChangesAreNumbered() {
        val log = PickerLog()
        log.update(mapOf(1L to 10, 2L to 20))
        assertEquals(1, log.generation)
        assertNull(log.update(mapOf(1L to 10, 2L to 20)))
        assertEquals(1, log.generation)

        // One edited, one new.
        log.update(mapOf(1L to 11, 2L to 20, 3L to 30))
        assertEquals(setOf(1L, 3L), log.changedSince(1))
        assertEquals(setOf(1L, 2L, 3L), log.changedSince(0))
        assertEquals(emptySet<Long>(), log.changedSince(2))
    }

    @Test
    fun removedItemsAreReportedUntilTheyComeBack() {
        val log = PickerLog()
        log.update(mapOf(1L to 10, 2L to 20))
        log.update(mapOf(2L to 20))
        assertEquals(listOf(1L), log.goneSince(1))
        assertEquals(emptyList<Long>(), log.goneSince(2))

        // Out of the trash again: new to the picker, and no longer gone.
        log.update(mapOf(1L to 10, 2L to 20))
        assertEquals(emptyList<Long>(), log.goneSince(0))
        assertEquals(setOf(1L), log.changedSince(2))
    }
}
