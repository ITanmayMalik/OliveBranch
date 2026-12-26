package com.olive.app.ui.covers.games

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the Tile Pairs rules, and that every board in the puzzle file can be cleared. */
class TilesLogicTest {
    private val lines = File("src/main/assets/games/tiles.txt").readLines().filter(String::isNotBlank)

    @Test
    fun everyBoardParsesAndHasEvenLayers() {
        assertTrue(lines.size >= 365)
        lines.forEach { line ->
            val board = checkNotNull(parseTilesLine(line)) { line }
            assertEquals(90, board.tiles.sumOf { it.size })
            assertEquals(45, board.matches)
            board.tiles.forEach { tile -> assertEquals(3, tile.toSet().size) }
        }
    }

    @Test
    fun everyBoardCanBeCleared() {
        lines.forEach { line ->
            val board = parseTilesLine(line)!!
            var play = TilesPlay.fresh(board)
            var guard = 0
            while (!play.cleared) {
                check(guard++ < 500) { "Stuck: $line" }
                val (p, q) = findPair(play)
                if (play.selected != p) play = play.tap(p)
                play = play.tap(q)
            }
            assertEquals(board.matches, play.matches)
            assertTrue(play.best >= 1)
        }
    }

    /** Two tiles that share an identical layer. */
    private fun findPair(play: TilesPlay): Pair<Int, Int> {
        for (p in play.layers.indices) for (q in play.layers.indices) {
            if (p != q && play.layers[p].filterNotNull().any { play.layers[q].contains(it) }) return p to q
        }
        error("No pair left")
    }

    @Test
    fun aMatchKeepsTheSecondTileSelectedAndAMissStartsAgain() {
        val board = parseTilesLine(lines.first())!!
        var play = TilesPlay.fresh(board)
        val a = 0
        val b = (1 until 30).first { t -> play.layers[a].filterNotNull().any { play.layers[t].contains(it) } }
        play = play.tap(a)
        val afterMatch = play.tap(b)
        assertEquals(b, afterMatch.selected)
        assertEquals(afterMatch.run, afterMatch.best)
        val c = (0 until 30).first { t -> t != b && afterMatch.layers[b].filterNotNull().none { afterMatch.layers[t].contains(it) } && afterMatch.layers[t].any { it != null } }
        val missed = afterMatch.tap(c)
        assertEquals(c, missed.selected)
        assertEquals(0, missed.run)
        assertEquals(c, missed.miss)
    }

    @Test
    fun saveTextRoundTripsAndForeignTextIsRejected() {
        val board = parseTilesLine(lines.first())!!
        val play = TilesPlay.fresh(board).tap(0).tap(findMatch(board, 0))
        assertEquals(play, TilesPlay.decode(board, play.encode()))
        assertNull(TilesPlay.decode(board, "bad"))
        assertNull(TilesPlay.decode(board, null))
    }

    private fun findMatch(board: TilesBoard, a: Int): Int =
        (1 until 30).first { t -> board.tiles[a].any { board.tiles[t].contains(it) } }

    @Test
    fun starsUseTheLongestRunAgainstTheMatches() {
        assertEquals(3, tilesStars(27, 45))
        assertEquals(2, tilesStars(14, 45))
        assertEquals(1, tilesStars(13, 45))
    }
}
