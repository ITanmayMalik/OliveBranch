// Rules of Four Groups: how a puzzle is read, what a selection means, the stars and how progress is saved.
package com.olive.app.ui.covers.games

import java.time.LocalDate
import kotlin.random.Random

/** Words in a puzzle: 16 words in four groups of four. */
internal const val GROUPS_COUNT = 4
internal const val GROUPS_SIZE = 4
internal const val GROUPS_MISTAKES = 4

/** One hidden group, with its name and its four words in capitals. */
internal data class GroupsGroup(val name: String, val words: List<String>)

/**
 * A puzzle, easiest group first. Word number [word] belongs to group word / 4.
 */
internal class GroupsPuzzle(val groups: List<GroupsGroup>) {
    val words: List<String> = groups.flatMap { it.words }

    fun groupOf(word: Int): Int = word / GROUPS_SIZE
}

/** Reads one line of assets/games/groups.txt: name:word,word,word,word|... Returns null when the line is not valid. */
internal fun parseGroupsPuzzle(line: String): GroupsPuzzle? {
    val parts = line.split('|')
    if (parts.size != GROUPS_COUNT) return null
    val groups = parts.map { part ->
        val cut = part.indexOf(':')
        if (cut <= 0) return null
        val name = part.substring(0, cut).trim()
        val words = part.substring(cut + 1).split(',').map { it.trim().uppercase() }
        if (name.isEmpty() || words.size != GROUPS_SIZE || words.any { it.isEmpty() }) return null
        GroupsGroup(name, words)
    }
    val all = groups.flatMap { it.words }
    if (all.toSet().size != all.size) return null
    return GroupsPuzzle(groups)
}

/**
 * The board: the order the 16 words are shown in, the mistakes so far and the groups already found, in the order found.
 */
internal data class GroupsBoard(val order: List<Int>, val mistakes: Int, val solved: List<Int>) {
    /** The puzzle is over when all groups are found or the mistakes are used up. */
    val done: Boolean get() = solved.size == GROUPS_COUNT || mistakes >= GROUPS_MISTAKES

    fun isSolved(word: Int): Boolean = word / GROUPS_SIZE in solved

    /** Words not yet in a band, in the order they are shown. */
    fun open(): List<Int> = order.filter { !isSolved(it) }

    /** Groups not yet found, easiest first. */
    fun unsolvedGroups(): List<Int> = (0 until GROUPS_COUNT).filter { it !in solved }
}

/** A new board for a day: the words in a shuffled order that is the same every time for that day. */
internal fun freshGroupsBoard(day: LocalDate): GroupsBoard =
    GroupsBoard((0 until GROUPS_COUNT * GROUPS_SIZE).shuffled(Random(day.toEpochDay())), 0, emptyList())

/** What four picked words make. */
internal sealed interface GroupsGuess {
    /** All four belong to group [group]. */
    data class Right(val group: Int) : GroupsGuess

    /** Three of the four belong together. */
    data object OneAway : GroupsGuess

    data object Wrong : GroupsGuess
}

internal fun guessGroups(puzzle: GroupsPuzzle, picked: List<Int>): GroupsGuess {
    val best = (0 until GROUPS_COUNT).maxBy { group -> picked.count { puzzle.groupOf(it) == group } }
    val count = picked.count { puzzle.groupOf(it) == best }
    return when (count) {
        GROUPS_SIZE -> GroupsGuess.Right(best)
        GROUPS_SIZE - 1 -> GroupsGuess.OneAway
        else -> GroupsGuess.Wrong
    }
}

/** Stars for a win: 3 with no mistakes, 2 with one, 1 with two or three. A loss gives 0. */
internal fun groupsStars(mistakes: Int): Int = when {
    mistakes == 0 -> 3
    mistakes == 1 -> 2
    mistakes < GROUPS_MISTAKES -> 1
    else -> 0
}

/** The board after [group] is found. */
internal fun GroupsBoard.solve(group: Int): GroupsBoard = copy(solved = solved + group)

/** The board after one more mistake. */
internal fun GroupsBoard.miss(): GroupsBoard = copy(mistakes = mistakes + 1)

/** Shuffles the words that are still open, leaving the found bands where they are. */
internal fun GroupsBoard.shuffledOpen(random: Random): GroupsBoard {
    val shuffled = open().shuffled(random).iterator()
    return copy(order = order.map { if (isSolved(it)) it else shuffled.next() })
}

/** Keeps the board as text: mistakes; found groups; the order of the words. */
internal fun encodeGroupsBoard(board: GroupsBoard): String =
    "${board.mistakes};${board.solved.joinToString(",")};${board.order.joinToString(",")}"

/** Reads [encodeGroupsBoard] text. Returns null for anything that is not a board, so the day starts again. */
internal fun decodeGroupsBoard(text: String?): GroupsBoard? {
    val parts = text?.split(';') ?: return null
    if (parts.size != 3) return null
    val mistakes = parts[0].toIntOrNull() ?: return null
    val solved = if (parts[1].isEmpty()) emptyList() else parts[1].split(',').map { it.toIntOrNull() ?: return null }
    val order = parts[2].split(',').map { it.toIntOrNull() ?: return null }
    if (mistakes !in 0..GROUPS_MISTAKES) return null
    if (solved.any { it !in 0 until GROUPS_COUNT } || solved.toSet().size != solved.size) return null
    if (order.sorted() != (0 until GROUPS_COUNT * GROUPS_SIZE).toList()) return null
    return GroupsBoard(order, mistakes, solved)
}
