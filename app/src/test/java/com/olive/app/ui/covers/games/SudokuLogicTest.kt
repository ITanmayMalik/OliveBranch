package com.olive.app.ui.covers.games

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the Sudoku rules, and that every line of the puzzle file is a valid puzzle with its own answer. */
class SudokuLogicTest {
    private val lines = File("src/main/assets/games/sudoku.txt").readLines().filter { it.isNotBlank() }

    @Test
    fun everyLineIsAValidPuzzle() {
        assertTrue(lines.size >= 365)
        for (line in lines) {
            val p = checkNotNull(SudokuLogic.parse(line)) { line }
            for (u in 0 until 27) {
                assertEquals(line, (1..9).toList(), (0 until 81).filter { SudokuLogic.inUnit(it, u) }.map { p.solution[it] }.sorted())
            }
            for (i in 0 until 81) {
                assertEquals(line, p.clues[i] == 0, p.clues[80 - i] == 0)
                if (p.clues[i] != 0) assertEquals(line, p.solution[i], p.clues[i])
            }
        }
    }

    @Test
    fun aWrongNumberIsAMistakeAndKeepsGoing() {
        val p = checkNotNull(SudokuLogic.parse(lines[0]))
        val at = (0 until 81).first { p.clues[it] == 0 }
        val right = p.solution[at]
        val wrong = (1..9).first { it != right }
        val start = SudokuBoard(p.clues.copyOf(), IntArray(81))
        val bad = checkNotNull(SudokuLogic.enter(p, start, at, wrong))
        assertEquals(1, bad.mistakes)
        val good = checkNotNull(SudokuLogic.enter(p, bad, at, right))
        assertEquals(1, good.mistakes)
        assertNull(SudokuLogic.enter(p, good, (0 until 81).first { p.clues[it] != 0 }, 1))
    }

    @Test
    fun placingANumberClearsItsPencilMarksInTheUnits() {
        val p = checkNotNull(SudokuLogic.parse(lines[0]))
        val at = (0 until 81).first { p.clues[it] == 0 }
        val peer = (0 until 81).first { SudokuLogic.shares(at, it) && p.clues[it] == 0 && it != at }
        var board = SudokuBoard(p.clues.copyOf(), IntArray(81))
        board = checkNotNull(SudokuLogic.toggleNote(p, board, peer, 5))
        assertTrue(board.notes[peer] and (1 shl 5) != 0)
        board = checkNotNull(SudokuLogic.enter(p, board, at, 5))
        assertEquals(0, board.notes[peer] and (1 shl 5))
    }

    @Test
    fun savedBoardComesBackAsItWas() {
        val p = checkNotNull(SudokuLogic.parse(lines[1]))
        val start = SudokuBoard(p.clues.copyOf(), IntArray(81))
        val at = (0 until 81).first { p.clues[it] == 0 }
        val moved = checkNotNull(SudokuLogic.enter(p, start, at, p.solution[at]))
        val text = SudokuLogic.encode(moved, listOf(start))
        val (back, undo) = checkNotNull(SudokuLogic.decode(text))
        assertTrue(back.values.contentEquals(moved.values))
        assertTrue(back.notes.contentEquals(moved.notes))
        assertEquals(1, undo.size)
        assertNull(SudokuLogic.decode("not a save"))
    }

    @Test
    fun starsFollowTheMistakes() {
        assertEquals(3, SudokuLogic.stars(0))
        assertEquals(3, SudokuLogic.stars(1))
        assertEquals(2, SudokuLogic.stars(4))
        assertEquals(1, SudokuLogic.stars(5))
    }
}
