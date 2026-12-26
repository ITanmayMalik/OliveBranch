package com.olive.app.ui.covers.park

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the puzzle rules, and that every level can be solved in exactly the moves it promises. */
class ParkLogicTest {
    @Test
    fun everyLevelIsSolvableInItsGoal() {
        val days = (0L until 100L).map { parkDaily(LocalDate.of(2026, 1, 1).plusDays(it)) }
        (parkLevels + days).forEach { level ->
            val way = checkNotNull(level.board.solve(level.board.start))
            assertEquals("Level ${level.id}", level.goal, way.size)
            val end = way.fold(ParkPlay(level.board.start)) { play, move ->
                assertTrue(move.to in level.board.range(play.positions, move.piece))
                play.slide(move)
            }
            assertEquals(PARK_EXIT, end.positions[0])
        }
        assertEquals(ParkPack.entries.sumOf { it.levels.size }, parkLevels.size)
    }

    @Test
    fun slidingTheSameCarCountsOnceAndUndoGoesBack() {
        val start = ParkPlay(listOf(0, 2))
        val once = start.slide(ParkMove(1, 3))
        assertEquals(1, once.slide(ParkMove(1, 4)).moves)
        assertEquals(start, once.slide(ParkMove(1, 2)))
        assertEquals(start, once.slide(ParkMove(1, 4)).undo())
        assertEquals(2, once.slide(ParkMove(0, 1)).moves)
    }

    @Test
    fun starsAndStreakFollowTheRules() {
        assertEquals(3, parkStars(10, 10, hinted = false))
        assertEquals(2, parkStars(10, 10, hinted = true))
        assertEquals(1, parkStars(16, 10, hinted = false))
        val today = LocalDate.of(2026, 3, 10)
        val solved = setOf(today.minusDays(1), today.minusDays(2), today.minusDays(4))
        assertEquals(2, parkStreak(today) { it in solved })
        assertEquals(3, parkStreak(today) { it in solved + today })
    }

    @Test
    fun aShortPullMovesOneCell() {
        assertEquals(2, parkLanding(2, 2.2f))
        assertEquals(3, parkLanding(2, 2.4f))
        assertEquals(0, parkLanding(2, .6f))
    }
}
