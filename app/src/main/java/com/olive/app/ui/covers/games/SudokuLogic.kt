// Rules and puzzle lines for Sudoku. Pure Kotlin, so it can be unit tested.
package com.olive.app.ui.covers.games

/** One day's puzzle. Clues and solution hold 81 digits in reading order, 0 for an empty square. */
internal class SudokuPuzzle(val clues: IntArray, val solution: IntArray, val level: String)

/** The board as the player sees it. [notes] holds pencil marks as bits 1 to 9. */
internal class SudokuBoard(val values: IntArray, val notes: IntArray, val mistakes: Int = 0)

internal object SudokuLogic {
    private val levels = setOf("easy", "medium", "hard")
    private const val ALL = 0x3FE
    private const val SNAP = 81 + 81 * 3

    /** Parses puzzle|solution|level, or null when the line is not valid. */
    fun parse(line: String): SudokuPuzzle? {
        val parts = line.split('|')
        if (parts.size != 3 || parts[2] !in levels) return null
        val clues = digits(parts[0]) ?: return null
        val solution = digits(parts[1]) ?: return null
        return SudokuPuzzle(clues, solution, parts[2])
    }

    private fun digits(text: String): IntArray? {
        if (text.length != 81) return null
        val out = IntArray(81)
        for (i in 0 until 81) {
            out[i] = text[i].digitToIntOrNull() ?: return null
        }
        return out
    }

    fun row(i: Int) = i / 9

    fun col(i: Int) = i % 9

    fun box(i: Int) = (i / 27) * 3 + (i % 9) / 3

    /** Whether two squares share a row, a column or a box. */
    fun shares(a: Int, b: Int) = a != b && (row(a) == row(b) || col(a) == col(b) || box(a) == box(b))

    /** Units 0 to 8 are rows, 9 to 17 columns and 18 to 26 boxes. */
    fun inUnit(i: Int, unit: Int): Boolean = when {
        unit < 9 -> row(i) == unit
        unit < 18 -> col(i) == unit - 9
        else -> box(i) == unit - 18
    }

    fun isGiven(p: SudokuPuzzle, i: Int) = p.clues[i] != 0

    /** Sets a number. Null when nothing changes. A wrong number is a mistake, and its pencil marks in the row, column and box go. */
    fun enter(p: SudokuPuzzle, b: SudokuBoard, i: Int, digit: Int): SudokuBoard? {
        if (isGiven(p, i) || b.values[i] == digit) return null
        val values = b.values.copyOf()
        val notes = b.notes.copyOf()
        values[i] = digit
        notes[i] = 0
        for (j in 0 until 81) {
            if (shares(i, j)) notes[j] = notes[j] and (1 shl digit).inv()
        }
        val wrong = digit != p.solution[i]
        return SudokuBoard(values, notes, b.mistakes + if (wrong) 1 else 0)
    }

    /** Adds or removes a pencil mark in an empty square. */
    fun toggleNote(p: SudokuPuzzle, b: SudokuBoard, i: Int, digit: Int): SudokuBoard? {
        if (isGiven(p, i) || b.values[i] != 0) return null
        val notes = b.notes.copyOf()
        notes[i] = notes[i] xor (1 shl digit)
        return SudokuBoard(b.values.copyOf(), notes, b.mistakes)
    }

    /** Clears a number, or else the pencil marks of an empty square. Null when there is nothing to clear. */
    fun erase(p: SudokuPuzzle, b: SudokuBoard, i: Int): SudokuBoard? {
        if (isGiven(p, i)) return null
        if (b.values[i] != 0) {
            val values = b.values.copyOf()
            values[i] = 0
            return SudokuBoard(values, b.notes.copyOf(), b.mistakes)
        }
        if (b.notes[i] == 0) return null
        val notes = b.notes.copyOf()
        notes[i] = 0
        return SudokuBoard(b.values.copyOf(), notes, b.mistakes)
    }

    /** Fills a square with its answer. It counts as a mistake. Null when the square is already right. */
    fun hint(p: SudokuPuzzle, b: SudokuBoard, i: Int): SudokuBoard? {
        if (i < 0 || isGiven(p, i) || b.values[i] == p.solution[i]) return null
        val values = b.values.copyOf()
        val notes = b.notes.copyOf()
        values[i] = p.solution[i]
        notes[i] = 0
        return SudokuBoard(values, notes, b.mistakes + 1)
    }

    /** The square a hint fills: the selected one, else an empty square with one possible number, else any empty square. */
    fun hintSquare(p: SudokuPuzzle, b: SudokuBoard, selected: Int): Int {
        if (selected >= 0 && !isGiven(p, selected) && b.values[selected] != p.solution[selected]) return selected
        val empty = (0 until 81).filter { !isGiven(p, it) && b.values[it] != p.solution[it] }
        return empty.firstOrNull { Integer.bitCount(candidates(p, b, it)) == 1 } ?: empty.firstOrNull() ?: -1
    }

    /** Numbers still possible in a square, from the right numbers already placed in its row, column and box. */
    fun candidates(p: SudokuPuzzle, b: SudokuBoard, i: Int): Int {
        var mask = ALL
        for (j in 0 until 81) {
            val v = b.values[j]
            if (shares(i, j) && v != 0 && v == p.solution[j]) mask = mask and (1 shl v).inv()
        }
        return mask
    }

    /** Squares whose number repeats in their row, column or box. */
    fun conflicts(values: IntArray): Set<Int> {
        val out = HashSet<Int>()
        for (a in 0 until 81) {
            if (values[a] == 0) continue
            for (b in a + 1 until 81) {
                if (values[b] == values[a] && shares(a, b)) {
                    out += a
                    out += b
                }
            }
        }
        return out
    }

    fun solved(p: SudokuPuzzle, values: IntArray): Boolean = (0 until 81).all { values[it] == p.solution[it] }

    /** Units whose nine squares are all right now. */
    fun completedUnits(p: SudokuPuzzle, values: IntArray): Set<Int> {
        val out = HashSet<Int>()
        for (u in 0 until 27) {
            if ((0 until 81).filter { inUnit(it, u) }.all { values[it] == p.solution[it] }) out += u
        }
        return out
    }

    /** How many of a digit are still to place, from the right ones on the board. */
    fun left(p: SudokuPuzzle, b: SudokuBoard, digit: Int): Int =
        9 - (0 until 81).count { b.values[it] == digit && p.solution[it] == digit }

    /** Three stars with at most one mistake, two with up to four, otherwise one. */
    fun stars(mistakes: Int): Int = when {
        mistakes <= 1 -> 3
        mistakes <= 4 -> 2
        else -> 1
    }

    /** The board and its undo steps as one line. Each step keeps the numbers and pencil marks. */
    fun encode(b: SudokuBoard, undo: List<SudokuBoard>): String = buildString {
        append(b.mistakes).append(';')
        append(snap(b))
        for (step in undo) append(';').append(snap(step))
    }

    /** The saved board and undo steps, or null when the text does not match. */
    fun decode(text: String?): Pair<SudokuBoard, List<SudokuBoard>>? {
        if (text.isNullOrEmpty()) return null
        val parts = text.split(';')
        val mistakes = parts[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        if (parts.size < 2) return null
        val steps = ArrayList<SudokuBoard>()
        for (part in parts.drop(1)) steps += unsnap(part) ?: return null
        val current = steps.first()
        return SudokuBoard(current.values, current.notes, mistakes) to steps.drop(1)
    }

    private fun snap(b: SudokuBoard): String = buildString {
        for (v in b.values) append('0' + v)
        for (n in b.notes) append(n.toString(16).padStart(3, '0'))
    }

    private fun unsnap(text: String): SudokuBoard? {
        if (text.length != SNAP) return null
        val values = IntArray(81)
        for (i in 0 until 81) {
            values[i] = text[i].digitToIntOrNull() ?: return null
        }
        val notes = IntArray(81)
        for (i in 0 until 81) {
            val n = text.substring(81 + i * 3, 84 + i * 3).toIntOrNull(16) ?: return null
            if (n !in 0..ALL) return null
            notes[i] = n
        }
        return SudokuBoard(values, notes)
    }
}
