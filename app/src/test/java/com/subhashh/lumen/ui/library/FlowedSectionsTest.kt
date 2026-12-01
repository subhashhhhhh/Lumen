package com.subhashh.lumen.ui.library

import android.content.Context
import com.subhashh.lumen.ai.Person
import com.subhashh.lumen.data.MediaItem
import com.subhashh.lumen.data.media
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * A flowing grid's index mapping (9c82288). The viewer (where to fly back to), Years / Months
 * jumps and "open at the newest" think in item indexes; the flowed grid has its own, with label
 * rows mixed in. Every photo must be found where the mapping says, or the viewer returns to the
 * wrong cell and jumps land on the wrong month.
 */
@RunWith(RobolectricTestRunner::class)
class FlowedSectionsTest {

    private val context: Context = RuntimeEnvironment.getApplication()

    /** Photos over [days] days (several per day for some), oldest first, at random shapes. */
    private fun library(seed: Int, days: Int): List<MediaItem> {
        val random = Random(seed)
        val day0 = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(400)
        var id = 1L
        return (0 until days).flatMap { d ->
            List(1 + if (random.nextInt(3) == 0) random.nextInt(25) else random.nextInt(2)) { k ->
                media(id++, takenAt = day0 + TimeUnit.DAYS.toMillis(d.toLong()) + k * 60_000L)
                    .copy(width = 500 + random.nextInt(4000), height = 500 + random.nextInt(4000))
            }
        }
    }

    /** The lines LazyVerticalGrid draws: greedy by span; returns each line's entry indexes. */
    private fun lines(spans: IntArray): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        var line = ArrayList<Int>()
        var used = 0
        spans.forEachIndexed { i, s ->
            if (used + s > MosaicUnits) { out += line; line = ArrayList(); used = 0 }
            line += i
            used += s
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    private fun check(items: List<MediaItem>, mode: SectionMode, columns: Int) {
        val flowed = GridSections.of(context, items, mode).flowed(columns)
        val flow = flowed.flow!!
        val where = "$mode × $columns"
        assertEquals(where, flowed.entries.size, flow.spans.size)
        assertEquals(where, flowed.entries.size, flow.leads.size)
        assertEquals(where, flowed.entries.size, flow.heights.size)
        // Every photo once, in order, keeping its item index.
        val cells = flowed.entries.filterIsInstance<GridEntry.Cell>()
        assertEquals(where, items.map { it.id }, cells.map { it.item.id })
        assertEquals(where, items.indices.toList(), cells.map { it.itemIndex })
        // The mapping finds each photo where it is, and itemAt agrees.
        items.indices.forEach { i ->
            val g = flowed.gridIndexOf(i)
            val entry = flowed.entries[g]
            assertTrue("$where item $i → $g is $entry", entry is GridEntry.Cell && entry.itemIndex == i)
            assertEquals("$where itemAt($g)", items[i].id, flowed.itemAt(g)?.id)
        }
        // A label row stands alone on its line, before the photos of its row; itemAt on it gives
        // that row's first photo.
        val lines = lines(flow.spans)
        lines.forEach { line ->
            val kinds = line.map { flowed.entries[it] }
            if (kinds.any { it is GridEntry.Labels }) {
                assertEquals("$where: labels share a line", 1, line.size)
                val next = flowed.entries.getOrNull(line[0] + 1)
                assertTrue("$where: labels not followed by a photo", next is GridEntry.Cell)
                assertEquals(where, (next as GridEntry.Cell).item.id, flowed.itemAt(line[0])?.id)
            } else {
                assertEquals("$where: one height per line", 1, line.map { flow.heights[it] }.distinct().size)
            }
        }
        // Only the grid's last line may be short.
        lines.dropLast(1).forEach { line -> assertEquals("$where: a short line mid-grid", MosaicUnits, line.sumOf { flow.spans[it] }) }
        // Each header of the sectioned grid becomes exactly one label, in order.
        val headers = GridSections.of(context, items, mode).entries.filterIsInstance<GridEntry.Header>().map { it.label }
        val placed = flowed.entries.filterIsInstance<GridEntry.Labels>().flatMap { it.labels.map { p -> p.text } }
        assertEquals(where, headers, placed)
    }

    @Test
    fun theMappingHoldsByDayAndByMonth() {
        for (seed in 0 until 40) {
            val items = library(seed, 1 + seed * 3)
            check(items, SectionMode.Days, 3 + seed % 12)
            check(items, SectionMode.Months, 3 + seed % 12)
        }
    }

    @Test
    fun withoutDatesThereAreNoLabelRows() {
        val items = library(7, 30)
        val flowed = GridSections.of(context, items, SectionMode.None).flowed(8)
        assertTrue(flowed.entries.none { it is GridEntry.Labels })
        items.indices.forEach { assertEquals(items[it].id, flowed.itemAt(flowed.gridIndexOf(it))?.id) }
    }

    @Test
    fun anEmptyLibraryFlowsToNothing() {
        val flowed = GridSections.of(context, emptyList(), SectionMode.Days).flowed(8)
        assertTrue(flowed.entries.isEmpty())
        assertEquals(null, flowed.itemAt(0))
    }

    @Test
    fun flowingTwiceKeepsTheDates() {
        val items = library(11, 20)
        val once = GridSections.of(context, items, SectionMode.Days).flowed(6)
        val twice = once.flowed(6)
        assertEquals(once.entries, twice.entries)
        assertTrue(twice.entries.any { it is GridEntry.Labels })
        items.indices.forEach { assertEquals(items[it].id, twice.itemAt(twice.gridIndexOf(it))?.id) }
    }

    // ---- together() ----

    private fun person(id: Long, name: String?, mediaIds: Set<Long>, hidden: Boolean = false) = Person(
        id = id, name = name, hidden = hidden, mediaIds = mediaIds, faceCount = mediaIds.size,
        coverMediaId = mediaIds.firstOrNull() ?: 0, coverBox = listOf(0f, 0f, 1f, 1f), coverFaceId = id, coverInVideo = false,
    )

    @Test
    fun togetherIsTheNamedPeopleInThesePhotosMostSharedFirst() {
        val photos = (1L..10L).map { media(it) }
        val me = person(1, "Mai", (1L..10L).toSet())
        val daniel = person(2, "Daniel", setOf(1, 2, 3))
        val sofia = person(3, "Sofia", setOf(4, 5, 6, 7, 8))
        val stranger = person(4, null, setOf(1, 2, 3, 4, 5, 6, 7, 8, 9)) // unnamed
        val elsewhere = person(5, "Ananya", setOf(50, 51)) // not in these photos
        val people = listOf(me, daniel, sofia, stranger, elsewhere).map { it to media(it.id + 100) }
        val result = together(photos, people, me).map { it.first.name }
        assertEquals(listOf("Sofia", "Daniel"), result)
    }

    @Test
    fun hiddenPeopleNeverAppearBecauseTheyreNotInPeople() {
        // The caller passes `people` (all people minus hidden); someone hidden isn't in it, so
        // can't appear however many photos they share.
        val photos = (1L..5L).map { media(it) }
        val visible = person(2, "Daniel", setOf(1))
        val all = listOf(visible, person(3, "Secret", setOf(1, 2, 3, 4, 5), hidden = true))
        val people = all.filterNot { it.hidden }.map { it to media(it.id + 100) }
        assertEquals(listOf("Daniel"), together(photos, people, null).map { it.first.name })
    }

    @Test
    fun togetherStopsAtTheLimit() {
        val photos = (1L..3L).map { media(it) }
        val people = (2L..20L).map { person(it, "P$it", setOf(1)) to media(it + 100) }
        assertEquals(8, together(photos, people, null).size)
        assertEquals(3, together(photos, people, null, limit = 3).size)
        assertTrue(together(emptyList(), people, null).isEmpty())
    }
}
