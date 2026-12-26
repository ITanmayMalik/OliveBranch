// Keeps daily puzzle progress for one account on this phone only, and reads the puzzles.
package com.olive.app.ui.covers.games

import android.content.Context
import androidx.core.content.edit
import com.olive.app.data.network.sha256Hex
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * Stores progress and results by game and day. Searches are never saved.
 *
 * @param accountId Account that owns them, or "guest" before anyone signs in.
 */
internal class GamesStore(context: Context, accountId: String) {
    // The account ID is hashed so the file name does not reveal it.
    private val preferences = context.getSharedPreferences("games_cover_" + sha256Hex(accountId), Context.MODE_PRIVATE)

    private fun key(kind: String, game: GameId, day: LocalDate) = "${kind}_${game.key}_$day"

    fun progress(game: GameId, day: LocalDate): String? = preferences.getString(key("play", game, day), null)

    fun saveProgress(game: GameId, day: LocalDate, text: String) = preferences.edit { putString(key("play", game, day), text) }

    fun seconds(game: GameId, day: LocalDate): Int = preferences.getInt(key("time", game, day), 0)

    fun saveSeconds(game: GameId, day: LocalDate, seconds: Int) = preferences.edit { putInt(key("time", game, day), seconds) }

    fun result(game: GameId, day: LocalDate): GameResult? {
        val parts = preferences.getString(key("end", game, day), null)?.split(',')?.mapNotNull(String::toIntOrNull)
        return if (parts?.size == 3) GameResult(parts[0], parts[1], parts[2]) else null
    }

    fun saveResult(game: GameId, day: LocalDate, result: GameResult) =
        preferences.edit { putString(key("end", game, day), "${result.stars},${result.count},${result.seconds}") }

    /** Whether the rules of a game were already shown once. */
    fun knowsRules(game: GameId): Boolean = preferences.getBoolean("rules_${game.key}", false)

    fun saveKnowsRules(game: GameId) = preferences.edit { putBoolean("rules_${game.key}", true) }

    /** Days in a row with at least one puzzle solved. Today only counts once something is solved. */
    fun streak(today: LocalDate): Int {
        fun played(day: LocalDate) = GameId.entries.any { result(it, day)?.won == true }
        var day = if (played(today)) today else today.minusDays(1)
        var days = 0
        while (played(day)) {
            days++
            day = day.minusDays(1)
        }
        return days
    }

    /** How often a game was solved on any day. */
    fun solved(game: GameId): Int =
        preferences.all.count { (key, value) -> key.startsWith("end_${game.key}_") && value is String && !value.startsWith("0,") }
}

private val assetLines = ConcurrentHashMap<String, List<String>>()

/** The lines of assets/games/[name].txt, without blank lines and lines starting with #. Call it off the main thread. */
internal fun gameLines(context: Context, name: String): List<String> = assetLines.getOrPut(name) {
    context.assets.open("games/$name.txt").bufferedReader().useLines { lines ->
        lines.map(String::trim).filter { it.isNotEmpty() && !it.startsWith("# ") }.toList()
    }
}

/** The puzzle of a day. The list starts again after its last one. */
internal fun List<String>.forDay(day: LocalDate): String = this[Math.floorMod(day.toEpochDay(), size)]
