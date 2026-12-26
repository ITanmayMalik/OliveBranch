package com.olive.app.ui.covers.games

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks how Four Groups reads its puzzles, judges picks and saves progress. */
class GroupsLogicTest {
    private val line = "Fruits:apple,pear,lime,fig|Shades of purple:plum,mauve,lilac,violet|" +
        "Dog breeds:poodle,beagle,boxer,collie|___BOARD:key,card,snow,dash"

    @Test
    fun everyLineOfThePuzzleFileParses() {
        val lines = File("src/main/assets/games/groups.txt").readLines().filter { it.isNotBlank() }
        assertTrue("at least 120 puzzles", lines.size >= 120)
        lines.forEachIndexed { index, text ->
            val puzzle = parseGroupsPuzzle(text)
            assertNotNull("Line ${index + 1}", puzzle)
            assertEquals("Line ${index + 1}", 16, puzzle!!.words.toSet().size)
        }
    }

    @Test
    fun readsGroupsInOrderWithCapitalWords() {
        val puzzle = checkNotNull(parseGroupsPuzzle(line))
        assertEquals("Fruits", puzzle.groups[0].name)
        assertEquals(listOf("APPLE", "PEAR", "LIME", "FIG"), puzzle.groups[0].words)
        assertEquals(1, puzzle.groupOf(5))
    }

    @Test
    fun rejectsBadLines() {
        assertNull(parseGroupsPuzzle("Fruits:apple,pear,lime,fig"))
        assertNull(parseGroupsPuzzle(line.replace("dash", "fig")))
        assertNull(parseGroupsPuzzle(line.replace("collie", "")))
    }

    @Test
    fun pickingFourOfOneGroupIsRight() {
        val puzzle = checkNotNull(parseGroupsPuzzle(line))
        assertEquals(GroupsGuess.Right(0), guessGroups(puzzle, listOf(0, 1, 2, 3)))
        assertEquals(GroupsGuess.Right(3), guessGroups(puzzle, listOf(12, 13, 14, 15)))
    }

    @Test
    fun threeOfOneGroupIsOneAway() {
        val puzzle = checkNotNull(parseGroupsPuzzle(line))
        assertEquals(GroupsGuess.OneAway, guessGroups(puzzle, listOf(0, 1, 2, 4)))
    }

    @Test
    fun otherPicksAreWrong() {
        val puzzle = checkNotNull(parseGroupsPuzzle(line))
        assertEquals(GroupsGuess.Wrong, guessGroups(puzzle, listOf(0, 1, 4, 8)))
        assertEquals(GroupsGuess.Wrong, guessGroups(puzzle, listOf(0, 1, 4, 5)))
    }

    @Test
    fun starsFollowMistakes() {
        assertEquals(3, groupsStars(0))
        assertEquals(2, groupsStars(1))
        assertEquals(1, groupsStars(2))
        assertEquals(1, groupsStars(3))
        assertEquals(0, groupsStars(4))
    }

    @Test
    fun boardSurvivesSavingAndRestoring() {
        val day = LocalDate.of(2026, 3, 1)
        val board = freshGroupsBoard(day).solve(2).miss().miss()
        val restored = decodeGroupsBoard(encodeGroupsBoard(board))
        assertEquals(board, restored)
        assertEquals(freshGroupsBoard(day), freshGroupsBoard(day))
    }

    @Test
    fun badSavedTextStartsAgain() {
        assertNull(decodeGroupsBoard(null))
        assertNull(decodeGroupsBoard("nonsense"))
        assertNull(decodeGroupsBoard("5;;0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15"))
        assertNull(decodeGroupsBoard("0;0,0;0,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15"))
        assertNull(decodeGroupsBoard("0;;0,0,2,3,4,5,6,7,8,9,10,11,12,13,14,15"))
    }

    @Test
    fun shuffleKeepsFoundWordsAndAllWords() {
        val board = freshGroupsBoard(LocalDate.of(2026, 3, 2)).solve(1)
        val shuffled = board.shuffledOpen(kotlin.random.Random(7))
        assertEquals(board.order.sorted(), shuffled.order.sorted())
        (4..7).forEach { assertTrue(shuffled.isSolved(it)) }
    }
}
