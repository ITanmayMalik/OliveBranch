package com.olive.app.ui.covers.games

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the Domino Dots rules, and that every line of the puzzle file is a valid board with its own answer. */
class DotsLogicTest {
    private val lines = File("src/main/assets/games/dots.txt").readLines().filter { it.isNotBlank() }

    private fun answer(p: DotsPuzzle) = p.pairs.indices.map { DotsPlacement(it, p.pairs[it][0], p.pairs[it][1], false) }

    @Test
    fun everyLineIsAValidBoardAndItsAnswerMeetsEveryRule() {
        assertTrue(lines.size >= 365)
        for (line in lines) {
            val p = checkNotNull(DotsLogic.parse(line)) { line }
            assertTrue(line, p.cells.size <= 24 && p.rows <= 7 && p.cols <= 7)
            assertTrue(line, DotsLogic.solved(p, answer(p)))
        }
    }

    @Test
    fun aDominoMustLieOnTwoNeighbouringFreeSquares() {
        val p = checkNotNull(DotsLogic.parse(lines[0]))
        val first = p.pairs[0][0]
        val far = (0 until p.cells.size).first { it != first && !DotsLogic.canPlace(p, emptyList(), 0, first, it) }
        assertNull(DotsLogic.place(p, emptyList(), 0, first, far, false))
        val second = listOf(true, false).map { DotsLogic.partner(p, first, it) }.first { it >= 0 }
        assertTrue(DotsLogic.place(p, emptyList(), 0, first, second, false) != null)
    }

    @Test
    fun aHintPlacesOneRightDomino() {
        val p = checkNotNull(DotsLogic.parse(lines[3]))
        val hinted = checkNotNull(DotsLogic.hintPlacement(p, emptyList()))
        assertEquals(1, hinted.size)
        val values = DotsLogic.valuesOf(p, hinted)
        assertEquals(p.answer[hinted[0].first], values[hinted[0].first])
        assertEquals(p.answer[hinted[0].second], values[hinted[0].second])
        assertFalse(DotsLogic.solved(p, hinted))
    }

    @Test
    fun savedBoardComesBackAsItWas() {
        val p = checkNotNull(DotsLogic.parse(lines[2]))
        val one = checkNotNull(DotsLogic.hintPlacement(p, emptyList()))
        val text = DotsLogic.encode(one, 1)
        val (hints, back) = checkNotNull(DotsLogic.decode(p, text))
        assertEquals(1, hints)
        assertEquals(one, back)
        assertNull(DotsLogic.decode(p, "1;99,0,1,0"))
    }

    @Test
    fun starsFollowTheHints() {
        assertEquals(3, DotsLogic.stars(0))
        assertEquals(2, DotsLogic.stars(2))
        assertEquals(1, DotsLogic.stars(3))
    }
}
