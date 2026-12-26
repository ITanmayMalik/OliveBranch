// What the shell of Morning Puzzles gives each game, and the list of games.
package com.olive.app.ui.covers.games

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import com.olive.app.R
import java.time.LocalDate

/**
 * The daily games, in the order of the home page.
 *
 * @param color The game's own solid colour. White text on it is always readable.
 * @param count Sentence for [GameResult.count], such as "4 guesses".
 * @param timed Whether the clock is shown while playing.
 */
internal enum class GameId(
    @param:StringRes val title: Int, @param:StringRes val line: Int, @param:StringRes val how: Int, @param:StringRes val count: Int,
    val color: Color, val timed: Boolean = false,
) {
    FIVE(R.string.games_five, R.string.games_five_line, R.string.games_five_how, R.string.games_count_guesses, Color(0xFF0F766E)),
    GROUPS(R.string.games_groups, R.string.games_groups_line, R.string.games_groups_how, R.string.games_count_mistakes, Color(0xFF6D4BC3)),
    QUICK(R.string.games_quick, R.string.games_quick_line, R.string.games_cross_how, R.string.games_count_checks, Color(0xFFC2413B), true),
    TRAIL(R.string.games_trail, R.string.games_trail_line, R.string.games_trail_how, R.string.games_count_hints, Color(0xFF0B718F)),
    WHEEL(R.string.games_wheel, R.string.games_wheel_line, R.string.games_wheel_how, R.string.games_count_words, Color(0xFFB4540A)),
    SUDOKU(R.string.games_sudoku, R.string.games_sudoku_line, R.string.games_sudoku_how, R.string.games_count_mistakes, Color(0xFF3A5BD9), true),
    LOOP(R.string.games_loop, R.string.games_loop_line, R.string.games_loop_how, R.string.games_count_words, Color(0xFFA83279)),
    TILES(R.string.games_tiles, R.string.games_tiles_line, R.string.games_tiles_how, R.string.games_count_best_run, Color(0xFF3B7A2A)),
    DOTS(R.string.games_dots, R.string.games_dots_line, R.string.games_dots_how, R.string.games_count_hints, Color(0xFF8A6100), true),
    CROSS(R.string.games_cross, R.string.games_cross_line, R.string.games_cross_how, R.string.games_count_checks, Color(0xFF34457A), true);

    /** Name of the puzzle file and start of the test tags. */
    val key: String get() = name.lowercase()

    /** Games made of English words, whatever language the rest of the app is in. */
    val english: Boolean get() = this !in setOf(SUDOKU, TILES, DOTS)
}

/**
 * How a puzzle ended.
 *
 * @param stars 1 to 3 for a win, 0 for a loss.
 * @param count The game's own number, worded by [GameId.count].
 */
internal data class GameResult(val stars: Int, val count: Int, val seconds: Int = 0) {
    val won: Boolean get() = stars > 0
}

/**
 * One game on one day. The shell owns saving, the clock, the win screen, the title and the rules; the game draws its
 * board and says when it is over.
 *
 * @param puzzle That day's line of assets/games/<key>.txt.
 * @param saved What the game last gave to [save] for this day, or null for a fresh start.
 * @param result The final result when this day's puzzle is already over. The board is then only shown.
 * @param enabled Whether touches count. It is false while the page moves and under the win screen.
 * @param motion Whether animations are on.
 * @param save Keeps the game's progress, in any text form it likes. Call it after every move.
 * @param finish Ends the puzzle once. The second value is shown on the win screen after a loss, such as the word.
 */
@Stable
internal class GameRun(
    val day: LocalDate,
    val puzzle: String,
    val saved: String?,
    val result: GameResult?,
    val enabled: Boolean,
    val motion: Boolean,
    val save: (String) -> Unit,
    val finish: (GameResult, String?) -> Unit,
)
