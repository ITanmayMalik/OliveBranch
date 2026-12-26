// Rules and parsing for Letter Loop: twelve letters on a circle, joined into words.
package com.olive.app.ui.covers.games

/** Letters on the circle. They sit in four arcs of three, in order around the circle. */
internal const val LOOP_SIZE = 12

/** Letters in each arc. */
internal const val LOOP_ARC = 3

/** Shortest word that counts. */
internal const val LOOP_MIN_WORD = 3

/**
 * One puzzle from a line of assets/games/loop.txt.
 *
 * @param letters The twelve letters in circle order, arc by arc.
 * @param solution The words of the best solution, joined by the shared letter.
 * @param words Every word that is accepted on this ring.
 */
internal class LoopPuzzle(val letters: String, val solution: List<String>, val words: Set<String>)

/** Why a move was refused, or [ADDED] when a word was accepted. */
internal enum class LoopNote { NONE, SAME_ARC, USED, TOO_SHORT, NOT_WORD, REPEAT, ADDED, TAKEN_BACK }

/**
 * Progress on one puzzle. Each word is a list of letter positions on the circle. The first letter of a word is the
 * last letter of the word before, so [draft] starts with that position once a word is in.
 */
internal data class LoopPlay(
    val words: List<List<Int>> = emptyList(),
    val draft: List<Int> = emptyList(),
    val note: LoopNote = LoopNote.NONE,
) {
    /** Positions with a filled letter: the ones in words that were accepted. */
    val used: Set<Int> get() = words.flatten().toSet()

    /** Whether every letter is in a word. */
    val complete: Boolean get() = used.size == LOOP_SIZE

    /** Adds a letter to the word being made, unless it is in the word already or from the same arc as the last one. */
    fun tap(position: Int): LoopPlay {
        val last = draft.lastOrNull()
        return when {
            position in draft -> copy(note = LoopNote.USED)
            last != null && loopArc(last) == loopArc(position) -> copy(note = LoopNote.SAME_ARC)
            else -> copy(draft = draft + position, note = LoopNote.NONE)
        }
    }

    /** Removes the last letter. On the bare start of a word, the last word comes back for editing. */
    fun delete(): LoopPlay {
        val floor = if (words.isEmpty()) 0 else 1
        return when {
            draft.size > floor -> copy(draft = draft.dropLast(1), note = LoopNote.NONE)
            words.isNotEmpty() -> LoopPlay(words.dropLast(1), words.last(), LoopNote.TAKEN_BACK)
            else -> this
        }
    }

    /** Accepts the word being made if it is long enough, is in the list of words and is new. */
    fun submit(letters: String, accepted: Set<String>): LoopPlay {
        val text = loopWord(letters, draft)
        return when {
            draft.size < LOOP_MIN_WORD -> copy(note = LoopNote.TOO_SHORT)
            text !in accepted -> copy(note = LoopNote.NOT_WORD)
            words.any { loopWord(letters, it) == text } -> copy(note = LoopNote.REPEAT)
            else -> LoopPlay(words + listOf(draft), listOf(draft.last()), LoopNote.ADDED)
        }
    }

    /** Text form for the store: words joined by ';', letters by '.', then '|' and the word being made. */
    fun encode(): String = words.joinToString(";") { it.joinToString(".") } + "|" + draft.joinToString(".")

    companion object {
        /** Reads what [encode] wrote, or null when it does not follow the rules of the ring. */
        fun decode(text: String?): LoopPlay? {
            if (text == null || !text.contains('|')) return null
            fun path(part: String): List<Int>? {
                if (part.isEmpty()) return emptyList()
                return part.split('.').map { it.toIntOrNull() ?: return null }
            }
            val words = text.substringBefore('|').let { part ->
                if (part.isEmpty()) emptyList<List<Int>>() else part.split(';').map { path(it) ?: return null }
            }
            val draft = path(text.substringAfter('|')) ?: return null
            if (words.any { !validLoopPath(it) || it.size < LOOP_MIN_WORD }) return null
            if (words.zipWithNext().any { (a, b) -> b.first() != a.last() }) return null
            if (draft.isNotEmpty() && !validLoopPath(draft)) return null
            if (words.isNotEmpty() && draft.firstOrNull() != words.last().last()) return null
            return LoopPlay(words, draft)
        }
    }
}

/** The arc (0 to 3) of a letter position. */
internal fun loopArc(position: Int): Int = position / LOOP_ARC

/** The letters of some positions, such as "cat". */
internal fun loopWord(letters: String, path: List<Int>): String = path.joinToString("") { letters[it].toString() }

/** Positions on the circle, no repeats, and each step from a different arc. */
internal fun validLoopPath(path: List<Int>): Boolean {
    if (path.any { it !in 0 until LOOP_SIZE } || path.toSet().size != path.size) return false
    return path.zipWithNext().all { (a, b) -> loopArc(a) != loopArc(b) }
}

/** Stars by the number of words used: 3 for two or three, 2 for four, 1 for more. */
internal fun loopStars(words: Int): Int = when {
    words <= 3 -> 3
    words == 4 -> 2
    else -> 1
}

/** Reads a line of assets/games/loop.txt: "abc def ghi jkl | word word | every accepted word". */
internal fun parseLoopLine(line: String): LoopPuzzle? {
    val parts = line.split('|').map(String::trim)
    if (parts.size != 3) return null
    val letters = parts[0].split(Regex("\\s+")).joinToString("")
    if (letters.length != LOOP_SIZE || letters.any { it !in 'a'..'z' }) return null
    val solution = parts[1].split(Regex("\\s+")).filter(String::isNotEmpty)
    val words = parts[2].split(Regex("\\s+")).filter(String::isNotEmpty).toSet()
    if (solution.size != 2 || solution.any { it.length < LOOP_MIN_WORD || it !in words }) return null
    return LoopPuzzle(letters, solution, words)
}
