// Rules of Word Wheel: the puzzle line, scoring, the three stars and what is saved.
package com.olive.app.ui.covers.games

/** Shortest word that counts. */
internal const val WHEEL_MIN = 4

/** Share of the total points, in percent, where each star is earned. */
internal val WHEEL_MARKS = intArrayOf(25, 45, 70)

/** Reaching this share of the total finishes the day by itself, with three stars. */
internal const val WHEEL_DONE = 70

/** Bonus for a word that uses all seven letters. */
internal const val WHEEL_BONUS = 7

/**
 * One day's wheel: the centre letter, the six outer letters, the common words (frequency 7 and up) and the
 * other valid words.
 */
internal class WheelPuzzle(val centre: Char, val outer: String, val common: Set<String>, val extra: Set<String>) {
    val letters: Set<Char> = (outer + centre).toSet()

    /** Points for all the common words: the most a player can score from the common list. */
    val total: Int = common.sumOf { wheelPoints(it, letters) }

    fun accepts(word: String): Boolean = word in common || word in extra
}

internal enum class WheelCheck { OK, SHORT, NOT_LETTERS, NO_CENTRE, FOUND, NOT_WORD }

internal fun isWheelWord(text: String): Boolean = text.length >= WHEEL_MIN && text.all { it in 'a'..'z' }

/** Reads one line of assets/games/wheel.txt: centre and six letters | common words | extra words. */
internal fun parseWheel(line: String): WheelPuzzle? {
    val parts = line.split('|')
    if (parts.size != 3) return null
    val head = parts[0]
    if (head.length != 7 || head.toSet().size != 7 || head.any { it !in 'a'..'z' }) return null
    fun words(text: String): Set<String> = text.split(' ').filter(::isWheelWord).toSet()
    return WheelPuzzle(head[0], head.substring(1), words(parts[1]), words(parts[2]))
}

/** Points for one word: 1 for four letters, otherwise its length, plus the bonus for using all seven letters. */
internal fun wheelPoints(word: String, letters: Set<Char>): Int {
    val base = if (word.length == WHEEL_MIN) 1 else word.length
    return base + if (letters.all { it in word }) WHEEL_BONUS else 0
}

/** Checks what is typed before it is sent. */
internal fun wheelCheck(typing: String, puzzle: WheelPuzzle, found: List<String>): WheelCheck = when {
    typing.length < WHEEL_MIN -> WheelCheck.SHORT
    typing.any { it !in puzzle.letters } -> WheelCheck.NOT_LETTERS
    puzzle.centre !in typing -> WheelCheck.NO_CENTRE
    typing in found -> WheelCheck.FOUND
    !puzzle.accepts(typing) -> WheelCheck.NOT_WORD
    else -> WheelCheck.OK
}

/** Stars earned so far: one for each mark that the points have reached. */
internal fun wheelStars(points: Int, total: Int): Int = WHEEL_MARKS.count { points * 100 >= total * it }

/** Whether the points reach the last mark, which finishes the day. */
internal fun wheelDone(points: Int, total: Int): Boolean = points * 100 >= total * WHEEL_DONE

internal fun wheelPointsOf(found: List<String>, puzzle: WheelPuzzle): Int = found.sumOf { wheelPoints(it, puzzle.letters) }

/** Found words joined by commas, then a bar and the letters typed so far. */
internal fun wheelSaved(found: List<String>, typing: String): String {
    val words = found.joinToString(",")
    return if (typing.isEmpty()) words else "$words|$typing"
}

/** Reads what [wheelSaved] wrote, checking each word against the puzzle. Null starts the day again. */
internal fun wheelRestore(text: String?, puzzle: WheelPuzzle): Pair<List<String>, String>? {
    if (text == null) return null
    val parts = text.split('|')
    if (parts.size > 2) return null
    val found = if (parts[0].isEmpty()) emptyList() else parts[0].split(',')
    val typing = if (parts.size == 2) parts[1] else ""
    if (found.any { !puzzle.accepts(it) } || found.toSet().size != found.size) return null
    if (typing.any { it !in puzzle.letters }) return null
    return found to typing
}
