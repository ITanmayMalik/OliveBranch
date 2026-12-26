// Rules and puzzle lines for Domino Dots. Pure Kotlin, so it can be unit tested.
package com.olive.app.ui.covers.games

import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

internal enum class DotsRule { SUM, EQUAL, DIFFERENT, MORE, LESS, FREE }

/** An area of the board with its rule. [cells] are indexes into [DotsPuzzle.cells]. [arg] is the number of a sum or a limit. */
internal class DotsArea(val rule: DotsRule, val arg: Int, val cells: IntArray)

/** One square: where it is on the grid and which area it belongs to. */
internal class DotsCell(val row: Int, val col: Int, val area: Int)

/**
 * One day's board. [answer] holds the dots of each square in cell order. [pairs] are the solution dominoes as
 * two cell indexes each, the left or top square first. The tray is made of these dominoes.
 */
internal class DotsPuzzle(
    val rows: Int,
    val cols: Int,
    val cells: List<DotsCell>,
    val areas: List<DotsArea>,
    val answer: IntArray,
    val pairs: List<IntArray>,
) {
    private val grid = Array(rows) { IntArray(cols) { -1 } }.also { g -> cells.forEachIndexed { i, c -> g[c.row][c.col] = i } }

    /** Cell index at a row and column, or -1 when there is no square there. */
    fun at(row: Int, col: Int): Int = if (row in 0 until rows && col in 0 until cols) grid[row][col] else -1
}

/** A tray domino on the board: [domino] is its pair index, [first] and [second] its squares, [flip] puts its second dots on [first]. */
internal data class DotsPlacement(val domino: Int, val first: Int, val second: Int, val flip: Boolean)

internal object DotsLogic {
    /** Parses layout|rules|values|tiling, or null when the line is not valid. */
    fun parse(line: String): DotsPuzzle? {
        val parts = line.split('|')
        if (parts.size != 4) return null
        val rowText = parts[0].split('/')
        if (rowText.size !in 1..7 || rowText.any { it.length > 7 }) return null
        val cols = rowText.maxOf { it.length }
        val cells = ArrayList<DotsCell>()
        for (r in rowText.indices) {
            for (c in rowText[r].indices) {
                val ch = rowText[r][c]
                if (ch == '.') continue
                if (ch !in 'a'..'z') return null
                cells += DotsCell(r, c, ch - 'a')
            }
        }
        val n = cells.size
        if (n !in 2..24 || n % 2 != 0) return null
        val ruleText = parts[1].split(',')
        if (cells.any { it.area >= ruleText.size }) return null
        val members = Array(ruleText.size) { ArrayList<Int>() }
        cells.forEachIndexed { i, c -> members[c.area].add(i) }
        if (members.any { it.isEmpty() }) return null
        val areas = ArrayList<DotsArea>()
        for (a in ruleText.indices) {
            val (rule, arg) = parseRule(ruleText[a]) ?: return null
            areas += DotsArea(rule, arg, members[a].toIntArray())
        }
        val values = parts[2]
        if (values.length != n || values.any { it !in '0'..'6' }) return null
        val answer = IntArray(n) { values[it] - '0' }
        val tiling = parts[3]
        if (tiling.length != n / 2) return null
        val draft = DotsPuzzle(rowText.size, cols, cells, areas, answer, emptyList())
        val covered = BooleanArray(n)
        val pairs = ArrayList<IntArray>()
        var k = 0
        for (i in 0 until n) {
            if (covered[i]) continue
            val c = cells[i]
            val j = when (tiling[k++]) {
                'R' -> draft.at(c.row, c.col + 1)
                'D' -> draft.at(c.row + 1, c.col)
                else -> -1
            }
            if (j < 0 || covered[j]) return null
            covered[i] = true
            covered[j] = true
            pairs += intArrayOf(i, j)
        }
        return DotsPuzzle(rowText.size, cols, cells, areas, answer, pairs)
    }

    private fun parseRule(text: String): Pair<DotsRule, Int>? {
        if (text == "f") return DotsRule.FREE to 0
        if (text == "e") return DotsRule.EQUAL to 0
        if (text == "d") return DotsRule.DIFFERENT to 0
        val n = text.drop(1).toIntOrNull() ?: return null
        return when (text.firstOrNull()) {
            's' -> DotsRule.SUM to n
            'g' -> DotsRule.MORE to n
            'l' -> DotsRule.LESS to n
            else -> null
        }
    }

    /** Whether the dots of an area meet its rule. Only call it with every square of the area filled. */
    fun meets(area: DotsArea, dots: List<Int>): Boolean = when (area.rule) {
        DotsRule.SUM -> dots.sum() == area.arg
        DotsRule.EQUAL -> dots.all { it == dots[0] }
        DotsRule.DIFFERENT -> dots.toSet().size == dots.size
        DotsRule.MORE -> dots.all { it > area.arg }
        DotsRule.LESS -> dots.all { it < area.arg }
        DotsRule.FREE -> true
    }

    /** The dots on each square now, -1 for an empty one. */
    fun valuesOf(p: DotsPuzzle, placements: List<DotsPlacement>): IntArray {
        val values = IntArray(p.cells.size) { -1 }
        for (pl in placements) {
            val (a, b) = dotsOf(p, pl.domino)
            values[pl.first] = if (pl.flip) b else a
            values[pl.second] = if (pl.flip) a else b
        }
        return values
    }

    /** The two dots of a tray domino, left or top first. */
    fun dotsOf(p: DotsPuzzle, domino: Int): Pair<Int, Int> =
        p.answer[p.pairs[domino][0]] to p.answer[p.pairs[domino][1]]

    /** True when the area is full and meets its rule, false when full and broken, null while it is not full. */
    fun areaState(p: DotsPuzzle, area: DotsArea, values: IntArray): Boolean? {
        val dots = area.cells.map { values[it] }
        if (dots.any { it < 0 }) return null
        return meets(area, dots)
    }

    /** Whether a tray domino can lie on two squares: they must be next to each other and both free. */
    fun canPlace(p: DotsPuzzle, placements: List<DotsPlacement>, domino: Int, first: Int, second: Int): Boolean {
        if (first < 0 || second < 0 || first == second) return false
        val a = p.cells[first]
        val b = p.cells[second]
        if (abs(a.row - b.row) + abs(a.col - b.col) != 1) return false
        return placements.none { it.domino != domino && (it.first == first || it.second == first || it.first == second || it.second == second) }
    }

    /** The placements after putting a domino on two squares, or null when it does not fit there. */
    fun place(p: DotsPuzzle, placements: List<DotsPlacement>, domino: Int, first: Int, second: Int, flip: Boolean): List<DotsPlacement>? {
        if (!canPlace(p, placements, domino, first, second)) return null
        return placements.filter { it.domino != domino } + DotsPlacement(domino, first, second, flip)
    }

    /** The second square of a domino that starts at [first], going right when [horizontal], else down. -1 when off the board. */
    fun partner(p: DotsPuzzle, first: Int, horizontal: Boolean): Int {
        val c = p.cells[first]
        return if (horizontal) p.at(c.row, c.col + 1) else p.at(c.row + 1, c.col)
    }

    /** The first square under a dragged domino whose centre is at (x, y), in square units, or -1. */
    fun anchorAt(p: DotsPuzzle, horizontal: Boolean, x: Float, y: Float): Int {
        val row = if (horizontal) floor(y).toInt() else floor(y - .5f).toInt()
        val col = if (horizontal) floor(x - .5f).toInt() else floor(x).toInt()
        return p.at(row, col)
    }

    /** Whether the whole board is covered and every area meets its rule. */
    fun solved(p: DotsPuzzle, placements: List<DotsPlacement>): Boolean {
        if (placements.size != p.pairs.size) return false
        val values = valuesOf(p, placements)
        return p.areas.all { areaState(p, it, values) == true }
    }

    /** A placement that matches the answer, for one solution domino not yet right. Null when every domino is right. */
    fun hintPlacement(p: DotsPuzzle, placements: List<DotsPlacement>): List<DotsPlacement>? {
        val values = valuesOf(p, placements)
        for ((k, pair) in p.pairs.withIndex()) {
            val (f, s) = pair
            if (values[f] == p.answer[f] && values[s] == p.answer[s]) continue
            val wanted = p.answer[f] to p.answer[s]
            val others = p.pairs.indices.filter { dotsOf(p, it).let { d -> d == wanted || d.second to d.first == wanted } }
            val free = others.firstOrNull { d -> placements.none { it.domino == d } } ?: others.firstOrNull() ?: k
            val flip = dotsOf(p, free).first != wanted.first
            val cleared = placements.filter { it.domino != free && it.first != f && it.second != f && it.first != s && it.second != s }
            return cleared + DotsPlacement(free, f, s, flip)
        }
        return null
    }

    /** Stars for a win: 3 with no hints, 2 with one or two, otherwise 1. */
    fun stars(hints: Int): Int = when {
        hints == 0 -> 3
        hints <= 2 -> 2
        else -> 1
    }

    /** Tray order for a day: the same every time the day is opened. */
    fun trayOrder(count: Int, seed: Long): List<Int> = (0 until count).shuffled(Random(seed))

    /** The saved hints and placements as one line. */
    fun encode(placements: List<DotsPlacement>, hints: Int): String = buildString {
        append(hints)
        for (pl in placements) append(';').append(pl.domino).append(',').append(pl.first).append(',').append(pl.second).append(',').append(if (pl.flip) 1 else 0)
    }

    /** The saved hints and placements, or null when the text does not fit the puzzle. */
    fun decode(p: DotsPuzzle, text: String?): Pair<Int, List<DotsPlacement>>? {
        if (text.isNullOrEmpty()) return null
        val parts = text.split(';')
        val hints = parts[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val placements = ArrayList<DotsPlacement>()
        for (part in parts.drop(1)) {
            val f = part.split(',')
            if (f.size != 4) return null
            val domino = f[0].toIntOrNull() ?: return null
            val first = f[1].toIntOrNull() ?: return null
            val second = f[2].toIntOrNull() ?: return null
            if (domino !in p.pairs.indices || placements.any { it.domino == domino }) return null
            if (!canPlace(p, placements, domino, first, second)) return null
            placements += DotsPlacement(domino, first, second, f[3] == "1")
        }
        return hints to placements
    }
}
