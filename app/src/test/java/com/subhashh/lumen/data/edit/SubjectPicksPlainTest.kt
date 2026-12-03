package com.subhashh.lumen.data.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Picking subjects for Subject and Background masks (9e0a62d). Plain JVM. */
class SubjectPicksPlainTest {
    private fun weight(mask: EditMask, x: Float, y: Float, ai: AiMasks) = MaskUniforms.weight(mask, x, y, 1f, 1f, ai)

    /** [side]² with whole subjects where [inside] says, 0 elsewhere. */
    private fun masks(side: Int, inside: (Int, Int) -> Float) = AiMasks(side, FloatArray(side * side) { inside(it % side, it / side) })

    @Test
    fun hairBetweenTwoPeopleGoesWithTheNearerOneAndPicksNeverLeakAcross() {
        // Two people on 40×40, columns 4–15 and 24–35; a soft fringe (0.3) fills the gap between them.
        val ai = masks(40) { x, y -> if (y !in 8..31) 0f else if (x in 4..15 || x in 24..35) 1f else if (x in 16..23) 0.3f else 0f }
        val left = MaskArea.Subject(listOf(0.25f, 0.5f))
        // Fringe right next to the left person: half the left one's soft edge, none of the right one's.
        val nearLeft = (16.5f / 40f)
        val nearRight = (23.5f / 40f)
        assertEquals(0.3f, weight(EditMask(left), nearLeft, 0.5f, ai), 0.02f)
        assertEquals(0f, weight(EditMask(left), nearRight, 0.5f, ai), 1e-6f)
        // The right person's core is untouched by a left pick, and a Background behind the left one covers it fully.
        assertEquals(0f, weight(EditMask(left), 0.75f, 0.5f, ai), 1e-6f)
        assertEquals(1f, weight(EditMask(MaskArea.Background(left.picks)), 0.75f, 0.5f, ai), 1e-6f)
        // Both picked: same as no picks, everywhere.
        val both = MaskArea.Subject(listOf(0.25f, 0.5f, 0.75f, 0.5f))
        for (x in 0 until 40) for (y in 0 until 40) {
            val fx = (x + 0.5f) / 40f; val fy = (y + 0.5f) / 40f
            assertEquals("$x,$y", weight(EditMask(MaskArea.Subject()), fx, fy, ai), weight(EditMask(both), fx, fy, ai), 1e-6f)
        }
    }

    @Test
    fun aTapJustOffAPersonStillPicksThemButOneFarAwayPicksNoOne() {
        val ai = masks(80) { x, y -> if (x in 30..49 && y in 20..59) 1f else 0f }
        val person = ai.subjectAt(0.5f, 0.5f)
        assertNotEquals(0, person)
        // Two pixels outside the edge (within side/40 = 2).
        assertEquals(person, ai.subjectAt(28.5f / 80f, 0.5f))
        assertEquals(0, ai.subjectAt(0.05f, 0.05f))
    }

    @Test
    fun specksAreNotSubjectsButSmallPeopleAre() {
        // 200²: a lone pixel (a speck: under 0.05% = 20 px) and a 6×6 far-off person (36 px).
        val ai = masks(200) { x, y -> if ((x == 20 && y == 20) || (x in 150..155 && y in 150..155)) 1f else 0f }
        assertEquals(0, ai.subjectAt(20.5f / 200f, 20.5f / 200f))
        assertNotEquals(0, ai.subjectAt(152.5f / 200f, 152.5f / 200f))
    }

    @Test
    fun subjectsAreNumberedBiggestFirstAndOnlyTheFirstTwentyFourCount() {
        // 30 separate squares, each one pixel bigger on a side than the last, on a 256² mask.
        val side = 256
        val squares = (0 until 30).map { i -> Triple((i % 6) * 42 + 1, (i / 6) * 50 + 1, 10 + i) }
        val ai = masks(side) { x, y -> if (squares.any { (sx, sy, s) -> x in sx until sx + s && y in sy until sy + s }) 1f else 0f }
        val numbers = squares.map { (sx, sy, s) -> ai.subjectAt((sx + s / 2 + 0.5f) / side, (sy + s / 2 + 0.5f) / side) }
        // The biggest (last) is 1; the six smallest get no number.
        assertEquals(1, numbers.last())
        assertEquals((24 downTo 1).toList(), numbers.drop(6))
        assertTrue(numbers.take(6).all { it == 0 })
        // Every bit survives the trip through a float uniform (the shader's geometry x).
        val all = ai.bits(squares.drop(6).flatMap { (sx, sy, s) -> listOf((sx + s / 2 + 0.5f) / side, (sy + s / 2 + 0.5f) / side) })
        assertEquals(0xFFFFFF, all)
        // The shader reads them as int(g.x + 0.5) in 32-bit floats: must give back the same subjects.
        assertEquals("all 24 picked", all, (all.toFloat() + 0.5f).toInt())
        // Subjects 1 and 24 (bits 0 and 23): must not turn into 2 and 24.
        val firstAndLast = (1 shl 23) or 1
        assertEquals("subjects 1 and 24", firstAndLast, (firstAndLast.toFloat() + 0.5f).toInt())
        // The smallest numbered one alone (bit 23) is exact too.
        val smallest = ai.bits(listOf((squares[6].first + 8.5f) / side, (squares[6].second + 8.5f) / side))
        assertEquals(1 shl 23, smallest)
        assertEquals(smallest, (smallest.toFloat() + 0.5f).toInt())
    }

    @Test
    fun theTexturesBlueChannelIsEachPixelsSubjectAndAgreesWithTheCpu() {
        val ai = masks(40) { x, y -> if (y in 5..34 && (x in 2..12 || x in 25..37)) 1f else if (x in 13..14 && y in 5..34) 0.4f else 0f }
        val rgba = ai.rgba()
        val bits = ai.bits(listOf(0.15f, 0.5f))
        for (y in 0 until 40) for (x in 0 until 40) {
            val label = rgba[4 * (y * 40 + x) + 2].toInt() and 0xFF
            // The shader's test, on the texture's bytes.
            val gpu = label != 0 && (bits shr (label - 1)) and 1 == 1
            assertEquals("$x,$y", ai.picked(bits, (x + 0.5f) / 40f, (y + 0.5f) / 40f), gpu)
        }
    }

    @Test
    fun picksSurviveTheWholeRecipeAndAreCapped() {
        val picks = listOf(1e-5f, 0.999999f, 0.123456789f, 0.5f)
        val edit = PhotoEdit(masks = listOf(EditMask(MaskArea.Subject(picks)), EditMask(MaskArea.Background(picks), inverted = true)))
        assertEquals(edit, PhotoEdit.decode(edit.encode()))
        // A hand-edited recipe with 40 picks keeps the first 24.
        val many = (0 until 40).joinToString(",") { "0.5,0.5" }
        assertEquals(2 * EditMask.MaxPicks, EditMask.decode("Subject,$many:0:")!!.area.picks.size)
    }

    @Test
    fun labellingAFullSizeMaskIsQuick() {
        // 1024² with a few hundred blobs: the editor builds the texture on opening the mask.
        val ai = masks(1024) { x, y -> if ((x / 40 + y / 40) % 2 == 0 && x % 40 > 3 && y % 40 > 3) 1f else if (x % 40 == 2) 0.2f else 0f }
        ai.labels // warm up the JIT
        val again = masks(1024) { x, y -> if ((x / 37 + y / 37) % 2 == 0 && x % 37 > 3) 1f else 0f }
        val t = System.nanoTime()
        again.rgba()
        val ms = (System.nanoTime() - t) / 1e6
        assertTrue("took $ms ms", ms < 1500)
    }
}
