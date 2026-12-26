package com.olive.app.ui.covers.games

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the Letter Loop rules, and that every line of the puzzle file can be solved in two words. */
class LoopLogicTest {
    private val lines = File("src/main/assets/games/loop.txt").readLines().filter(String::isNotBlank)

    /** Every way to spell [word] on the ring, as lists of positions. */
    private fun spellings(letters: String, word: String): List<List<Int>> {
        val out = mutableListOf<List<Int>>()
        fun walk(path: List<Int>) {
            if (path.size == word.length) {
                out.add(path)
                return
            }
            for (p in 0 until LOOP_SIZE) {
                if (letters[p] != word[path.size]) continue
                val next = path + p
                if (validLoopPath(next)) walk(next)
            }
        }
        walk(emptyList())
        return out
    }

    @Test
    fun everyLineParsesAndHasTheRightShape() {
        assertTrue(lines.size >= 365)
        lines.forEach { line ->
            val puzzle = checkNotNull(parseLoopLine(line)) { line }
            assertEquals(LOOP_SIZE, puzzle.letters.length)
            assertEquals(2, puzzle.solution.size)
        }
    }

    @Test
    fun everyPuzzleIsSolvableInTwoWords() {
        lines.forEach { line ->
            val puzzle = parseLoopLine(line)!!
            val (first, second) = puzzle.solution
            assertEquals(first.last(), second.first())
            val ok = spellings(puzzle.letters, first).any { a ->
                spellings(puzzle.letters, second).any { b ->
                    a.last() == b.first() && (a.toSet() + b.toSet()).size == LOOP_SIZE
                }
            }
            assertTrue("Not solvable: $line", ok)
        }
    }

    @Test
    fun wordsMustChangeArcAndNeverReuseALetter() {
        val play = LoopPlay().tap(0).tap(1)
        assertEquals(LoopNote.SAME_ARC, play.note)
        assertEquals(listOf(0), play.draft)
        val next = play.tap(3)
        assertEquals(listOf(0, 3), next.draft)
        assertEquals(LoopNote.USED, next.tap(0).note)
    }

    @Test
    fun submitUsesTheListAndDeleteTakesTheWordBack() {
        val letters = "abcdefghijkl"
        val accepted = setOf("adg")
        val play = LoopPlay().tap(0).tap(3).tap(6)
        assertEquals(LoopNote.NOT_WORD, play.submit(letters, setOf("xyz")).note)
        assertEquals(LoopNote.TOO_SHORT, LoopPlay().tap(0).submit(letters, accepted).note)
        val added = play.submit(letters, accepted)
        assertEquals(LoopNote.ADDED, added.note)
        assertEquals(listOf(listOf(0, 3, 6)), added.words)
        assertEquals(listOf(6), added.draft)
        val back = added.delete()
        assertEquals(LoopNote.TAKEN_BACK, back.note)
        assertEquals(listOf(0, 3, 6), back.draft)
        assertTrue(back.words.isEmpty())
    }

    @Test
    fun saveTextRoundTripsAndBadTextIsRejected() {
        val play = LoopPlay(listOf(listOf(0, 3, 6), listOf(6, 9, 1)), listOf(1, 4))
        assertEquals(play, LoopPlay.decode(play.encode()))
        assertEquals(null, LoopPlay.decode("0.0|x"))
        assertEquals(null, LoopPlay.decode("0.1.2|"))
        assertEquals(null, LoopPlay.decode(null))
    }

    @Test
    fun starsFollowTheWordCount() {
        assertEquals(3, loopStars(2))
        assertEquals(3, loopStars(3))
        assertEquals(2, loopStars(4))
        assertEquals(1, loopStars(5))
        assertFalse(LoopPlay().complete)
    }
}
