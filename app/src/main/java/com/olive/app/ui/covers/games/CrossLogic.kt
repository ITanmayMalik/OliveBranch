// Rules of the crossword games: reading a puzzle line, moving through words, checking letters and saving progress.
package com.olive.app.ui.covers.games

/**
 * One word of a grid.
 *
 * @param number The clue number shown in the grid.
 * @param start Index of the first cell (row * size + column).
 * @param length Letters in the word.
 */
internal data class CrossEntry(val number: Int, val across: Boolean, val start: Int, val length: Int, val answer: String, val clue: String)

/** A grid with its answers. [solution] has one character per cell, with '#' for black cells. */
internal class CrossPuzzle(val size: Int, val solution: String, val entries: List<CrossEntry>) {
    val cellCount: Int get() = size * size

    fun isWhite(index: Int): Boolean = solution[index] != '#'

    fun cellsOf(entry: CrossEntry): List<Int> = (0 until entry.length).map { k -> if (entry.across) entry.start + k else entry.start + k * size }

    /** The word that covers [index] in one direction, or null when that direction has no word there. */
    fun entryAt(index: Int, across: Boolean): CrossEntry? = entries.firstOrNull { it.across == across && index in cellsOf(it) }

    /** Entries in clue order: by number, across before down. */
    val inOrder: List<CrossEntry> = entries.sortedWith(compareBy<CrossEntry>({ it.number }, { !it.across }))
}

/** Reads one puzzle line: GRID|ACROSS CLUES|DOWN CLUES. Returns null when the line is not a valid puzzle. */
internal fun parseCross(line: String): CrossPuzzle? {
    val parts = line.split('|')
    if (parts.size != 3) return null
    val rows = parts[0].uppercase(java.util.Locale.ROOT).split('/')
    val size = rows.size
    if (size !in 3..11 || rows.any { it.length != size }) return null
    if (rows.any { row -> row.any { it != '#' && it !in 'A'..'Z' } }) return null
    val solution = rows.joinToString("")
    val puzzle = CrossPuzzle(size, solution, emptyList())
    val across = mutableListOf<Triple<Int, Int, Int>>()
    val down = mutableListOf<Triple<Int, Int, Int>>()
    var number = 0
    for (i in 0 until puzzle.cellCount) {
        if (!puzzle.isWhite(i)) continue
        val row = i / size
        val col = i % size
        val startsAcross = (col == 0 || !puzzle.isWhite(i - 1)) && col + 1 < size && puzzle.isWhite(i + 1)
        val startsDown = (row == 0 || !puzzle.isWhite(i - size)) && row + 1 < size && puzzle.isWhite(i + size)
        if (!startsAcross && !startsDown) continue
        number++
        if (startsAcross) across += Triple(number, i, lengthFrom(puzzle, i, true))
        if (startsDown) down += Triple(number, i, lengthFrom(puzzle, i, false))
    }
    val acrossClues = parts[1].split('~')
    val downClues = parts[2].split('~')
    if (acrossClues.size != across.size || downClues.size != down.size) return null
    val entries = ArrayList<CrossEntry>()
    across.forEachIndexed { k, (n, start, length) -> entries += entry(puzzle, n, true, start, length, acrossClues[k]) }
    down.forEachIndexed { k, (n, start, length) -> entries += entry(puzzle, n, false, start, length, downClues[k]) }
    if (entries.any { it.clue.isBlank() }) return null
    return CrossPuzzle(size, solution, entries)
}

private fun lengthFrom(puzzle: CrossPuzzle, start: Int, across: Boolean): Int {
    var length = 0
    var i = start
    val step = if (across) 1 else puzzle.size
    val limit = if (across) (start / puzzle.size + 1) * puzzle.size else puzzle.cellCount
    while (i < limit && puzzle.isWhite(i)) {
        length++
        i += step
    }
    return length
}

private fun entry(puzzle: CrossPuzzle, number: Int, across: Boolean, start: Int, length: Int, clue: String): CrossEntry {
    val step = if (across) 1 else puzzle.size
    val answer = (0 until length).map { puzzle.solution[start + it * step] }.joinToString("")
    return CrossEntry(number, across, start, length, answer, clue.trim())
}

/** Letters typed so far on one puzzle. Wrong letters from the last check are kept in [wrong]. */
internal class CrossBoard(val puzzle: CrossPuzzle, saved: String?) {
    val letters = CharArray(puzzle.cellCount) { ' ' }
    val wrong = BooleanArray(puzzle.cellCount)
    var checks = 0
        private set

    init {
        restore(saved)
    }

    val complete: Boolean get() = (0 until puzzle.cellCount).all { !puzzle.isWhite(it) || letters[it] != ' ' }

    val solved: Boolean get() = (0 until puzzle.cellCount).all { !puzzle.isWhite(it) || letters[it] == puzzle.solution[it] }

    /** Stars for a finished puzzle: 3 with no checks, 2 with one or two, 1 with more. */
    val stars: Int get() = when {
        checks == 0 -> 3
        checks <= 2 -> 2
        else -> 1
    }

    /** Puts [ch] in cell [index]. */
    fun type(index: Int, ch: Char) {
        letters[index] = ch
        wrong[index] = false
    }

    /** Clears cell [index]. */
    fun clear(index: Int) {
        letters[index] = ' '
        wrong[index] = false
    }

    /** Checks every letter. Marks the wrong ones and returns their cells. Counts as one check. */
    fun check(): List<Int> {
        checks++
        val bad = ArrayList<Int>()
        for (i in 0 until puzzle.cellCount) {
            wrong[i] = puzzle.isWhite(i) && letters[i] != ' ' && letters[i] != puzzle.solution[i]
            if (wrong[i]) bad += i
        }
        return bad
    }

    /** Entries whose letters are all filled in and right. */
    fun correctEntries(): List<CrossEntry> = puzzle.entries.filter { entry ->
        puzzle.cellsOf(entry).all { letters[it] == puzzle.solution[it] }
    }

    /** The next white cell along [entry] after [index], or null at its end. */
    fun nextInWord(index: Int, across: Boolean, forward: Boolean): Int? {
        val entry = puzzle.entryAt(index, across) ?: return null
        val cells = puzzle.cellsOf(entry)
        val at = cells.indexOf(index)
        val to = if (forward) at + 1 else at - 1
        return cells.getOrNull(to)
    }

    /** After typing in [index], the next empty cell of the word, wrapping to the start; stays put when the word is full. */
    fun nextEmptyInWord(index: Int, across: Boolean): Int {
        val entry = puzzle.entryAt(index, across) ?: return index
        val cells = puzzle.cellsOf(entry)
        val at = cells.indexOf(index)
        for (k in at + 1 until cells.size) if (letters[cells[k]] == ' ') return cells[k]
        for (k in 0 until at) if (letters[cells[k]] == ' ') return cells[k]
        return index
    }

    /** The clue after or before [entry] in clue order, wrapping around. */
    fun neighbour(entry: CrossEntry, forward: Boolean): CrossEntry {
        val order = puzzle.inOrder
        val at = order.indexOf(entry)
        val to = if (forward) (at + 1) % order.size else (at - 1 + order.size) % order.size
        return order[to]
    }

    /** Saved text: checks, a ';' and one letter per cell ('.' when empty, lower case when wrong). */
    fun encode(): String {
        val cells = CharArray(puzzle.cellCount) { i ->
            when {
                letters[i] == ' ' -> '.'
                wrong[i] -> letters[i].lowercaseChar()
                else -> letters[i]
            }
        }
        return "$checks;" + String(cells)
    }

    private fun restore(saved: String?) {
        if (saved == null) return
        val parts = saved.split(';')
        if (parts.size != 2) return
        val count = parts[0].toIntOrNull() ?: return
        val text = parts[1]
        if (count !in 0..999 || text.length != puzzle.cellCount) return
        if (text.any { it != '.' && it !in 'A'..'Z' && it !in 'a'..'z' }) return
        val valid = (0 until puzzle.cellCount).all { text[it] == '.' || puzzle.isWhite(it) }
        if (!valid) return
        for (i in 0 until puzzle.cellCount) {
            val ch = text[i]
            if (ch == '.') continue
            letters[i] = ch.uppercaseChar()
            wrong[i] = ch.isLowerCase()
        }
        checks = count
    }
}
