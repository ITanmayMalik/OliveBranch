// The Sudoku page: a 9 by 9 board, a number pad with how many are left, pencil notes, undo, delete and hint.
package com.olive.app.ui.covers.games

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.rememberOliveMotion
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** Board size limit, so the page stays calm on large screens. */
private val BoardMax = 400.dp

/** Game state for one day. [undo] holds earlier steps, newest last. */
private class SudokuSession(puzzle: SudokuPuzzle, saved: String?) {
    private val restored = SudokuLogic.decode(saved)?.takeIf { (b, _) ->
        (0 until 81).all { puzzle.clues[it] == 0 || b.values[it] == puzzle.clues[it] }
    }
    var board by mutableStateOf(restored?.first ?: SudokuBoard(puzzle.clues.copyOf(), IntArray(81)))
    var undo by mutableStateOf(restored?.second ?: emptyList<SudokuBoard>())
}

@Composable
internal fun SudokuGame(run: GameRun, modifier: Modifier = Modifier) {
    val puzzle = remember(run.puzzle) { SudokuLogic.parse(run.puzzle) }
    if (puzzle == null) {
        Box(modifier.fillMaxSize().padding(16.dp), Alignment.Center) {
            Text(stringResource(R.string.games_sudoku_unavailable), textAlign = TextAlign.Center)
        }
        return
    }
    val session = remember(run.day, run.puzzle) { SudokuSession(puzzle, run.saved) }
    val finished = run.result != null
    val shown = if (finished) SudokuBoard(puzzle.solution.copyOf(), IntArray(81), run.result?.count ?: 0) else session.board
    val solved = SudokuLogic.solved(puzzle, shown.values)
    val motion = run.motion && rememberOliveMotion()
    val interactive = run.enabled && !finished && !solved
    val haptic = LocalHapticFeedback.current
    val message = rememberGameMessage()
    val pickText = stringResource(R.string.games_sudoku_pick_cell)
    val wrongText = stringResource(R.string.games_sudoku_wrong)
    val hintText = stringResource(R.string.games_sudoku_hint_used)
    var selected by remember(run.day) { mutableIntStateOf(-1) }
    var notesOn by remember(run.day) { mutableStateOf(false) }
    var lastCell by remember(run.day) { mutableIntStateOf(-1) }
    var wrongCell by remember(run.day) { mutableIntStateOf(-1) }
    var rippleUnit by remember(run.day) { mutableIntStateOf(-1) }
    var pops by remember(run.day) { mutableIntStateOf(0) }
    var shakes by remember(run.day) { mutableIntStateOf(0) }
    var ripples by remember(run.day) { mutableIntStateOf(0) }
    var justSolved by remember(run.day) { mutableStateOf(false) }
    val done = remember(run.day) { mutableStateOf(false) }
    val pop = remember { Animatable(1f) }
    val shake = remember { Animatable(0f) }
    val ripple = remember { Animatable(0f) }
    val wave = remember { Animatable(0f) }
    val shakePx = with(LocalDensity.current) { 6.dp.toPx() }

    LaunchedEffect(pops) {
        if (motion && pops > 0) {
            pop.snapTo(.6f)
            pop.animateTo(1f, spring(dampingRatio = .4f, stiffness = 600f))
        }
    }
    LaunchedEffect(shakes) {
        if (motion && shakes > 0) {
            shake.snapTo(0f)
            shake.animateTo(1f, tween(420, easing = LinearEasing))
        }
    }
    LaunchedEffect(ripples) {
        if (motion && ripples > 0) {
            ripple.snapTo(0f)
            ripple.animateTo(1f, tween(650))
        }
    }
    // The win is saved with the board, so a restored finished board ends at once, without the wave.
    LaunchedEffect(solved, finished) {
        if (solved && !finished && !done.value) {
            done.value = true
            if (justSolved && motion) {
                wave.snapTo(0f)
                wave.animateTo(1f, tween(900))
            }
            run.finish(GameResult(SudokuLogic.stars(shown.mistakes), shown.mistakes), null)
        }
    }

    fun commit(next: SudokuBoard, previous: SudokuBoard) {
        session.undo = session.undo + previous
        session.board = next
        run.save(SudokuLogic.encode(next, session.undo))
    }

    fun digit(d: Int) {
        if (!interactive) return
        val at = selected
        if (at < 0) {
            message.show(pickText)
            return
        }
        val before = session.board
        if (notesOn) {
            val next = SudokuLogic.toggleNote(puzzle, before, at, d) ?: return
            commit(next, before)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            return
        }
        val next = SudokuLogic.enter(puzzle, before, at, d) ?: return
        commit(next, before)
        if (next.mistakes > before.mistakes) {
            wrongCell = at
            shakes++
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            message.show(wrongText)
            return
        }
        lastCell = at
        pops++
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val newUnits = SudokuLogic.completedUnits(puzzle, next.values) - SudokuLogic.completedUnits(puzzle, before.values)
        if (newUnits.isNotEmpty()) {
            rippleUnit = newUnits.first()
            ripples++
        }
        if (SudokuLogic.solved(puzzle, next.values)) {
            justSolved = true
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    fun erase() {
        if (!interactive || selected < 0) return
        val before = session.board
        val next = SudokuLogic.erase(puzzle, before, selected) ?: return
        commit(next, before)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun hint() {
        if (!interactive) return
        val at = SudokuLogic.hintSquare(puzzle, session.board, selected)
        val before = session.board
        val next = SudokuLogic.hint(puzzle, before, at) ?: return
        commit(next, before)
        selected = at
        lastCell = at
        pops++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        message.show(hintText)
        if (SudokuLogic.solved(puzzle, next.values)) justSolved = true
    }

    fun undo() {
        if (!interactive || session.undo.isEmpty()) return
        val step = session.undo.last()
        session.undo = session.undo.dropLast(1)
        session.board = SudokuBoard(step.values, step.notes, session.board.mistakes)
        run.save(SudokuLogic.encode(session.board, session.undo))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    val levelText = when (puzzle.level) {
        "easy" -> stringResource(R.string.games_sudoku_easy)
        "medium" -> stringResource(R.string.games_sudoku_medium)
        else -> stringResource(R.string.games_sudoku_hard)
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Surface(shape = GamePillShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Text(
                    levelText,
                    Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("games_sudoku_level"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                stringResource(R.string.games_count_mistakes, shown.mistakes),
                Modifier.testTag("games_sudoku_mistakes"),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) {
            SudokuBoardView(
                puzzle = puzzle,
                board = shown,
                side = maxWidth.coerceAtMost(BoardMax),
                chosen = selected,
                interactive = interactive,
                lastCell = lastCell,
                wrongCell = wrongCell,
                rippleUnit = rippleUnit,
                pop = pop,
                shake = shake,
                ripple = ripple,
                wave = wave,
                shakePx = shakePx,
                onChoose = { if (interactive) selected = it },
            )
        }
        GameMessageLine(message)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            GameButton(stringResource(R.string.games_undo), { undo() }, Modifier.testTag("games_sudoku_undo"), interactive && session.undo.isNotEmpty())
            GameButton(stringResource(R.string.games_delete), { erase() }, Modifier.testTag("games_sudoku_erase"), interactive && selected >= 0)
            GameButton(stringResource(R.string.games_hint), { hint() }, Modifier.testTag("games_sudoku_hint"), interactive)
            NotesToggle(notesOn, interactive) { notesOn = !notesOn }
        }
        NumberPad(puzzle, shown, interactive) { digit(it) }
    }
}

@Composable
private fun SudokuBoardView(
    puzzle: SudokuPuzzle,
    board: SudokuBoard,
    side: Dp,
    chosen: Int,
    interactive: Boolean,
    lastCell: Int,
    wrongCell: Int,
    rippleUnit: Int,
    pop: Animatable<Float, AnimationVector1D>,
    shake: Animatable<Float, AnimationVector1D>,
    ripple: Animatable<Float, AnimationVector1D>,
    wave: Animatable<Float, AnimationVector1D>,
    shakePx: Float,
    onChoose: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalOliveDark.current
    val conflicts = remember(board.values.contentHashCode()) { SudokuLogic.conflicts(board.values) }
    val chosenValue = if (chosen >= 0) board.values[chosen] else 0
    val thin = if (dark) Color(0xFF3B4466) else Color(0xFFC9CFE0)
    val thick = colors.onSurface.copy(alpha = .5f)
    val emptyText = stringResource(R.string.games_sudoku_cell_empty)
    Column(Modifier.size(side).testTag("games_sudoku_board")) {
        for (r in 0 until 9) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                for (c in 0 until 9) {
                    val i = r * 9 + c
                    val value = board.values[i]
                    val given = puzzle.clues[i] != 0
                    val wrong = value != 0 && value != puzzle.solution[i]
                    val state = when {
                        value == 0 -> emptyText
                        given -> stringResource(R.string.games_sudoku_cell_given_value, value)
                        wrong -> stringResource(R.string.games_sudoku_cell_wrong_value, value)
                        else -> stringResource(R.string.games_sudoku_cell_filled_value, value)
                    }
                    val spoken = stringResource(R.string.games_sudoku_cell_spoken, r + 1, c + 1, state)
                    val tint: Color? = when {
                        i == chosen -> colors.primary.copy(alpha = .30f)
                        chosenValue != 0 && value == chosenValue -> colors.primary.copy(alpha = .16f)
                        chosen >= 0 && (SudokuLogic.row(chosen) == r || SudokuLogic.col(chosen) == c || SudokuLogic.box(chosen) == SudokuLogic.box(i)) ->
                            colors.primary.copy(alpha = .07f)
                        else -> null
                    }
                    val base = if (SudokuLogic.box(i) % 2 == 0) colors.surfaceContainer else colors.surfaceContainerHigh
                    val inRipple = rippleUnit >= 0 && SudokuLogic.inUnit(i, rippleUnit)
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .graphicsLayer {
                                val s = if (i == lastCell) pop.value else 1f
                                scaleX = s
                                scaleY = s
                                translationX = if (i == wrongCell) wobble(shake.value * 18.85f) * (1f - shake.value) * shakePx else 0f
                            }
                            .background(base)
                            .drawBehind {
                                if (tint != null) drawRect(tint)
                                if (inRipple) drawRect(colors.primary.copy(alpha = .22f * wobble(ripple.value * 3.1416f).coerceAtLeast(0f)))
                                if (wave.value in 0.001f..0.999f && lastCell >= 0) {
                                    val front = wave.value * 12f
                                    val dr = (r - SudokuLogic.row(lastCell)).toFloat()
                                    val dc = (c - SudokuLogic.col(lastCell)).toFloat()
                                    val dist = sqrt(dr * dr + dc * dc)
                                    val near = (1f - abs(front - dist) / 1.6f).coerceIn(0f, 1f)
                                    if (near > 0f) drawRect(colors.primary.copy(alpha = .35f * near))
                                }
                                drawCellLines(r, c, thin, thick)
                            }
                            .testTag("games_sudoku_cell_$i")
                            .semantics {
                                contentDescription = spoken
                                selected = i == chosen
                                role = Role.Button
                            }
                            .clickable(enabled = interactive) { onChoose(i) },
                        Alignment.Center,
                    ) {
                        if (value == 0 && board.notes[i] != 0) PencilMarks(board.notes[i], colors.onSurfaceVariant)
                        if (value != 0) {
                            val ink = when {
                                wrong || i in conflicts -> GamesColor.wrong
                                given -> colors.onSurface
                                else -> colors.primary.asInk()
                            }
                            Text(
                                "$value",
                                fontWeight = if (given) FontWeight.Bold else FontWeight.SemiBold,
                                style = MaterialTheme.typography.titleLarge,
                                color = ink,
                                textDecoration = if (wrong || i in conflicts) TextDecoration.Underline else null,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Sine of a value in radians, as a float. */
private fun wobble(x: Float): Float = sin(x.toDouble()).toFloat()

/** Thick lines on the right and bottom of each box, thin lines between squares. */
private fun DrawScope.drawCellLines(r: Int, c: Int, thin: Color, thick: Color) {
    val t = 1.dp.toPx()
    val h = 2.dp.toPx()
    drawLine(
        if (c % 3 == 2) thick else thin, Offset(size.width, 0f), Offset(size.width, size.height),
        if (c % 3 == 2) h else t, StrokeCap.Butt,
    )
    drawLine(
        if (r % 3 == 2) thick else thin, Offset(0f, size.height), Offset(size.width, size.height),
        if (r % 3 == 2) h else t, StrokeCap.Butt,
    )
}

/** Up to nine small pencil numbers in a 3 by 3 grid. */
@Composable
private fun PencilMarks(notes: Int, ink: Color) {
    Column(Modifier.fillMaxSize().padding(2.dp), verticalArrangement = Arrangement.SpaceEvenly) {
        for (row in 0 until 3) {
            Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                for (col in 0 until 3) {
                    val d = row * 3 + col + 1
                    Box(Modifier.weight(1f), Alignment.Center) {
                        if (notes and (1 shl d) != 0) Text("$d", fontSize = 9.sp, color = ink, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** A pill switch with a sliding thumb, for pencil notes. */
@Composable
private fun NotesToggle(on: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val thumb by animateDpAsState(if (on) 20.dp else 2.dp, spring(.7f, 500f), label = "sudoku thumb")
    val track by animateColorAsState(if (on) colors.primary else colors.surfaceVariant, tween(200), label = "sudoku track")
    val state = stringResource(if (on) R.string.games_sudoku_on else R.string.games_sudoku_off)
    Row(
        Modifier.clip(GamePillShape)
            .clickable(enabled = enabled, role = Role.Switch, onClick = onToggle)
            .testTag("games_sudoku_notes")
            .semantics { stateDescription = state }
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.games_sudoku_notes), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Box(Modifier.padding(start = 8.dp).size(width = 44.dp, height = 24.dp).clip(GamePillShape).background(track)) {
            Box(Modifier.offset(x = thumb, y = 2.dp).size(20.dp).clip(CircleShape).background(Color.White))
        }
    }
}

/** Digits 1 to 9, each with how many are still to place. */
@Composable
private fun NumberPad(puzzle: SudokuPuzzle, board: SudokuBoard, enabled: Boolean, onDigit: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        for (d in 1..9) {
            val left = SudokuLogic.left(puzzle, board, d)
            val spoken = stringResource(R.string.games_sudoku_pad, d, left)
            Surface(
                { onDigit(d) },
                Modifier.weight(1f).height(60.dp).testTag("games_sudoku_key_$d").semantics { contentDescription = spoken },
                enabled && left > 0,
                GameTileShape,
                colors.surfaceContainer,
                colors.onSurface,
                border = BorderStroke(1.dp, if (left > 0) colors.outline else colors.outlineVariant),
            ) {
                Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text("$d", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("$left", fontSize = 11.sp, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}
