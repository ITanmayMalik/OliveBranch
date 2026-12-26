// Rules and parsing for Word Trail: a letter grid that the theme words cover, and the words a player may trace.
package com.olive.app.ui.covers.games

import kotlin.math.abs

internal const val TRAIL_COLUMNS = 6
internal const val TRAIL_ROWS = 8
internal const val TRAIL_CELLS = TRAIL_COLUMNS * TRAIL_ROWS
internal const val TRAIL_BONUS_PER_HINT = 3

/** A theme word and the cells it runs through, in order. [key] marks the word that sums up the theme. */
internal class TrailWord(val text: String, val cells: List<Int>, val key: Boolean)

/**
 * One day's puzzle.
 *
 * @param letters The grid's letters, row by row.
 * @param others Other words of 4 or more letters. Finding one counts towards a hint.
 */
internal class TrailPuzzle(val clue: String, val letters: String, val words: List<TrailWord>, val others: Set<String>)

/** Whether two cells touch, diagonals included. */
internal fun trailTouch(a: Int, b: Int): Boolean =
    a != b && abs(a / TRAIL_COLUMNS - b / TRAIL_COLUMNS) <= 1 && abs(a % TRAIL_COLUMNS - b % TRAIL_COLUMNS) <= 1

/** Whether the cells reach two opposite sides of the grid: left and right, or top and bottom. */
internal fun trailSpansGrid(cells: List<Int>): Boolean {
    val columns = cells.map { it % TRAIL_COLUMNS }
    val rows = cells.map { it / TRAIL_COLUMNS }
    return (0 in columns && TRAIL_COLUMNS - 1 in columns) || (0 in rows && TRAIL_ROWS - 1 in rows)
}

/** Reads one line of assets/games/trail.txt. Returns null unless every rule of a puzzle holds. */
internal fun parseTrail(line: String): TrailPuzzle? {
    val parts = line.split('|')
    if (parts.size != 4) return null
    val clue = parts[0].trim()
    val rows = parts[1].split('/')
    if (clue.isEmpty() || rows.size != TRAIL_ROWS || rows.any { it.length != TRAIL_COLUMNS }) return null
    val letters = rows.joinToString("")
    val words = mutableListOf<TrailWord>()
    for (entry in parts[2].split(';')) {
        val pair = entry.removePrefix("*").split(':')
        if (pair.size != 2) return null
        val cells = pair[1].split(',').map { it.toIntOrNull() ?: return null }
        words += TrailWord(pair[0], cells, entry.startsWith('*'))
    }
    val others = parts[3].split(',').filter { it.isNotEmpty() }.toSet()
    if (!validTrail(letters, words, others)) return null
    return TrailPuzzle(clue, letters, words, others)
}

private fun validTrail(letters: String, words: List<TrailWord>, others: Set<String>): Boolean {
    if (words.size !in 6..8 || words.count { it.key } != 1) return false
    if (words.sumOf { it.text.length } != TRAIL_CELLS) return false
    if (words.flatMap { it.cells }.sorted() != (0 until TRAIL_CELLS).toList()) return false
    for (word in words) {
        if (word.text.length < 4 || word.cells.size != word.text.length) return false
        if (word.cells.zipWithNext().any { (a, b) -> !trailTouch(a, b) }) return false
        if (word.cells.withIndex().any { (i, cell) -> letters[cell] != word.text[i] }) return false
    }
    if (!trailSpansGrid(words.first { it.key }.cells)) return false
    return others.all { it.length >= 4 && it.all(Char::isLetter) }
}

/** For each cell: the index of the theme word that covers it, and the cell's place along that word. */
internal fun trailCover(puzzle: TrailPuzzle): List<Pair<Int, Int>> {
    val cover = MutableList(TRAIL_CELLS) { 0 to 0 }
    puzzle.words.forEachIndexed { word, theme ->
        theme.cells.forEachIndexed { step, cell -> cover[cell] = word to step }
    }
    return cover
}

/** The word a path of cells spells. */
internal fun trailSpell(letters: String, path: List<Int>): String = path.joinToString("") { letters[it].toString() }

/** Cell under a point of the board, or -1 when the point is off the grid. */
internal fun trailCellAt(x: Float, y: Float, width: Float, height: Float): Int {
    if (width <= 0f || height <= 0f || x < 0f || y < 0f) return -1
    val column = (x / width * TRAIL_COLUMNS).toInt()
    val row = (y / height * TRAIL_ROWS).toInt()
    if (column !in 0 until TRAIL_COLUMNS || row !in 0 until TRAIL_ROWS) return -1
    return row * TRAIL_COLUMNS + column
}

/**
 * One step of a drag. Moving back onto the cell before the last one takes the last step back.
 * Moving onto a new cell that touches the last one adds it. Anything else changes nothing.
 */
internal fun trailDrag(path: List<Int>, cell: Int): List<Int> = when {
    path.size >= 2 && cell == path[path.size - 2] -> path.dropLast(1)
    cell in path -> path
    path.isEmpty() || trailTouch(path.last(), cell) -> path + cell
    else -> path
}

/** What a tap does. [submit] means the path is to be judged as it stands. */
internal class TrailTap(val path: List<Int>, val submit: Boolean)

/**
 * A tap on the last letter submits. A tap on an earlier letter goes back to it.
 * A tap on a letter that touches the path adds it. Any other letter starts a new path.
 */
internal fun trailTap(path: List<Int>, cell: Int): TrailTap {
    val at = path.indexOf(cell)
    return when {
        at >= 0 && at == path.lastIndex -> TrailTap(path, submit = true)
        at >= 0 -> TrailTap(path.take(at + 1), submit = false)
        path.isEmpty() || trailTouch(path.last(), cell) -> TrailTap(path + cell, submit = false)
        else -> TrailTap(listOf(cell), submit = false)
    }
}

/**
 * What the player has done on one day. It is saved as text after every change.
 *
 * @param found Theme words found, by index, in the order they were found.
 * @param bonus Other words found, in order. Every three make one hint.
 * @param hints Hints used so far.
 * @param hinted The word the last hint pointed at, or -1.
 * @param level 1 for the outline, 2 once the same word was hinted again and its order is shown.
 */
internal data class TrailProgress(
    val found: List<Int> = emptyList(),
    val bonus: List<String> = emptyList(),
    val hints: Int = 0,
    val hinted: Int = -1,
    val level: Int = 0,
) {
    /** Hints earned and not used yet. */
    val ready: Int get() = bonus.size / TRAIL_BONUS_PER_HINT - hints

    /** Other words towards the next hint, from 0 to 2. */
    val meter: Int get() = bonus.size % TRAIL_BONUS_PER_HINT

    fun complete(puzzle: TrailPuzzle): Boolean = found.size == puzzle.words.size

    fun encode(): String = listOf(found.joinToString(","), bonus.joinToString(","), hints, hinted, level).joinToString("|")

    companion object {
        /** Reads text saved by [encode]. Null for an empty or damaged text, so the day starts again. */
        fun decode(text: String?, puzzle: TrailPuzzle): TrailProgress? {
            if (text.isNullOrEmpty()) return null
            val parts = text.split('|')
            if (parts.size != 5) return null
            val found = items(parts[0]).map { it.toIntOrNull() ?: return null }
            val bonus = items(parts[1])
            val hints = parts[2].toIntOrNull() ?: return null
            val hinted = parts[3].toIntOrNull() ?: return null
            val level = parts[4].toIntOrNull() ?: return null
            if (found.any { it !in puzzle.words.indices } || found.distinct().size != found.size) return null
            if (bonus.any { it !in puzzle.others } || bonus.distinct().size != bonus.size) return null
            if (hints < 0 || hints > bonus.size / TRAIL_BONUS_PER_HINT) return null
            if (hinted !in -1 until puzzle.words.size || level !in 0..2) return null
            return TrailProgress(found, bonus, hints, hinted, level)
        }

        private fun items(part: String): List<String> = if (part.isEmpty()) emptyList() else part.split(',')
    }
}

/** Uses one hint if one is ready. It points at an open word, a non-key one first. A second hint on the same word shows its order. */
internal fun TrailProgress.withHint(puzzle: TrailPuzzle): TrailProgress {
    if (ready <= 0) return this
    val open = puzzle.words.indices.filter { it !in found }
    if (open.isEmpty()) return this
    val again = hinted in open
    val target = if (again) hinted else open.firstOrNull { !puzzle.words[it].key } ?: open.first()
    return copy(hints = hints + 1, hinted = target, level = if (again) 2 else 1)
}

/** 3 stars with no hints, 2 with one or two, 1 with more. A puzzle cannot be lost. */
internal fun trailStars(hints: Int): Int = when {
    hints <= 0 -> 3
    hints <= 2 -> 2
    else -> 1
}

internal enum class TrailOutcome { THEME, BONUS, ALREADY, SHORT, NOT_WORD }

/** The result of a traced word: what happened, which theme word it was (or -1), and the progress after it. */
internal class TrailTry(val outcome: TrailOutcome, val word: Int, val progress: TrailProgress)

/** Judges a traced word. Theme words are checked first, then the other words. */
internal fun trailTry(puzzle: TrailPuzzle, progress: TrailProgress, text: String): TrailTry {
    if (text.length < 4) return TrailTry(TrailOutcome.SHORT, -1, progress)
    val index = puzzle.words.indexOfFirst { it.text == text }
    if (index >= 0) {
        if (index in progress.found) return TrailTry(TrailOutcome.ALREADY, index, progress)
        return TrailTry(TrailOutcome.THEME, index, progress.copy(found = progress.found + index))
    }
    if (text !in puzzle.others) return TrailTry(TrailOutcome.NOT_WORD, -1, progress)
    if (text in progress.bonus) return TrailTry(TrailOutcome.ALREADY, -1, progress)
    return TrailTry(TrailOutcome.BONUS, -1, progress.copy(bonus = progress.bonus + text))
}
