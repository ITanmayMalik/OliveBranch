// Five Letters: guess the hidden five letter word in six tries. Each tile shows its colour and a mark, so it is never colour alone.
package com.olive.app.ui.covers.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.shared.LocalOliveDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private typealias FiveAnim = Animatable<Float, AnimationVector1D>

/** Used only if the puzzle line is damaged, so the board still works. */
private const val FIVE_FALLBACK = "house"

/** Each tile turns a little after the one before it. Times are in milliseconds. */
private const val FLIP_STEP = 120f
private const val FLIP_SPAN = 360f
private const val FLIP_TOTAL = 4 * FLIP_STEP + FLIP_SPAN

/** The winning row jumps in turn. */
private const val WAVE_STEP = 90f
private const val WAVE_SPAN = 350f
private const val WAVE_TOTAL = 4 * WAVE_STEP + WAVE_SPAN

private val SHAKE_STEPS = listOf(-10f, 10f, -8f, 8f, -4f, 4f, 0f)

/** How far along its turn one tile is, from 0 to 1, when the row has run for [time] milliseconds. */
private fun stagger(time: Float, col: Int, step: Float, span: Float): Float = ((time - col * step) / span).coerceIn(0f, 1f)

@Composable
internal fun FiveGame(run: GameRun, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val answer = remember(run.day) { run.puzzle.trim().lowercase().takeIf(::isFiveWord) ?: FIVE_FALLBACK }
    val tooShort = stringResource(R.string.games_too_short)
    val notWord = stringResource(R.string.games_not_word)
    val accepted by produceState<Set<String>?>(null, context) {
        value = withContext(Dispatchers.IO) { fiveWordSet(gameLines(context, "five_words")) }
    }
    var state by remember(run.day) { mutableStateOf(fiveRestore(run.saved, answer) ?: FiveState()) }
    // The keyboard takes the colours of a row only once its flip has ended.
    var settled by remember(run.day) { mutableStateOf(state.guesses) }
    var animate by remember(run.day) { mutableStateOf(false) }
    var pops by remember(run.day) { mutableIntStateOf(0) }
    var popCol by remember(run.day) { mutableIntStateOf(0) }
    var shakes by remember(run.day) { mutableIntStateOf(0) }
    val flip = remember(run.day) { Animatable(FLIP_TOTAL) }
    val wave = remember(run.day) { Animatable(WAVE_TOTAL) }
    val pop = remember(run.day) { Animatable(1f) }
    val shake = remember(run.day) { Animatable(0f) }
    val message = rememberGameMessage()
    val outcome = fiveOutcome(state.guesses, answer)
    val playing = run.enabled && run.result == null && outcome == null && accepted != null
    val bestMarks = remember(settled, answer) { fiveBestMarks(settled, answer) }

    LaunchedEffect(pops) {
        if (pops == 0 || !run.motion) return@LaunchedEffect
        pop.snapTo(1.12f)
        pop.animateTo(1f, spring(dampingRatio = .5f, stiffness = 700f))
    }
    LaunchedEffect(shakes) {
        if (shakes == 0 || !run.motion) return@LaunchedEffect
        for (step in SHAKE_STEPS) shake.animateTo(step, tween(45))
    }
    // The day ends once: after the win wave when the move was just made, at once when it was restored.
    LaunchedEffect(outcome) {
        val result = outcome ?: return@LaunchedEffect
        if (run.result != null) return@LaunchedEffect
        if (animate && run.motion) {
            delay(FLIP_TOTAL.toLong())
            if (result.won) {
                wave.snapTo(0f)
                wave.animateTo(WAVE_TOTAL, tween(WAVE_TOTAL.toInt(), easing = LinearEasing))
            } else {
                delay(500)
            }
        }
        run.finish(result, if (result.won) null else answer.uppercase())
    }

    fun submit() {
        val list = accepted ?: return
        if (!playing) return
        val typed = state.typing
        when {
            typed.length < FIVE_LENGTH -> {
                message.show(tooShort)
                shakes++
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            typed !in list -> {
                message.show(notWord)
                shakes++
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            else -> {
                val next = FiveState(state.guesses + typed, "")
                state = next
                run.save(fiveSaved(next))
                animate = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    if (run.motion) {
                        flip.snapTo(0f)
                        flip.animateTo(FLIP_TOTAL, tween(FLIP_TOTAL.toInt(), easing = LinearEasing))
                    } else {
                        flip.snapTo(FLIP_TOTAL)
                    }
                    settled = next.guesses
                }
            }
        }
    }

    fun type(letter: Char) {
        if (!playing || state.typing.length >= FIVE_LENGTH) return
        popCol = state.typing.length
        state = state.copy(typing = state.typing + letter.lowercaseChar())
        pops++
        run.save(fiveSaved(state))
    }

    fun delete() {
        if (!playing || state.typing.isEmpty()) return
        state = state.copy(typing = state.typing.dropLast(1))
        run.save(fiveSaved(state))
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp).testTag("games_five")) {
            val gap = 6.dp
            val tile = minOf((maxWidth - gap * 4) / 5, 62.dp)
            Column(
                Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(rememberScrollState()),
                Arrangement.SpaceEvenly,
                Alignment.CenterHorizontally,
            ) {
                Column(Modifier.testTag("games_five_board"), Arrangement.spacedBy(gap), Alignment.CenterHorizontally) {
                    for (row in 0 until FIVE_TRIES) {
                        val guessed = row < state.guesses.size
                        val typing = row == state.guesses.size && outcome == null
                        val last = row == state.guesses.lastIndex
                        FiveRow(
                            row = row,
                            word = if (guessed) state.guesses[row] else if (typing) state.typing else "",
                            marks = if (guessed) fiveMarks(state.guesses[row], answer) else null,
                            tile = tile,
                            gap = gap,
                            flip = if (guessed && last && animate) flip else null,
                            wave = if (guessed && last && animate && outcome?.won == true) wave else null,
                            shake = if (typing) shake else null,
                            pop = if (typing) pop else null,
                            popCol = popCol,
                        )
                    }
                }
                GameMessageLine(message)
                GameKeyboard(
                    enabled = playing,
                    onLetter = { type(it) },
                    onDelete = { delete() },
                    onEnter = { submit() },
                    look = { letter -> bestMarks[letter.lowercaseChar()]?.let { fiveKeyLook(it) } },
                )
            }
        }
    }
}

/** One row of six tiles. A guessed row has [marks]; the row being typed has none. */
@Composable
private fun FiveRow(
    row: Int,
    word: String,
    marks: List<FiveMark>?,
    tile: Dp,
    gap: Dp,
    flip: FiveAnim?,
    wave: FiveAnim?,
    shake: FiveAnim?,
    pop: FiveAnim?,
    popCol: Int,
) {
    val empty = stringResource(R.string.games_five_empty)
    val typed = stringResource(R.string.games_five_typed)
    val sway = shake?.value ?: 0f
    Row(
        Modifier.offset { IntOffset(sway.dp.roundToPx(), 0) }.testTag("games_five_row_$row"),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (col in 0 until FIVE_LENGTH) {
            val letter = word.getOrNull(col)
            val mark = marks?.get(col)
            // Halfway through its turn a tile changes colour; it is edge on at that moment.
            val turn = flip?.let { stagger(it.value, col, FLIP_STEP, FLIP_SPAN) } ?: 1f
            val shown = if (mark != null && turn >= .5f) mark else null
            val lift = wave?.let { sin(stagger(it.value, col, WAVE_STEP, WAVE_SPAN) * PI).toFloat() } ?: 0f
            val grow = if (pop != null && col == popCol) pop.value else 1f
            val colors = MaterialTheme.colorScheme
            val back = when {
                shown != null -> markColour(shown)
                letter != null -> colors.surfaceContainerHigh
                else -> colors.surfaceContainerLow
            }
            val ink = if (shown != null) markInk(shown) else colors.onSurface
            val state = when {
                shown != null -> stringResource(markWord(shown))
                letter != null -> typed
                else -> empty
            }
            val label = if (letter == null) empty else stringResource(R.string.games_five_tile, letter.uppercaseChar(), state)
            Box(
                Modifier.size(tile)
                    .offset { IntOffset(0, -(lift * 14.dp.toPx()).roundToInt()) }
                    .graphicsLayer {
                        scaleX = grow
                        scaleY = grow * abs(2f * turn - 1f)
                    }
                    .semantics { contentDescription = label }
                    .testTag("games_five_tile_${row}_$col")
                    .clip(GameTileShape)
                    .background(back, GameTileShape)
                    .border(if (letter != null && shown == null) 2.dp else 1.dp, if (letter != null) colors.outline else colors.outlineVariant, GameTileShape),
                Alignment.Center,
            ) {
                if (letter != null) {
                    Text(letter.uppercaseChar().toString(), color = ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                if (shown != null) {
                    // A filled dot for a right place, a ring for another place, nothing for a miss.
                    Canvas(Modifier.align(Alignment.TopEnd).padding(5.dp).size(7.dp)) {
                        val stroke = 1.6.dp.toPx()
                        when (shown) {
                            FiveMark.RIGHT -> drawCircle(ink)
                            FiveMark.NEAR -> drawCircle(ink, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
                            FiveMark.MISS -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun markColour(mark: FiveMark): Color = when (mark) {
    FiveMark.RIGHT -> GamesColor.right
    FiveMark.NEAR -> GamesColor.near
    FiveMark.MISS -> GamesColor.miss
}

/** Near-white text, except dark text on the lighter orange of the night page. */
@Composable
private fun markInk(mark: FiveMark): Color = if (mark == FiveMark.NEAR && LocalOliveDark.current) Color(0xFF1B2033) else Color.White

private fun markWord(mark: FiveMark): Int = when (mark) {
    FiveMark.RIGHT -> R.string.games_five_right
    FiveMark.NEAR -> R.string.games_five_near
    FiveMark.MISS -> R.string.games_five_miss
}

@Composable
private fun fiveKeyLook(mark: FiveMark): KeyLook = KeyLook(markColour(mark), markInk(mark), stringResource(markWord(mark)))
