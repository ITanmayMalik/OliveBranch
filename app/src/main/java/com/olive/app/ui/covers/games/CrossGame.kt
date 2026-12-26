// The crosswords: Quick Cross (5 by 5) and Big Cross (9 by 9 to 11 by 11) share one board.
package com.olive.app.ui.covers.games

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.LocalizedIcon as Icon
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** The big crossword, 9 by 9 to 11 by 11. */
@Composable
internal fun CrossGame(run: GameRun, modifier: Modifier = Modifier) = CrossPlay(run, GameId.CROSS, modifier)

/** The quick crossword, 5 by 5. */
@Composable
internal fun QuickGame(run: GameRun, modifier: Modifier = Modifier) = CrossPlay(run, GameId.QUICK, modifier)

private val FixedHeight = 360.dp

@Composable
private fun CrossPlay(run: GameRun, game: GameId, modifier: Modifier) {
    GamesTheme(accent = game.color) {
        val puzzle = remember(run.puzzle) { parseCross(run.puzzle) }
        if (puzzle == null) {
            Box(modifier.fillMaxSize(), Alignment.Center) {
                Text(stringResource(R.string.games_cross_missing), textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
            }
            return@GamesTheme
        }
        val board = remember(run.day, run.puzzle) { CrossBoard(puzzle, run.saved) }
        CrossBoardPage(run, game, puzzle, board, modifier)
    }
}

@Composable
private fun CrossBoardPage(run: GameRun, game: GameId, puzzle: CrossPuzzle, board: CrossBoard, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val fullWrongText = stringResource(R.string.games_cross_full_wrong)
    val noWrongText = stringResource(R.string.games_cross_no_wrong)
    val someWrongText = stringResource(R.string.games_cross_some_wrong)
    val motion = run.motion
    val n = puzzle.size
    val shown = run.result != null

    var tick by remember(board) { mutableIntStateOf(0) }
    var selected by remember(board) { mutableIntStateOf(puzzle.solution.indexOfFirst { it != '#' }) }
    var across by remember(board) { mutableStateOf(true) }
    var listOpen by remember(board) { mutableStateOf(false) }
    var finished by remember(board) { mutableStateOf(false) }
    var rippleOn by remember(board) { mutableStateOf(emptySet<Int>()) }
    var forward by remember(board) { mutableStateOf(true) }
    val message = rememberGameMessage()
    val wave = remember(board) { Animatable(0f) }
    val ripple = remember(board) { Animatable(0f) }
    val shake = remember(board) { Animatable(0f) }
    val enabled = run.enabled && !shown && !finished

    // Read here so the board redraws after each change to its letters.
    @Suppress("UNUSED_VARIABLE")
    val changes = tick

    fun changed() {
        tick++
        if (!shown) run.save(board.encode())
    }

    fun endPuzzle() {
        if (finished) return
        finished = true
        rippleOn = (0 until puzzle.cellCount).filter { puzzle.isWhite(it) }.toSet()
        scope.launch {
            if (motion) wave.animateTo(1f, tween(850))
            run.finish(GameResult(board.stars, board.checks), null)
        }
    }

    fun shakeBoard() {
        if (!motion) return
        scope.launch {
            for (v in listOf(-1f, 1f, -.8f, .8f, -.4f, .4f, 0f)) shake.animateTo(v, tween(45))
        }
    }

    fun goTo(entry: CrossEntry) {
        across = entry.across
        selected = entry.start
        forward = true
    }

    // A puzzle that was solved but not yet finished (the app was left during the animation) ends at once.
    LaunchedEffect(board) {
        if (!shown && board.solved && !finished) endPuzzle()
    }

    fun typeLetter(ch: Char) {
        if (!enabled || !puzzle.isWhite(selected)) return
        board.type(selected, ch)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        selected = board.nextEmptyInWord(selected, across)
        forward = true
        changed()
        if (board.complete) {
            if (board.solved) {
                endPuzzle()
            } else {
                message.show(fullWrongText)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                shakeBoard()
            }
        }
    }

    fun deleteLetter() {
        if (!enabled) return
        if (board.letters[selected] != ' ') {
            board.clear(selected)
        } else {
            val prev = board.nextInWord(selected, across, forward = false) ?: return
            board.clear(prev)
            selected = prev
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        forward = false
        changed()
    }

    fun checkNow() {
        if (!enabled) return
        val bad = board.check()
        changed()
        if (bad.isEmpty() && board.solved) {
            endPuzzle()
            return
        }
        if (bad.isEmpty()) {
            message.show(noWrongText)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else {
            message.show(someWrongText)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            shakeBoard()
        }
        val correct = board.correctEntries().flatMap { puzzle.cellsOf(it) }.toSet()
        rippleOn = correct
        if (motion && correct.isNotEmpty()) scope.launch {
            ripple.snapTo(0f)
            ripple.animateTo(1f, tween(520))
        }
    }

    fun tapCell(index: Int) {
        if (!enabled || !puzzle.isWhite(index)) return
        if (index == selected) {
            if (puzzle.entryAt(index, !across) != null) across = !across
        } else {
            selected = index
            if (puzzle.entryAt(index, across) == null) across = !across
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    val current = puzzle.entryAt(selected, across) ?: puzzle.inOrder.first()
    val wordCells = puzzle.cellsOf(current).toSet()
    val letterAt = { i: Int -> if (shown) puzzle.solution[i] else board.letters[i] }
    val tagPrefix = "games_${game.key}"

    BoxWithConstraints(modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp)) {
        val side = minOf(maxWidth, (maxHeight - FixedHeight).coerceAtLeast(200.dp))
        val shakePx = with(density) { 8.dp.toPx() }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GameMessageLine(message)
            Column(
                Modifier.size(side).graphicsLayer { translationX = shake.value * shakePx }.testTag("${tagPrefix}_grid"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (r in 0 until n) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (c in 0 until n) {
                            val i = r * n + c
                            CrossCell(
                                tag = "${tagPrefix}_cell_$i",
                                row = r,
                                col = c,
                                size = n,
                                black = !puzzle.isWhite(i),
                                letter = if (puzzle.isWhite(i)) letterAt(i) else ' ',
                                number = numberAt(puzzle, i),
                                wrong = board.wrong[i],
                                selected = i == selected,
                                inWord = i in wordCells,
                                enabled = enabled,
                                motion = motion,
                                wave = wave,
                                ripple = ripple,
                                rippling = i in rippleOn,
                                modifier = Modifier.weight(1f),
                                onTap = { tapCell(i) },
                            )
                        }
                    }
                }
            }
            ClueBar(
                entry = current,
                forward = forward,
                onPrev = { goTo(board.neighbour(current, forward = false)); forward = false },
                onNext = { goTo(board.neighbour(current, forward = true)); forward = true },
                tag = "${tagPrefix}_clue_bar",
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                GameButton(
                    stringResource(R.string.games_cross_clues),
                    onClick = { listOpen = true },
                    modifier = Modifier.testTag("${tagPrefix}_clues"),
                    icon = Icons.AutoMirrored.Filled.List,
                )
                GameButton(
                    stringResource(R.string.games_check),
                    onClick = { checkNow() },
                    modifier = Modifier.testTag("${tagPrefix}_check"),
                    enabled = enabled,
                    strong = true,
                    icon = Icons.Filled.Check,
                )
            }
            GameKeyboard(enabled = enabled, onLetter = { typeLetter(it) }, onDelete = { deleteLetter() })
        }
        androidx.activity.compose.BackHandler(listOpen && run.enabled) { listOpen = false }
        if (listOpen) {
            ClueList(
                puzzle = puzzle,
                onPick = { goTo(it); listOpen = false },
                onClose = { listOpen = false },
                tag = "${tagPrefix}_clue_list",
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/** The clue number of a cell that starts a word, or null. */
private fun numberAt(puzzle: CrossPuzzle, index: Int): Int? = puzzle.entries.firstOrNull { it.start == index }?.number

@Composable
private fun CrossCell(
    tag: String,
    row: Int,
    col: Int,
    size: Int,
    black: Boolean,
    letter: Char,
    number: Int?,
    wrong: Boolean,
    selected: Boolean,
    inWord: Boolean,
    enabled: Boolean,
    motion: Boolean,
    wave: Animatable<Float, AnimationVector1D>,
    ripple: Animatable<Float, AnimationVector1D>,
    rippling: Boolean,
    modifier: Modifier,
    onTap: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val pop = remember { Animatable(1f) }
    var known by remember { mutableStateOf<Char?>(null) }
    LaunchedEffect(letter) {
        if (known != null && letter != ' ' && motion) {
            pop.snapTo(.7f)
            pop.animateTo(1f, spring(.45f, 600f))
        }
        known = letter
    }
    val waveDelay = (row + col).toFloat() / (2f * (size - 1))
    val fill = when {
        black -> if (LocalOliveDark.current) androidx.compose.ui.graphics.Color(0xFF060914) else colors.onSurface
        selected -> colors.primary
        inWord -> colors.primaryContainer
        else -> colors.surfaceContainerLowest
    }
    val ink = when {
        black -> fill
        selected -> colors.onPrimary
        else -> colors.onSurface
    }
    val state = when {
        letter == ' ' -> stringResource(R.string.games_cross_empty)
        wrong -> stringResource(R.string.games_cross_wrong)
        else -> stringResource(R.string.games_cross_letter, letter.toString())
    }
    val position = stringResource(R.string.games_cross_cell, row + 1, col + 1)
    val description = if (black) "" else "$position, $state"
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer {
                val t = ((wave.value - waveDelay * .5f) / .5f).coerceIn(0f, 1f)
                val s = pop.value * (1f + .14f * sin(PI.toFloat() * t))
                scaleX = s
                scaleY = s
            }
            .background(fill, GameTileShape)
            .then(if (wrong) Modifier.border(2.dp, colors.error, GameTileShape) else Modifier)
            .drawBehind {
                if (rippling && !black && motion) {
                    val local = ((ripple.value - waveDelay * .4f) / .6f).coerceIn(0f, 1f)
                    val alpha = sin(PI.toFloat() * local) * .55f
                    if (alpha > 0f) drawRect(colors.primary, alpha = alpha)
                }
            }
            .semantics { contentDescription = description }
            .testTag(tag)
            .then(if (black) Modifier else Modifier.clickable(enabled = enabled, onClick = onTap)),
        Alignment.Center,
    ) {
        if (number != null && !black) {
            Text(
                "$number", Modifier.align(Alignment.TopStart).padding(start = 3.dp, top = 1.dp),
                color = ink, fontSize = 9.sp, fontWeight = FontWeight.Bold,
            )
        }
        if (!black) {
            Text(
                if (letter == ' ') "" else letter.toString(),
                color = if (wrong && !selected) colors.error else ink,
                fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ClueBar(entry: CrossEntry, forward: Boolean, onPrev: () -> Unit, onNext: () -> Unit, tag: String) {
    val colors = MaterialTheme.colorScheme
    val direction = stringResource(if (entry.across) R.string.games_cross_across else R.string.games_cross_down)
    val label = stringResource(R.string.games_cross_clue_label, entry.number, direction)
    Surface(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag(tag),
        shape = GameCardShape,
        color = colors.surfaceContainer,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ArrowButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.games_cross_prev), onPrev, "${tag}_prev")
            AnimatedContent(
                targetState = entry,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                transitionSpec = {
                    if (forward) {
                        (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut())
                    } else {
                        (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { it / 3 } + fadeOut())
                    }
                },
                label = "clue",
            ) { shownEntry ->
                Column(Modifier.semantics { contentDescription = label }) {
                    Text(
                        stringResource(R.string.games_cross_clue_label, shownEntry.number, direction),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = colors.primary.asInk(),
                    )
                    Text(shownEntry.clue, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                }
            }
            ArrowButton(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.games_cross_next), onNext, "${tag}_next")
        }
    }
}

@Composable
private fun ArrowButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit, tag: String) {
    Box(
        Modifier.size(48.dp).clickable(onClick = onClick).testTag(tag).semantics { contentDescription = description },
        Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(26.dp))
    }
}

/** All clues, in a panel over the page. Tap a clue to go to its word. */
@Composable
private fun ClueList(puzzle: CrossPuzzle, onPick: (CrossEntry) -> Unit, onClose: () -> Unit, tag: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.testTag(tag), color = colors.background) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.games_cross_all_clues),
                    Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
                GameButton(stringResource(R.string.games_cross_close), onClick = onClose, modifier = Modifier.testTag("${tag}_close"))
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                for (across in listOf(true, false)) {
                    Text(
                        stringResource(if (across) R.string.games_cross_across else R.string.games_cross_down),
                        Modifier.padding(top = 12.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.primary.asInk(),
                    )
                    puzzle.inOrder.filter { it.across == across }.forEach { entry ->
                        Surface(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { onPick(entry) }
                                .semantics { contentDescription = "${entry.number}. ${entry.clue}" },
                            shape = GameTileShape,
                            color = colors.surfaceContainer,
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text("${entry.number}", fontWeight = FontWeight.Bold, color = colors.primary.asInk())
                                Text("  " + entry.clue, color = colors.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
}
