package com.olive.app.ui.covers.games

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the crossword rules, and that every line of both puzzle files parses. */
class CrossLogicTest {
    private val small = "ABC/DEF/GHI|a1~a4~a7|d1~d2~d3"

    @Test
    fun readsNumbersAndClues() {
        val puzzle = parseCross(small)
        assertNotNull(puzzle)
        val across = puzzle!!.inOrder.filter { it.across }
        assertEquals(listOf("ABC", "DEF", "GHI"), across.map { it.answer })
        // Squares 1 to 3 start the top row and the down words, so the next rows are 4 and 5.
        assertEquals(listOf(1, 4, 5), across.map { it.number })
        assertEquals("a1", across[0].clue)
    }

    @Test
    fun rejectsBadLines() {
        assertNull(parseCross("AB/CD|x|y"))
        assertNull(parseCross("ABC/DEF/GHI|a1|d1~d2~d3"))
    }

    @Test
    fun checkMarksWrongLettersAndCountsOneCheck() {
        val puzzle = parseCross(small)!!
        val board = CrossBoard(puzzle, null)
        board.type(0, 'A')
        board.type(1, 'X')
        assertEquals(listOf(1), board.check())
        assertEquals(1, board.checks)
        assertEquals(2, board.stars)
    }

    @Test
    fun fullGridWrongIsCompleteButNotSolved() {
        val puzzle = parseCross(small)!!
        val board = CrossBoard(puzzle, null)
        for (i in 0 until puzzle.cellCount) board.type(i, 'Z')
        assertTrue(board.complete)
        assertTrue(!board.solved)
    }

    @Test
    fun savedProgressRoundTrips() {
        val puzzle = parseCross(small)!!
        val board = CrossBoard(puzzle, null)
        board.type(0, 'A')
        board.check()
        val restored = CrossBoard(puzzle, board.encode())
        assertEquals('A', restored.letters[0])
        assertEquals(1, restored.checks)
    }

    @Test
    fun badSavedTextFallsBackToFreshStart() {
        val puzzle = parseCross(small)!!
        val board = CrossBoard(puzzle, "nonsense")
        assertEquals(0, board.checks)
        assertEquals(' ', board.letters[0])
    }

    @Test
    fun everyPuzzleLineParses() {
        for (name in listOf("quick.txt", "cross.txt")) {
            val lines = locate(name).readLines().filter { it.isNotBlank() && !it.startsWith("#") }
            assertTrue("$name has puzzles", lines.isNotEmpty())
            lines.forEach { assertNotNull("$name: $it", parseCross(it)) }
        }
    }

    private fun locate(name: String): File {
        val direct = File("src/main/assets/games/$name")
        return if (direct.exists()) direct else File("app/$direct")
    }
}
