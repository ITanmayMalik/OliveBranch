package com.olive.app.ui.covers.games

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the Word Trail rules, and that every line of the puzzle file is a valid puzzle. */
class TrailLogicTest {
    private val lines = File("src/main/assets/games/trail.txt").readLines().filter { it.isNotBlank() }

    private val puzzle = parseTrail(lines.first())!!

    @Test
    fun everyLineOfThePuzzleFileParses() {
        assertTrue(lines.size >= 100)
        lines.forEachIndexed { index, line -> assertNotNull("Line ${index + 1}", parseTrail(line)) }
    }

    @Test
    fun aPuzzleThatDoesNotAddUpIsRefused() {
        val broken = lines.first().replace("|", "|X")
        assertNull(parseTrail(broken))
    }

    @Test
    fun touchingIncludesDiagonalsButNotTheSameCell() {
        assertTrue(trailTouch(0, 1))
        assertTrue(trailTouch(0, 7))
        assertFalse(trailTouch(0, 2))
        assertFalse(trailTouch(5, 5))
    }

    @Test
    fun dragAddsTouchingCellsAndTakesBackOneStep() {
        var path = listOf(0)
        path = trailDrag(path, 1)
        path = trailDrag(path, 2)
        assertEquals(listOf(0, 1, 2), path)
        assertEquals(listOf(0, 1), trailDrag(path, 1))
        assertEquals(listOf(0, 1, 2), trailDrag(listOf(0, 1, 2), 2))
        assertEquals(listOf(0), trailDrag(listOf(0), 0).take(1))
        assertEquals(listOf(0, 1), trailDrag(listOf(0, 1), 40))
    }

    @Test
    fun tapOnTheLastLetterSubmitsAndTapOnAnEarlierOneGoesBack() {
        assertTrue(trailTap(listOf(0, 1, 2), 2).submit)
        assertEquals(listOf(0, 1), trailTap(listOf(0, 1, 2), 1).path)
        assertEquals(listOf(0, 1, 2, 8), trailTap(listOf(0, 1, 2), 8).path)
        assertEquals(listOf(20), trailTap(listOf(0, 1), 20).path)
        assertEquals(listOf(7), trailTap(emptyList(), 7).path)
    }

    @Test
    fun aTraceIsJudgedByThemeThenOtherWords() {
        val first = puzzle.words[0].text
        val found = trailTry(puzzle, TrailProgress(), first)
        assertEquals(TrailOutcome.THEME, found.outcome)
        assertEquals(listOf(0), found.progress.found)
        assertEquals(TrailOutcome.ALREADY, trailTry(puzzle, found.progress, first).outcome)
        assertEquals(TrailOutcome.SHORT, trailTry(puzzle, TrailProgress(), "CAT").outcome)
        assertEquals(TrailOutcome.NOT_WORD, trailTry(puzzle, TrailProgress(), "QXZV").outcome)
        val other = puzzle.others.first()
        val bonus = trailTry(puzzle, TrailProgress(), other)
        assertEquals(TrailOutcome.BONUS, bonus.outcome)
        assertEquals(listOf(other), bonus.progress.bonus)
    }

    @Test
    fun everyThreeOtherWordsEarnAHint() {
        var progress = TrailProgress()
        val others = puzzle.others.take(3)
        others.forEach { progress = progress.copy(bonus = progress.bonus + it) }
        assertEquals(1, progress.ready)
        assertEquals(0, progress.meter)
        assertEquals(2, progress.copy(bonus = progress.bonus.take(2)).meter)
    }

    @Test
    fun aHintOutlinesThenShowsOrderOnTheSameWord() {
        val earned = TrailProgress(bonus = puzzle.others.take(6).toList())
        val first = earned.withHint(puzzle)
        assertEquals(1, first.hints)
        assertEquals(1, first.level)
        val target = first.hinted
        assertFalse(puzzle.words[target].key)
        val second = first.withHint(puzzle)
        assertEquals(target, second.hinted)
        assertEquals(2, second.level)
        assertEquals(0, second.ready)
    }

    @Test
    fun starsFollowTheHintsUsed() {
        assertEquals(3, trailStars(0))
        assertEquals(2, trailStars(1))
        assertEquals(2, trailStars(2))
        assertEquals(1, trailStars(3))
        assertEquals(1, trailStars(9))
    }

    @Test
    fun progressSavesAndRestores() {
        val progress = TrailProgress(found = listOf(0, 3), bonus = puzzle.others.take(4).toList(), hints = 1, hinted = 2, level = 1)
        assertEquals(progress, TrailProgress.decode(progress.encode(), puzzle))
        assertNull(TrailProgress.decode(null, puzzle))
        assertNull(TrailProgress.decode("", puzzle))
        assertNull(TrailProgress.decode("garbage", puzzle))
        assertNull(TrailProgress.decode("99|||-1|0", puzzle))
        assertNull(TrailProgress.decode("0,0||0|-1|0", puzzle))
    }

    @Test
    fun everyCellIsCoveredByExactlyOneWord() {
        val cover = trailCover(puzzle)
        assertEquals(48, cover.size)
        assertEquals(48, puzzle.words.sumOf { it.cells.size })
        assertTrue(puzzle.words.count { it.key } == 1)
        assertTrue(trailSpansGrid(puzzle.words.first { it.key }.cells))
    }
}
