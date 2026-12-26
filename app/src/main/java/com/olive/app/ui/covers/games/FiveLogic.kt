// Rules of Five Letters: how a guess is marked, what is saved, and when the day is over.
package com.olive.app.ui.covers.games

/** How one letter of a guess compares with the hidden word. */
internal enum class FiveMark { RIGHT, NEAR, MISS }

internal const val FIVE_LENGTH = 5
internal const val FIVE_TRIES = 6

/** Progress of one day: the guesses made, and the letters typed for the next one. */
internal data class FiveState(val guesses: List<String> = emptyList(), val typing: String = "")

internal fun isFiveWord(text: String): Boolean = text.length == FIVE_LENGTH && text.all { it in 'a'..'z' }

/** Words from the accepted list, which come packed several to a line. */
internal fun fiveWordSet(lines: List<String>): Set<String> =
    lines.flatMapTo(HashSet()) { line -> line.split(' ').filter(::isFiveWord) }

/**
 * Marks each letter of [guess] against [answer]. Right places are taken first, so a letter that is in the
 * answer once is never marked twice.
 */
internal fun fiveMarks(guess: String, answer: String): List<FiveMark> {
    val marks = MutableList(FIVE_LENGTH) { FiveMark.MISS }
    val spare = IntArray(26)
    for (i in 0 until FIVE_LENGTH) {
        if (guess[i] == answer[i]) marks[i] = FiveMark.RIGHT else spare[answer[i] - 'a']++
    }
    for (i in 0 until FIVE_LENGTH) {
        val slot = guess[i] - 'a'
        if (marks[i] != FiveMark.RIGHT && spare[slot] > 0) {
            marks[i] = FiveMark.NEAR
            spare[slot]--
        }
    }
    return marks
}

/** The best mark each letter has had so far, for the keyboard. */
internal fun fiveBestMarks(guesses: List<String>, answer: String): Map<Char, FiveMark> {
    val best = HashMap<Char, FiveMark>()
    for (guess in guesses) {
        fiveMarks(guess, answer).forEachIndexed { i, mark ->
            val old = best[guess[i]]
            // RIGHT comes first in the enum, so a smaller ordinal is a better mark.
            if (old == null || mark.ordinal < old.ordinal) best[guess[i]] = mark
        }
    }
    return best
}

/** 3 stars up to three guesses, 2 for four or five, 1 for six, and none for a loss. */
internal fun fiveStars(guesses: Int, won: Boolean): Int = when {
    !won -> 0
    guesses <= 3 -> 3
    guesses <= 5 -> 2
    else -> 1
}

/** The result once the day is over, or null while it is still open. */
internal fun fiveOutcome(guesses: List<String>, answer: String): GameResult? {
    if (answer in guesses) return GameResult(fiveStars(guesses.size, true), guesses.size)
    if (guesses.size >= FIVE_TRIES) return GameResult(0, guesses.size)
    return null
}

/** Guesses joined by commas, then a bar and the letters typed so far. */
internal fun fiveSaved(state: FiveState): String {
    val guesses = state.guesses.joinToString(",")
    return if (state.typing.isEmpty()) guesses else "$guesses|${state.typing}"
}

/** Reads what [fiveSaved] wrote. Null for anything odd, which starts the day again. */
internal fun fiveRestore(text: String?, answer: String): FiveState? {
    if (text == null) return null
    val parts = text.split('|')
    if (parts.size > 2) return null
    val guesses = if (parts[0].isEmpty()) emptyList() else parts[0].split(',')
    val typing = if (parts.size == 2) parts[1] else ""
    if (guesses.size > FIVE_TRIES || guesses.any { !isFiveWord(it) }) return null
    if (typing.length > FIVE_LENGTH || typing.any { it !in 'a'..'z' }) return null
    val at = guesses.indexOf(answer)
    val over = at >= 0 || guesses.size >= FIVE_TRIES
    // The answer can only be the last guess, and nothing is typed once the day is over.
    if (at >= 0 && at != guesses.lastIndex) return null
    if (over && typing.isNotEmpty()) return null
    return FiveState(guesses, typing)
}
