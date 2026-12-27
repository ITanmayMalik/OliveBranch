// Makes the hard levels of Unlimited on the phone, one for every number.
package com.olive.app.ui.covers.park

import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/** Fewest and most moves an Unlimited level takes, the same as the Hard pack. */
internal val PARK_ENDLESS_GOAL = 14..20

private const val MAX_PIECES = 13
private const val MAX_BOARDS = 6_000
// Swaps only count when the board still has a position this many moves away, which keeps the levels varied.
private const val DEEP = 18
/** Vehicles that have to differ from the board a level started from. */
private const val DIFFERENT = 3
private const val TRIES = 60
private const val KEPT = 6
private const val ID = "free_"

private val made = ConcurrentHashMap<Int, ParkLevel>()

internal fun parkEndlessId(number: Int) = "$ID$number"

/** Number of an Unlimited level from its ID, or null for any other level. */
internal fun parkEndlessNumber(id: String): Int? =
    if (id.startsWith(ID)) id.removePrefix(ID).toIntOrNull()?.takeIf { it > 0 } else null

/**
 * Unlimited level [number], counted from 1. The same number is always the same board.
 *
 * It starts from a hard board of the game, swaps vehicles a few times, and searches every position after each swap.
 * That search gives the exact number of moves, so every level can be solved and is hard. Call it off the main thread.
 */
internal fun parkEndless(number: Int): ParkLevel = made[number] ?: makeLevel(number).also {
    if (made.size >= KEPT) made.clear()
    made[number] = it
}

/** The same level if it is already made, or null. This never takes time. */
internal fun parkEndlessReady(number: Int): ParkLevel? = made[number]

private fun makeLevel(number: Int): ParkLevel {
    val random = Random(number * 7_919L + 41)
    // Some boards have too many positions to search quickly, or no room for a swap, so those are passed over.
    val (pieces, search) = generateSequence { hardLevels.random(random).board }.firstNotNullOf { changed(it, random) }
    val goal = random.nextInt(PARK_ENDLESS_GOAL.first, PARK_ENDLESS_GOAL.last + 1).coerceAtMost(search.farthest)
    return ParkLevel(parkEndlessId(number), number, null, goal, write(pieces, search.randomAt(goal, random)))
}

private val hardLevels by lazy { parkLevels.filter { it.goal >= PARK_ENDLESS_GOAL.first } }

/** [board] after enough swaps to be a really different one, or null when it does not take them. */
private fun changed(board: ParkBoard, random: Random): Pair<List<ParkPiece>, ParkSearch>? {
    var pieces = board.pieces
    var search = ParkSearch.of(pieces, board.start) ?: return null
    repeat(TRIES) {
        val (nextPieces, nextPlaces) = swapped(pieces, search.random(random), random)
        val next = ParkSearch.of(nextPieces, nextPlaces)
        if (next != null && next.farthest >= DEEP) {
            pieces = nextPieces
            search = next
            if (pieces.count { it !in board.pieces } >= DIFFERENT) return pieces to search
        }
    }
    return null
}

/** Takes one or two vehicles away and parks one or two others where there is room. The red car always stays. */
private fun swapped(pieces: List<ParkPiece>, places: List<Int>, random: Random): Pair<List<ParkPiece>, List<Int>> {
    val nextPieces = pieces.toMutableList()
    val nextPlaces = places.toMutableList()
    repeat(random.nextInt(1, 3)) {
        val gone = random.nextInt(1, nextPieces.size)
        nextPieces.removeAt(gone)
        nextPlaces.removeAt(gone)
    }
    repeat(random.nextInt(1, 4)) {
        if (nextPieces.size >= MAX_PIECES) return@repeat
        val taken = nextPieces.flatMapIndexed { index, piece -> piece.cells(nextPlaces[index]) }.toSet()
        for (attempt in 0 until 30) {
            val piece = ParkPiece(random.nextInt(PARK_SIZE), if (random.nextInt(5) < 3) 2 else 3, random.nextInt(20) < 9)
            val place = random.nextInt(PARK_SIZE - piece.length + 1)
            // Nothing else may stand along the red car's row, or it could never leave.
            if (piece.horizontal && piece.line == nextPieces[0].line || piece.cells(place).any { it in taken }) continue
            nextPieces += piece
            nextPlaces += place
            break
        }
    }
    return nextPieces to nextPlaces
}

private fun write(pieces: List<ParkPiece>, places: List<Int>): String {
    val cells = CharArray(PARK_SIZE * PARK_SIZE) { '.' }
    pieces.forEachIndexed { index, piece -> piece.cells(places[index]).forEach { cells[it] = 'A' + index } }
    return String(cells)
}

/** Every position one board can reach, with how many moves each is from the red car being out. */
private class ParkSearch private constructor(
    private val size: Int,
    private val count: Int,
    private val states: LongArray,
    private val moves: IntArray,
) {
    val farthest: Int = (0 until count).maxOf { moves[it] }.let { if (it == Int.MAX_VALUE) -1 else it }

    fun random(random: Random): List<Int> = places(states[random.nextInt(count)])

    fun randomAt(goal: Int, random: Random): List<Int> =
        places(states[(0 until count).filter { moves[it] == goal }.random(random)])

    private fun places(state: Long) = List(size) { (state ushr it * BITS and MASK).toInt() }

    companion object {
        private const val BITS = 3
        private const val MASK = 7L
        private const val SLOTS = 1 shl 15

        /** Null when the board has too many positions to search quickly. */
        fun of(pieces: List<ParkPiece>, start: List<Int>): ParkSearch? {
            val cells = Array(pieces.size) { index ->
                LongArray(PARK_SIZE - pieces[index].length + 1) { place -> pieces[index].cells(place).fold(0L) { all, cell -> all or (1L shl cell) } }
            }
            val states = LongArray(MAX_BOARDS)
            val slots = IntArray(SLOTS) { -1 }
            var count = 0
            fun slot(state: Long): Int {
                var at = ((state * -7_046_029_254_386_353_131L) ushr 49).toInt()
                while (slots[at] >= 0 && states[slots[at]] != state) at = (at + 1) and (SLOTS - 1)
                return at
            }
            // Runs [found] with every position one slide away.
            fun around(state: Long, found: (Long) -> Unit) {
                var taken = 0L
                for (index in cells.indices) taken = taken or cells[index][(state ushr index * BITS and MASK).toInt()]
                for (index in cells.indices) {
                    val place = (state ushr index * BITS and MASK).toInt()
                    val others = taken xor cells[index][place]
                    val rest = state and (MASK shl index * BITS).inv()
                    var to = place - 1
                    while (to >= 0 && cells[index][to] and others == 0L) found(rest or (to--.toLong() shl index * BITS))
                    to = place + 1
                    while (to < cells[index].size && cells[index][to] and others == 0L) found(rest or (to++.toLong() shl index * BITS))
                }
            }
            val first = start.foldIndexed(0L) { index, all, place -> all or (place.toLong() shl index * BITS) }
            states[0] = first
            slots[slot(first)] = count++
            var head = 0
            var full = false
            while (head < count && !full) around(states[head++]) { next ->
                val at = slot(next)
                if (slots[at] < 0) {
                    if (count == MAX_BOARDS) full = true
                    else {
                        states[count] = next
                        slots[at] = count++
                    }
                }
            }
            if (full) return null
            // Backwards from every position where the red car is out. Slides work both ways, so this counts the moves.
            val moves = IntArray(count) { Int.MAX_VALUE }
            val queue = IntArray(count)
            var end = 0
            for (index in 0 until count) if ((states[index] and MASK).toInt() == PARK_EXIT) {
                moves[index] = 0
                queue[end++] = index
            }
            head = 0
            while (head < end) {
                val from = queue[head++]
                around(states[from]) { next ->
                    val index = slots[slot(next)]
                    if (moves[index] == Int.MAX_VALUE) {
                        moves[index] = moves[from] + 1
                        queue[end++] = index
                    }
                }
            }
            return ParkSearch(pieces.size, count, states, moves)
        }
    }
}
