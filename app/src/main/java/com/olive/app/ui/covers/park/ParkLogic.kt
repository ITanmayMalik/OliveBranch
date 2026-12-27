// Rules of the sliding car puzzle: where a car may go, how a board is read, hints, stars and streaks.
package com.olive.app.ui.covers.park

import java.time.LocalDate
import kotlin.math.roundToInt

/** Rows and columns of the car park. */
internal const val PARK_SIZE = 6

/** Column of the red car once nothing stands between it and the exit. */
internal const val PARK_EXIT = PARK_SIZE - 2

/**
 * One vehicle. It only ever slides along its own line.
 *
 * @property line Row of a horizontal vehicle, or column of a vertical one.
 * @property length Cells it covers: two for a car, three for a truck.
 */
internal data class ParkPiece(val line: Int, val length: Int, val horizontal: Boolean) {
    /** Cell numbers, 0 to 35, that the vehicle covers when it starts at [position] on its line. */
    fun cells(position: Int): List<Int> = List(length) {
        if (horizontal) line * PARK_SIZE + position + it else (position + it) * PARK_SIZE + line
    }
}

/** A slide of one vehicle to a new place on its line. */
internal data class ParkMove(val piece: Int, val to: Int)

/**
 * A starting board. The first vehicle is the red car.
 *
 * @property start First cell of each vehicle along its line.
 */
internal class ParkBoard(val pieces: List<ParkPiece>, val start: List<Int>) {
    /** Every place [piece] can slide to without passing through another vehicle, including where it stands. */
    fun range(positions: List<Int>, piece: Int): IntRange {
        val taken = BooleanArray(PARK_SIZE * PARK_SIZE)
        pieces.forEachIndexed { index, other -> if (index != piece) other.cells(positions[index]).forEach { taken[it] = true } }
        val moving = pieces[piece]
        var low = positions[piece]
        while (low > 0 && moving.cells(low - 1).none { taken[it] }) low--
        var high = positions[piece]
        while (high + moving.length < PARK_SIZE && moving.cells(high + 1).none { taken[it] }) high++
        return low..high
    }

    /** Once nothing stands between the red car and the exit, it drives out by itself. That counts as its move. */
    fun driveOut(play: ParkPlay): ParkPlay =
        if (range(play.positions, 0).last == PARK_EXIT) play.slide(ParkMove(0, PARK_EXIT)) else play

    /**
     * Finds a shortest way out by trying every board that can be reached.
     *
     * @return The moves in order. Empty when the red car is already out, or null when there is no way.
     */
    fun solve(positions: List<Int>): List<ParkMove>? {
        val from = pack(positions)
        val before = HashMap<Long, Pair<Long, ParkMove>?>()
        before[from] = null
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) {
            val state = queue.removeFirst()
            val places = unpack(state)
            if (places[0] == PARK_EXIT) {
                return generateSequence(before[state]) { before[it.first] }.map { it.second }.toList().asReversed()
            }
            pieces.indices.forEach { piece ->
                for (to in range(places, piece)) {
                    val shift = piece * PLACE_BITS
                    val next = (state and (PLACE_MASK shl shift).inv()) or (to.toLong() shl shift)
                    if (next !in before) {
                        before[next] = state to ParkMove(piece, to)
                        queue.addLast(next)
                    }
                }
            }
        }
        return null
    }

    private fun pack(positions: List<Int>): Long =
        positions.foldIndexed(0L) { index, all, place -> all or (place.toLong() shl index * PLACE_BITS) }

    private fun unpack(state: Long): List<Int> = List(pieces.size) { (state ushr it * PLACE_BITS and PLACE_MASK).toInt() }

    companion object {
        private const val PLACE_BITS = 3
        private const val PLACE_MASK = 7L

        /** Reads a board written as 36 characters, row by row. "A" is the red car and "." is an empty cell. */
        fun read(text: String): ParkBoard {
            val letters = text.filter { it != '.' }.toSortedSet()
            val found = letters.map { letter ->
                val cells = text.indices.filter { text[it] == letter }
                val horizontal = cells[1] - cells[0] == 1
                val row = cells[0] / PARK_SIZE
                val column = cells[0] % PARK_SIZE
                ParkPiece(if (horizontal) row else column, cells.size, horizontal) to if (horizontal) column else row
            }
            return ParkBoard(found.map { it.first }, found.map { it.second })
        }
    }
}

/**
 * Moves made so far. Sliding the same vehicle twice in a row counts once, and sliding it back counts as nothing.
 *
 * @property steps Vehicle and where it stood before, for each counted move, as a flat list that can be saved.
 */
internal data class ParkPlay(val positions: List<Int>, val steps: List<Int> = emptyList()) {
    val moves: Int get() = steps.size / 2

    fun slide(move: ParkMove): ParkPlay {
        val next = positions.toMutableList().also { it[move.piece] = move.to }
        val same = steps.size >= 2 && steps[steps.size - 2] == move.piece
        return when {
            move.to == positions[move.piece] -> this
            same && steps.last() == move.to -> ParkPlay(next, steps.dropLast(2))
            same -> ParkPlay(next, steps)
            else -> ParkPlay(next, steps + listOf(move.piece, positions[move.piece]))
        }
    }

    fun undo(): ParkPlay = if (steps.isEmpty()) this
        else ParkPlay(positions.toMutableList().also { it[steps[steps.size - 2]] = steps.last() }, steps.dropLast(2))
}

/** Three stars for the fewest moves, two for close to it, one for getting out. A hint leaves at most two. */
internal fun parkStars(moves: Int, goal: Int, hinted: Boolean): Int = when {
    moves <= goal && !hinted -> 3
    moves <= (goal * 1.5f).roundToInt() -> 2
    else -> 1
}

/** Days in a row with the daily puzzle solved. Today still counts as open until it ends. */
internal fun parkStreak(today: LocalDate, solved: (LocalDate) -> Boolean): Int {
    val last = if (solved(today)) today else today.minusDays(1)
    return generateSequence(last) { it.minusDays(1) }.takeWhile(solved).count()
}
