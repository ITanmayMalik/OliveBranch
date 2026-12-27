// Keeps puzzle results for one account on this phone only.
package com.olive.app.ui.covers.park

import android.content.Context
import androidx.core.content.edit
import com.olive.app.data.network.sha256Hex
import java.time.LocalDate

/** Stars and fewest moves for one solved puzzle. */
internal data class ParkResult(val stars: Int, val moves: Int)

/**
 * Stores the best result of each puzzle. Searches are never saved.
 *
 * @param accountId Account that owns the results, or "guest" before anyone signs in.
 */
internal class ParkStore(context: Context, accountId: String) {
    // The account ID is hashed so the file name does not reveal it.
    private val preferences = context.getSharedPreferences("park_cover_" + sha256Hex(accountId), Context.MODE_PRIVATE)

    /** Best result of a puzzle, or null when it was never solved. */
    fun result(id: String): ParkResult? {
        val stars = preferences.getInt(KEY_STARS + id, 0)
        return if (stars == 0) null else ParkResult(stars, preferences.getInt(KEY_MOVES + id, 0))
    }

    /** Saves a result, keeping the most stars and the fewest moves seen so far. */
    fun save(id: String, result: ParkResult) {
        val old = result(id)
        preferences.edit {
            putInt(KEY_STARS + id, maxOf(result.stars, old?.stars ?: 0))
            putInt(KEY_MOVES + id, minOf(result.moves, old?.moves ?: Int.MAX_VALUE))
        }
    }

    /** How many Unlimited levels are solved. They open one after another, so there are no gaps. */
    fun endlessDone(): Int = generateSequence(1) { it + 1 }.takeWhile { result(parkEndlessId(it)) != null }.count()

    /** Days in a row with the daily puzzle solved. */
    fun streak(today: LocalDate): Int = parkStreak(today) { result(parkDailyId(it)) != null }

    private companion object {
        const val KEY_STARS = "stars_"
        const val KEY_MOVES = "moves_"
    }
}
