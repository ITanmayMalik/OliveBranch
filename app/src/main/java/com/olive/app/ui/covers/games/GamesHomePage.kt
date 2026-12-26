// The first page of Morning Puzzles: the last seven days, how today is going, and a card for each game.
package com.olive.app.ui.covers.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.covers.CoverFigure
import com.olive.app.ui.covers.drawCoverStar
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveAppear
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.shared.rememberOliveMotion
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/** How one game stands on the day shown. */
internal data class GameState(val result: GameResult?, val started: Boolean)

/**
 * @param states Every game on [day].
 * @param solvedByDay How many games were solved on each of the last seven days, oldest first.
 * @param onSearch Runs once for each submitted search, never while typing.
 */
@Composable
internal fun GamesHomePage(
    day: LocalDate,
    today: LocalDate,
    states: Map<GameId, GameState>,
    solvedByDay: List<Pair<LocalDate, Int>>,
    streak: Int,
    totalSolved: Int,
    query: String,
    enabled: Boolean,
    onDay: (LocalDate) -> Unit,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onPlay: (GameId) -> Unit,
) {
    val scroll = rememberScrollState()
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val names = GameId.entries.associateWith { stringResource(it.title) }
    val english = LocalConfiguration.current.locales[0].language == "en"
    Column(
        Modifier.fillMaxSize().oliveScrollbar(scroll).verticalScroll(scroll)
            .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp).navigationBarsPadding().testTag("games_home"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DayStrip(day, today, solvedByDay, enabled, onDay)
        OutlinedTextField(
            query, { onQuery(it.take(64)) },
            Modifier.fillMaxWidth().testTag("games_search").keepVisibleWhileTyping(),
            enabled = enabled,
            placeholder = { Text(stringResource(R.string.games_find)) },
            leadingIcon = { IconButton(onSearch, enabled = enabled) { Icon(Icons.Outlined.Search, stringResource(R.string.search)) } },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton({ onQuery("") }) { Icon(Icons.Outlined.Close, stringResource(R.string.clear_search)) }
            }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            singleLine = true,
            shape = GamePillShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            ),
        )
        val shown = GameId.entries.filter { query.isBlank() || names.getValue(it).contains(query.trim(), ignoreCase = true) }
        if (shown.isEmpty()) Text(
            stringResource(R.string.games_find_empty), Modifier.testTag("games_search_empty").padding(8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!english && query.isBlank()) Text(
            stringResource(R.string.games_english_only), Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // The first game is wide; the others sit in pairs. Large text gets one card in each row.
        val lead = if (query.isBlank()) shown.take(1) else emptyList()
        lead.forEach { GameCard(it, states[it], true, enabled, Modifier.fillMaxWidth().oliveAppear(0)) { onPlay(it) } }
        val rest = shown.drop(lead.size)
        rest.chunked(if (large) 1 else 2).forEachIndexed { index, pair ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                pair.forEach { game ->
                    GameCard(game, states[game], pair.size == 1, enabled, Modifier.weight(1f).oliveAppear(index + 1)) { onPlay(game) }
                }
            }
        }
        if (query.isBlank()) Surface(shape = GameCardShape, color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(16.dp)) {
                CoverFigure(streak, stringResource(R.string.games_streak), play = true)
                CoverFigure(totalSolved, stringResource(R.string.games_total_solved), play = true)
            }
        }
    }
}

/** The last seven days. A ring round each date fills with the games solved that day. */
@Composable
private fun DayStrip(day: LocalDate, today: LocalDate, solved: List<Pair<LocalDate, Int>>, enabled: Boolean, onDay: (LocalDate) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val full = remember(locale) { DateTimeFormatter.ofPattern("EEEE d MMMM", locale) }
    val motion = rememberOliveMotion()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (day == today) stringResource(R.string.games_today) else full.format(day),
            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        )
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
            solved.forEach { (date, count) ->
                val picked = date == day
                val ring = remember { Animatable(if (motion) 0f else count.toFloat() / GameId.entries.size) }
                LaunchedEffect(count) {
                    ring.animateTo(count.toFloat() / GameId.entries.size, if (motion) tween(800, 200, LinearOutSlowInEasing) else snap())
                }
                val spoken = "${full.format(date)}, ${stringResource(R.string.games_solved_of, count, GameId.entries.size)}"
                Surface(
                    { onDay(date) },
                    Modifier.weight(1f).testTag("games_day_${today.toEpochDay() - date.toEpochDay()}").semantics {
                        contentDescription = spoken
                        selected = picked
                    },
                    enabled, GameCardShape, if (picked) colors.primary else Color.Transparent, if (picked) colors.onPrimary else colors.onSurface,
                ) {
                    Column(
                        Modifier.padding(vertical = 8.dp).clearAndSetSemantics { },
                        Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
                    ) {
                        Text(date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale), style = MaterialTheme.typography.labelLarge)
                        val track = if (picked) colors.onPrimary.copy(alpha = .35f) else colors.outlineVariant
                        val done = if (picked) colors.onPrimary else colors.primary
                        Box(contentAlignment = Alignment.Center) {
                            Canvas(Modifier.size(38.dp)) {
                                val wide = 3.5.dp.toPx()
                                val inset = Offset(wide / 2, wide / 2)
                                val room = Size(size.width - wide, size.height - wide)
                                drawArc(track, 0f, 360f, false, inset, room, style = Stroke(wide))
                                if (ring.value > 0f) drawArc(done, -90f, 360f * ring.value, false, inset, room, style = Stroke(wide, cap = StrokeCap.Round))
                            }
                            Text("${date.dayOfMonth}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GameCard(game: GameId, state: GameState?, wide: Boolean, enabled: Boolean, modifier: Modifier, onPlay: () -> Unit) {
    val result = state?.result
    val name = stringResource(game.title)
    val status = when {
        result?.won == true -> stringResource(R.string.games_solved)
        result != null -> stringResource(R.string.games_missed)
        state?.started == true -> stringResource(R.string.games_continue)
        else -> stringResource(R.string.games_play)
    }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .965f else 1f, spring(.5f, 700f), label = "game card")
    val spokenStars = if (result?.won == true) stringResource(R.string.games_stars_spoken, result.stars) else ""
    Surface(
        onPlay,
        modifier.scale(press).testTag("games_card_${game.key}").semantics { contentDescription = "$name, $status $spokenStars" },
        enabled, GameCardShape, game.tone(), Color.White, interactionSource = source,
    ) {
        val foot: @Composable () -> Unit = {
            if (result?.won == true) Canvas(Modifier.size(66.dp, 22.dp)) {
                repeat(3) { star ->
                    val at = Offset(size.height / 2 + star * size.height, size.height / 2)
                    drawCoverStar(at, size.height * .44f, if (star < result.stars) Color.White else Color.White.copy(alpha = .3f))
                }
            } else Surface(shape = GamePillShape, color = if (result == null) Color.White else Color.White.copy(alpha = .22f), contentColor = if (result == null) game.color else Color.White) {
                Row(Modifier.padding(start = 10.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (result == null) Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                    Text(status, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
        val words: @Composable () -> Unit = {
            Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(stringResource(game.line), style = MaterialTheme.typography.bodyMedium)
        }
        if (wide) Row(
            Modifier.fillMaxWidth().padding(18.dp).clearAndSetSemantics { },
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                words()
                Spacer(Modifier.size(12.dp))
                foot()
            }
            GameArt(game, Modifier.size(92.dp))
        } else Column(Modifier.fillMaxWidth().heightIn(min = 176.dp).padding(16.dp).clearAndSetSemantics { }) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) {
                GameArt(game, Modifier.size(54.dp))
                foot()
            }
            Spacer(Modifier.weight(1f).heightIn(min = 12.dp))
            words()
        }
    }
}
