// Morning Puzzles, a set of daily word and logic games that work fully offline.
package com.olive.app.ui.covers.games

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.olive.app.R
import com.olive.app.ui.covers.CoverFigure
import com.olive.app.ui.covers.CoverGameHeader
import com.olive.app.ui.covers.coverSosTaps
import com.olive.app.ui.covers.CoverSettingsPage
import com.olive.app.ui.covers.CoverWinPanel
import com.olive.app.ui.covers.rememberCoverSearchSubmit
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveBackPreview
import com.olive.app.ui.shared.rememberOliveBack
import com.olive.app.ui.shared.requestFocusSafely
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Shows the Morning Puzzles cover. It works without an account and never uses the network.
 *
 * The PIN is asked for after a search for the person's own phrase, a two second hold on the name of an open game,
 * or a double tap on the olive in Settings.
 *
 * @param interactive Whether the cover is in front. Taps are ignored when it is not.
 */
@Composable
internal fun GamesCover(session: SessionViewModel, interactive: Boolean = true) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val accountId = session.coverAccountId ?: "guest"
    val store = remember(context, accountId) { GamesStore(context, accountId) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    var changes by remember(store) { mutableIntStateOf(0) }
    var settingsOpen by remember(accountId) { mutableStateOf(false) }
    // Search text stays in memory only. It is never saved, logged or restored.
    var query by remember(accountId) { mutableStateOf("") }
    // Days back from today, so the page moves on by itself after midnight. An open game keeps its own day.
    var daysBack by rememberSaveable(accountId) { mutableIntStateOf(0) }
    var openGame by rememberSaveable(accountId) { mutableStateOf("") }
    val day = today.minusDays(daysBack.toLong())
    val submitSearch = rememberCoverSearchSubmit(session, interactive) { query = "" }

    LaunchedEffect(interactive) {
        while (interactive) {
            today = LocalDate.now()
            delay(30_000)
        }
    }
    var handledCoverReset by remember { mutableIntStateOf(session.coverReset) }
    LaunchedEffect(interactive, session.coverReset) {
        val resetChanged = session.coverReset != handledCoverReset
        handledCoverReset = session.coverReset
        if (!interactive || resetChanged) {
            settingsOpen = false
            query = ""
        }
    }
    val goBack = { openGame = "" }
    val back = rememberOliveBack(interactive && !settingsOpen && openGame.isNotEmpty(), onBack = goBack)
    val pageFocus = remember { FocusRequester() }
    LaunchedEffect(interactive, settingsOpen, openGame, session.coverReset) {
        if (interactive && !settingsOpen) {
            withFrameNanos { }
            pageFocus.requestFocusSafely()
        }
    }
    val kept = rememberSaveableStateHolder()
    if (settingsOpen) {
        GamesTheme { CoverSettingsPage(session) { settingsOpen = false } }
        return
    }

    val current = parseOpen(openGame)
    var rules by remember(openGame) { mutableStateOf(false) }
    LaunchedEffect(openGame) {
        // The rules come up by themselves the first time a game is opened.
        if (current != null && !store.knowsRules(current.first)) {
            if (motion) delay(350)
            rules = true
        }
    }
    val open: (GameId, LocalDate) -> Unit = { game, date ->
        query = ""
        openGame = "${game.name}|$date"
    }
    GamesTheme(current?.first?.color) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                CoverGameHeader(
                    title = stringResource(current?.first?.title ?: R.string.games_app_name),
                    tag = "games", focus = pageFocus, enabled = interactive,
                    onBack = if (current == null) null else goBack,
                    onDoubleTap = if (current == null) null else ({ session.account.beginDiscreetEntry("Morning Puzzles game") }),
                    onSettings = { settingsOpen = true },
                    sos = Modifier.coverSosTaps(session),
                ) {
                    if (current != null) IconButton({ rules = true }, Modifier.size(48.dp).testTag("games_rules"), interactive) {
                        Icon(Icons.AutoMirrored.Outlined.HelpOutline, stringResource(R.string.games_rules), Modifier.size(26.dp))
                    }
                }
                AnimatedContent(
                    openGame, Modifier.weight(1f).fillMaxWidth().oliveBackPreview(back),
                    transitionSpec = {
                        if (!motion) fadeIn(snap()) togetherWith fadeOut(snap())
                        else {
                            val forward = if (targetState.isEmpty()) -1 else 1
                            (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { forward * it / 8 }) togetherWith fadeOut(tween(120))
                        }
                    },
                    label = "games page",
                ) { shown ->
                    val live = interactive && shown == openGame
                    val game = remember(shown) { parseOpen(shown) }
                    if (game != null) kept.SaveableStateProvider(shown) {
                        GamePage(
                            game.first, game.second, store, live && !rules, motion,
                            onChange = { changes++ },
                            next = remember(shown, changes) {
                                val order = GameId.entries
                                (1 until order.size).map { order[(game.first.ordinal + it) % order.size] }.firstOrNull { store.result(it, game.second) == null }
                            },
                            onNext = { open(it, game.second) },
                            onHome = goBack,
                        )
                    } else {
                        val states = remember(store, day, changes) {
                            GameId.entries.associateWith { GameState(store.result(it, day), store.progress(it, day) != null) }
                        }
                        val week = remember(store, today, changes) {
                            (6L downTo 0L).map { back -> today.minusDays(back) }.map { date -> date to GameId.entries.count { store.result(it, date)?.won == true } }
                        }
                        val streak = remember(store, today, changes) { store.streak(today) }
                        val total = remember(store, changes) { GameId.entries.sumOf(store::solved) }
                        GamesHomePage(
                            day, today, states, week, streak, total, query, live,
                            onDay = { daysBack = (today.toEpochDay() - it.toEpochDay()).toInt() },
                            onQuery = { query = it },
                            onSearch = { if (query.isNotBlank()) submitSearch(query) },
                            onPlay = { open(it, day) },
                        )
                    }
                }
            }
        }
        if (rules && interactive && current != null) Rules(current.first) {
            store.saveKnowsRules(current.first)
            rules = false
        }
    }
}

/** Reads "GAME|date", or null for the first page. */
private fun parseOpen(text: String): Pair<GameId, LocalDate>? = runCatching {
    GameId.valueOf(text.substringBefore('|')) to LocalDate.parse(text.substringAfter('|'))
}.getOrNull()

@Composable
private fun Rules(game: GameId, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.testTag("games_rules_panel"),
        icon = { Surface(shape = GameTileShape, color = game.tone()) { GameArt(game, Modifier.padding(12.dp).size(48.dp)) } },
        title = { Text(stringResource(R.string.games_rules), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) },
        text = {
            Text(
                stringResource(game.how), Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface,
            )
        },
        confirmButton = { GameButton(stringResource(R.string.games_got_it), onClose, Modifier.testTag("games_rules_close"), strong = true) },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
}

/** One game with its clock, its saving and the win screen over it. */
@Composable
private fun GamePage(
    game: GameId,
    day: LocalDate,
    store: GamesStore,
    enabled: Boolean,
    motion: Boolean,
    onChange: () -> Unit,
    next: GameId?,
    onNext: (GameId) -> Unit,
    onHome: () -> Unit,
) {
    val context = LocalContext.current
    val puzzle by produceState<String?>(null, game, day) {
        value = withContext(Dispatchers.IO) { gameLines(context, game.key).forDay(day) }
    }
    val saved = remember(game, day) { store.progress(game, day) }
    var result by remember(game, day) { mutableStateOf(store.result(game, day)) }
    var seconds by remember(game, day) { mutableIntStateOf(result?.seconds ?: store.seconds(game, day)) }
    var panel by remember(game, day) { mutableStateOf(false) }
    var reveal by remember(game, day) { mutableStateOf<String?>(null) }
    val changed by rememberUpdatedState(onChange)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(game, day, enabled, result) {
        // Counts only while the app is really on screen, not behind the lock screen.
        if (enabled && result == null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(1_000)
                seconds++
                store.saveSeconds(game, day, seconds)
            }
        }
    }
    val text = puzzle ?: return
    val run = remember(game, day, text, enabled, result, panel, motion) {
        GameRun(
            day, text, saved, result, enabled && !panel, motion,
            save = {
                store.saveProgress(game, day, it)
                changed()
            },
            finish = { end, answer ->
                if (result == null) {
                    result = end.copy(seconds = seconds).also { store.saveResult(game, day, it) }
                    reveal = answer
                    panel = true
                    changed()
                }
            },
        )
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().then(if (panel) Modifier.clearAndSetSemantics { } else Modifier)) {
            if (game.timed) {
                val clock = "${stringResource(R.string.games_time)} ${gameClock(seconds)}"
                Text(
                    gameClock(seconds),
                    Modifier.fillMaxWidth().semantics { contentDescription = clock },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val body = Modifier.weight(1f).fillMaxWidth()
            when (game) {
                GameId.FIVE -> FiveGame(run, body)
                GameId.GROUPS -> GroupsGame(run, body)
                GameId.QUICK -> QuickGame(run, body)
                GameId.TRAIL -> TrailGame(run, body)
                GameId.WHEEL -> WheelGame(run, body)
                GameId.SUDOKU -> SudokuGame(run, body)
                GameId.LOOP -> LoopGame(run, body)
                GameId.TILES -> TilesGame(run, body)
                GameId.DOTS -> DotsGame(run, body)
                GameId.CROSS -> CrossGame(run, body)
            }
        }
        val end = result
        if (panel && end != null) CoverWinPanel(
            title = stringResource(when (end.stars) { 3 -> R.string.games_win_3; 2 -> R.string.games_win_2; 1 -> R.string.games_win_1; else -> R.string.games_lost }),
            stars = end.stars, starsSpoken = stringResource(R.string.games_stars_spoken, end.stars),
            confetti = GamesColor.confetti, celebrate = true, tag = "games_win",
            top = {
                Surface(color = game.tone()) { Box(Modifier.fillMaxWidth().height(104.dp), Alignment.Center) { GameArt(game, Modifier.size(68.dp)) } }
            },
        ) {
            reveal?.let { Text(stringResource(R.string.games_answer, it), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
            Text(stringResource(game.count, end.count), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth()) {
                CoverFigure(end.seconds, stringResource(R.string.games_time), play = true, format = ::gameClock)
                CoverFigure(remember { store.streak(LocalDate.now()) }, stringResource(R.string.games_streak), play = true)
            }
            if (next != null) GameButton(
                "${stringResource(R.string.games_next)}: ${stringResource(next.title)}", { onNext(next) },
                Modifier.fillMaxWidth().testTag("games_next"), strong = true,
            ) else Text(stringResource(R.string.games_all_done), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                OliveTextButton({ panel = false }, Modifier.testTag("games_see_puzzle")) { Text(stringResource(R.string.games_close), color = MaterialTheme.colorScheme.primary.asInk()) }
                OliveTextButton(onHome, Modifier.testTag("games_win_home")) { Text(stringResource(R.string.games_home), color = MaterialTheme.colorScheme.primary.asInk()) }
            }
        }
    }
}
