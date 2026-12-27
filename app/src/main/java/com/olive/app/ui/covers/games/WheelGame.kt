// Word Wheel: make words of four letters or more from seven letters on a wheel. Every word must use the centre letter.
package com.olive.app.ui.covers.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.shared.LocalizedIcon as Icon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

private typealias WheelAnim = Animatable<Float, AnimationVector1D>

@Composable
internal fun WheelGame(run: GameRun, modifier: Modifier = Modifier) {
    val puzzle = remember(run.day) { parseWheel(run.puzzle) }
    if (puzzle == null || puzzle.total == 0) {
        Box(modifier.fillMaxSize().navigationBarsPadding().padding(16.dp).testTag("games_wheel"), Alignment.Center) {
            Text(stringResource(R.string.games_wheel_missing), textAlign = TextAlign.Center)
        }
        return
    }
    WheelBoard(run, puzzle, modifier)
}

@Composable
private fun WheelBoard(run: GameRun, puzzle: WheelPuzzle, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val tooShort = stringResource(R.string.games_too_short)
    val notWord = stringResource(R.string.games_not_word)
    val already = stringResource(R.string.games_already_found)
    val noCentre = stringResource(R.string.games_wheel_no_centre, puzzle.centre.uppercaseChar().toString())
    val restored = remember(run.day) { wheelRestore(run.saved, puzzle) ?: (emptyList<String>() to "") }
    var found by remember(run.day) { mutableStateOf(restored.first) }
    var typing by remember(run.day) { mutableStateOf(restored.second) }
    var ring by remember(run.day) { mutableStateOf(puzzle.outer.toList()) }
    var expanded by remember(run.day) { mutableStateOf(false) }
    var ended by remember(run.day) { mutableStateOf<GameResult?>(null) }
    var animate by remember(run.day) { mutableStateOf(false) }
    var shakes by remember(run.day) { mutableIntStateOf(0) }
    var flyTick by remember(run.day) { mutableIntStateOf(0) }
    var flyPoints by remember(run.day) { mutableIntStateOf(0) }
    val message = rememberGameMessage()
    val spin = remember(run.day) { Animatable(0f) }
    val shake = remember(run.day) { Animatable(0f) }
    val pulse = remember(run.day) { Animatable(1f) }
    val fly = remember(run.day) { Animatable(1f) }
    val celebrate = remember(run.day) { Animatable(0f) }

    val points = wheelPointsOf(found, puzzle)
    val total = puzzle.total
    val stars = wheelStars(points, total)
    val auto = if (wheelDone(points, total)) GameResult(3, found.size) else null
    val outcome = ended ?: auto
    val playing = run.enabled && run.result == null && outcome == null

    LaunchedEffect(shakes) {
        if (shakes == 0 || !run.motion) return@LaunchedEffect
        for (step in listOf(-10f, 10f, -8f, 8f, -4f, 4f, 0f)) shake.animateTo(step, tween(45))
    }
    LaunchedEffect(flyTick) {
        if (flyTick == 0 || !run.motion) return@LaunchedEffect
        fly.snapTo(0f)
        fly.animateTo(1f, tween(800))
    }
    // Ends once. A move that just reached the mark plays the celebration first; a restored day does not.
    LaunchedEffect(outcome) {
        val result = outcome ?: return@LaunchedEffect
        if (run.result != null) return@LaunchedEffect
        if (animate && run.motion) {
            celebrate.snapTo(0f)
            celebrate.animateTo(1f, tween(800, easing = LinearEasing))
        }
        run.finish(result, null)
    }

    fun fail(text: String) {
        message.show(text)
        shakes++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun submit() {
        if (!playing) return
        when (wheelCheck(typing, puzzle, found)) {
            WheelCheck.OK -> {
                val gained = wheelPoints(typing, puzzle.letters)
                found = found + typing
                typing = ""
                run.save(wheelSaved(found, typing))
                animate = true
                flyPoints = gained
                flyTick++
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    if (run.motion) {
                        pulse.snapTo(1.08f)
                        pulse.animateTo(1f, spring(dampingRatio = .5f, stiffness = 700f))
                    }
                }
            }
            WheelCheck.SHORT -> fail(tooShort)
            WheelCheck.NOT_LETTERS, WheelCheck.NOT_WORD -> fail(notWord)
            WheelCheck.NO_CENTRE -> fail(noCentre)
            WheelCheck.FOUND -> fail(already)
        }
    }

    fun type(letter: Char) {
        if (!playing) return
        typing += letter
        run.save(wheelSaved(found, typing))
    }

    fun delete() {
        if (!playing || typing.isEmpty()) return
        typing = typing.dropLast(1)
        run.save(wheelSaved(found, typing))
    }

    fun shuffle() {
        if (!playing) return
        scope.launch {
            if (run.motion) {
                spin.animateTo(360f, tween(700, easing = FastOutSlowInEasing))
                spin.snapTo(0f)
            }
            ring = ring.shuffled()
        }
    }

    fun finishNow() {
        if (!playing || stars < 1) return
        animate = true
        ended = GameResult(stars, found.size)
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp).testTag("games_wheel")) {
            val wheel = minOf(maxWidth - 16.dp, 280.dp)
            Column(
                Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(rememberScrollState()),
                Arrangement.SpaceEvenly,
                Alignment.CenterHorizontally,
            ) {
                WheelProgress(points, total, celebrate, stringResource(R.string.games_wheel_progress, points, total))
                Box(Modifier.fillMaxWidth().height(28.dp), Alignment.Center) {
                    Text(
                        "+$flyPoints",
                        Modifier.graphicsLayer {
                            translationY = -fly.value * 30.dp.toPx()
                            alpha = 1f - fly.value
                        }.testTag("games_wheel_points"),
                        color = GameId.WHEEL.tone(),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                TypedWord(typing, shake, run.motion)
                GameMessageLine(message)
                WheelFace(puzzle.centre, ring, spin, wheel, playing, pulse) { letter ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    type(letter)
                }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    GameButton(
                        stringResource(R.string.games_delete), { delete() }, Modifier.weight(1f), playing && typing.isNotEmpty(),
                    )
                    GameButton(stringResource(R.string.games_shuffle), { shuffle() }, Modifier.weight(1f), playing)
                    GameButton(
                        stringResource(R.string.games_submit), { submit() }, Modifier.weight(1f), playing && typing.length >= WHEEL_MIN, strong = true,
                    )
                }
                GameButton(
                    stringResource(R.string.games_wheel_finish), { finishNow() }, Modifier.fillMaxWidth(), playing && stars >= 1, strong = true,
                )
                FoundWords(found, expanded, { expanded = !expanded })
            }
        }
    }
}

/** Progress towards the three stars, with a mark at each star and the points in words. */
@Composable
private fun WheelProgress(points: Int, total: Int, celebrate: WheelAnim, description: String) {
    val colors = MaterialTheme.colorScheme
    val tone = GameId.WHEEL.tone()
    val share by animateFloatAsState(min(1f, points.toFloat() / total), spring(.8f, 300f), label = "wheel progress")
    BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = description }) {
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(10.dp).clip(GamePillShape).background(colors.surfaceContainerHigh)) {
            Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(tone))
        }
        WHEEL_MARKS.forEachIndexed { i, mark ->
            val reached = points * 100 >= total * mark
            Icon(
                if (reached) Icons.Filled.Star else Icons.Outlined.StarOutline,
                null,
                Modifier.align(Alignment.CenterStart).offset(x = maxWidth * (mark / 100f) - 12.dp).size(24.dp)
                    .graphicsLayer {
                        val bump = if (i < wheelStars(points, total)) sin(celebrate.value * PI).toFloat() else 0f
                        scaleX = 1f + .3f * bump
                        scaleY = scaleX
                    },
                tint = if (reached) GamesColor.star else colors.outline,
            )
        }
    }
}

/** The word being typed. Each letter pops in when it is added; a wrong word shakes it. */
@Composable
private fun TypedWord(typing: String, shake: WheelAnim, motion: Boolean) {
    val sway = shake.value
    Row(
        Modifier.heightIn(min = 56.dp).offset { IntOffset(sway.dp.roundToPx(), 0) }.testTag("games_wheel_typed"),
        Arrangement.Center,
        Alignment.CenterVertically,
    ) {
        typing.forEachIndexed { index, letter -> key(index) { LetterPop(letter, motion) } }
    }
}

@Composable
private fun LetterPop(letter: Char, motion: Boolean) {
    val scale = remember { Animatable(if (motion) .4f else 1f) }
    LaunchedEffect(Unit) {
        if (motion) scale.animateTo(1f, spring(dampingRatio = .45f, stiffness = 500f))
    }
    Text(
        letter.uppercaseChar().toString(),
        Modifier.padding(horizontal = 2.dp).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 40.sp,
        fontWeight = FontWeight.Bold,
    )
}

/**
 * The wheel: a large centre letter and six letters around it on a ring. Shuffle turns the ring and mixes the outer letters.
 */
@Composable
private fun WheelFace(
    centre: Char,
    ring: List<Char>,
    spin: WheelAnim,
    wheel: Dp,
    enabled: Boolean,
    pulse: WheelAnim,
    onLetter: (Char) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val button = wheel * .27f
    val centreSize = wheel * .36f
    Box(Modifier.size(wheel).testTag("games_wheel_face")) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(colors.surfaceContainerLow).border(1.dp, colors.outlineVariant, CircleShape))
        LetterCircle(
            centre, true, centreSize, enabled, stringResource(R.string.games_wheel_centre, centre.uppercaseChar().toString()),
            Modifier.align(Alignment.Center).graphicsLayer {
                scaleX = pulse.value
                scaleY = pulse.value
            },
            onLetter,
        )
        ring.forEachIndexed { index, letter ->
            // The position is read during layout, so the spin does not recompose the buttons.
            Box(
                Modifier.size(button).offset {
                    val angle = Math.toRadians(-90.0 + index * 60.0 + spin.value)
                    val half = wheel.toPx() / 2f
                    val radius = half * .7f
                    val size = button.toPx()
                    IntOffset(
                        (half + radius * cos(angle) - size / 2).roundToInt(),
                        (half + radius * sin(angle) - size / 2).roundToInt(),
                    )
                },
            ) {
                LetterCircle(letter, false, button, enabled, stringResource(R.string.games_wheel_letter, letter.uppercaseChar().toString()), Modifier, onLetter)
            }
        }
    }
}

@Composable
private fun LetterCircle(
    letter: Char,
    centre: Boolean,
    size: Dp,
    enabled: Boolean,
    description: String,
    modifier: Modifier,
    onLetter: (Char) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tone = GameId.WHEEL.tone()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .9f else 1f, spring(.5f, 1200f), label = "letter")
    Surface(
        onClick = { onLetter(letter) },
        modifier = modifier.size(size).scale(press).semantics { contentDescription = description }.testTag("games_wheel_letter_${letter.uppercaseChar()}"),
        enabled = enabled,
        shape = CircleShape,
        color = if (centre) tone else colors.surfaceContainer,
        contentColor = if (centre) Color.White else colors.onSurface,
        border = if (centre) null else BorderStroke(2.dp, tone),
        interactionSource = source,
    ) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Text(letter.uppercaseChar().toString(), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Words found so far: one row that scrolls, or every word in a wrapping area when expanded. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoundWords(found: List<String>, expanded: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(stringResource(R.string.games_wheel_found, found.size), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        if (found.size > 4) {
            GameButton(stringResource(if (expanded) R.string.games_wheel_show_less else R.string.games_wheel_show_all), onToggle)
        }
    }
    if (found.isEmpty()) {
        Text(stringResource(R.string.games_wheel_empty), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    } else if (expanded) {
        Column(Modifier.fillMaxWidth().heightIn(max = 200.dp).verticalScroll(rememberScrollState()).testTag("games_wheel_found")) {
            FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                found.forEach { WordChip(it) }
            }
        }
    } else {
        LazyRow(Modifier.fillMaxWidth().height(40.dp).testTag("games_wheel_found"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(found) { WordChip(it) }
        }
    }
}

@Composable
private fun WordChip(word: String) {
    Surface(shape = GamePillShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(word, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontWeight = FontWeight.Bold)
    }
}
