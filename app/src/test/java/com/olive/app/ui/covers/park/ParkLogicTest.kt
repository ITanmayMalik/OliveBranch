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
    fun everyUnlimitedLevelIsHardSolvableAndItsOwnBoard() {
        val millis = mutableListOf<Long>()
        val levels = (1..200).map { number ->
            val started = System.nanoTime()
            parkEndless(number).also { millis += (System.nanoTime() - started) / 1_000_000 }
        }
        println("unlimited: ${millis.average()} ms, slowest ${millis.max()}, goals ${levels.groupingBy { it.goal }.eachCount().toSortedMap()}")
        levels.forEach { level ->
            assertTrue("Level ${level.id}", level.goal in PARK_ENDLESS_GOAL)
            assertEquals("Level ${level.id}", level.goal, checkNotNull(level.board.solve(level.board.start)).size)
            assertEquals(ParkPiece(2, 2, true), level.board.pieces[0])
        }
        val twice = (levels + parkLevels).groupBy { it.board.pieces.zip(it.board.start).toSet() }.values.filter { it.size > 1 }
        assertEquals("No board comes twice", emptyList<List<String>>(), twice.map { same -> same.map { it.id } }.filter { ids -> ids.any { it.startsWith("free_") } })
    }

    @Test
    fun anUnlimitedNumberAlwaysOpensTheSameBoard() {
        val first = parkEndless(5).board
        // Enough others to push it out of the short memory.
        (100..110).forEach(::parkEndless)
        assertEquals(first.start, parkEndless(5).board.start)
        assertEquals(first.pieces, parkEndless(5).board.pieces)
        assertEquals(5, parkEndlessNumber(parkEndlessId(5)))
        assertEquals(null, parkEndlessNumber("5"))
        assertEquals(null, parkEndlessNumber("free_0"))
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
    fun theRedCarLeavesByItselfOnlyWhenItsWholeWayIsClear() {
        val board = ParkBoard(listOf(ParkPiece(2, 2, true), ParkPiece(4, 2, false)), listOf(0, 1))
        val blocked = ParkPlay(board.start)
        assertEquals(blocked, board.driveOut(blocked))
        val out = board.driveOut(blocked.slide(ParkMove(1, 3)))
        assertEquals(PARK_EXIT, out.positions[0])
        assertEquals(2, out.moves)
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
