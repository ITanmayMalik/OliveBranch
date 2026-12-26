// The Letter Loop board: twelve letters on a circle in four arcs, joined by chords into words.
package com.olive.app.ui.covers.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import com.olive.app.R
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/** Solid tints of the four arcs. Each has white letters on it. */
private val LoopArcColours = listOf(Color(0xFF3266C7), Color(0xFFB8741A), Color(0xFF2E7D5B), Color(0xFF7A4FC0))

/** Where the letters are, as a share of the circle's side: the ring radius and the letter width. */
private const val LOOP_RADIUS = .40f
private const val LOOP_LETTER = .15f

private val LoopSaver = Saver<LoopPlay, String>(save = { it.encode() }, restore = { LoopPlay.decode(it) })

/** Centres of the twelve letters, in pixels. Arcs are three letters, 26 degrees apart, with gaps between them. */
private fun loopCentres(side: Float): List<Offset> = (0 until LOOP_SIZE).map { i ->
    val angle = Math.toRadians((-90.0 + loopArc(i) * 90.0 + 45.0 + (i % LOOP_ARC - 1) * 26.0))
    val r = side * LOOP_RADIUS
    Offset(side / 2 + (r * cos(angle)).toFloat(), side / 2 + (r * sin(angle)).toFloat())
}

@Composable
internal fun LoopGame(run: GameRun, modifier: Modifier = Modifier) {
    val puzzle = remember(run.puzzle) { parseLoopLine(run.puzzle) } ?: return
    val initial = remember(run.day) { LoopPlay.decode(run.saved) ?: LoopPlay() }
    val startedDone = remember(run.day) { initial.complete }
    var play by rememberSaveable(run.day, stateSaver = LoopSaver) { mutableStateOf(initial) }
    val message = rememberGameMessage()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val grow = remember(run.day) { Animatable(1f) }
    val shake = remember(run.day) { Animatable(0f) }
    val trace = remember(run.day) { Animatable(0f) }
    val wave = remember(run.day) { Animatable(0f) }
    val live = run.enabled && run.result == null && !play.complete
    val shakePx = with(LocalDensity.current) { 16.dp.toPx() }
    val tone = GameId.LOOP.tone()
    val ink = LocalContentColor.current

    val notes = mapOf(
        LoopNote.SAME_ARC to stringResource(R.string.games_loop_same_arc),
        LoopNote.USED to stringResource(R.string.games_loop_used_in_word),
        LoopNote.TOO_SHORT to stringResource(R.string.games_too_short),
        LoopNote.NOT_WORD to stringResource(R.string.games_not_word),
        LoopNote.REPEAT to stringResource(R.string.games_already_found),
        LoopNote.TAKEN_BACK to stringResource(R.string.games_loop_taken_back),
    )

    fun update(next: LoopPlay, motion: Boolean) {
        play = next
        run.save(next.encode())
        val text = notes[next.note]
        if (next.note == LoopNote.ADDED || next.note == LoopNote.NONE) {
            haptic.performHapticFeedback(if (next.note == LoopNote.ADDED) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
        }
        if (text != null) message.show(text)
        if (next.note in setOf(LoopNote.SAME_ARC, LoopNote.USED, LoopNote.TOO_SHORT, LoopNote.NOT_WORD, LoopNote.REPEAT)) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (motion) scope.launch {
                shake.snapTo(0f)
                repeat(3) { shake.animateTo(if (it % 2 == 0) 1f else -1f, tween(55)) }
                shake.animateTo(0f, tween(70))
            }
        }
    }
    val currentUpdate by rememberUpdatedState { next: LoopPlay, moved: Boolean -> update(next, moved) }
    val currentLive by rememberUpdatedState(live)
    val currentPlay by rememberUpdatedState(play)

    // Finish once: the line runs round the circle, the letters wave, then the result is reported. Restored wins skip it.
    LaunchedEffect(play.complete, run.result) {
        if (play.complete && run.result == null) {
            if (run.motion && !startedDone) {
                trace.animateTo(1f, tween(650))
                wave.animateTo(1f, tween(800))
            } else {
                trace.snapTo(1f)
                wave.snapTo(1f)
            }
            run.finish(GameResult(loopStars(play.words.size), play.words.size), null)
        }
    }

    fun pick(index: Int) {
        if (!currentLive) return
        currentUpdate(currentPlay.tap(index), run.motion)
        if (run.motion) scope.launch {
            grow.snapTo(0f)
            grow.animateTo(1f, tween(200))
        }
    }
    val currentPick by rememberUpdatedState { index: Int -> pick(index) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()).testTag("games_loop"),
            Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
        ) {
            // The word being made, large.
            val draftText = loopWord(puzzle.letters, play.draft).uppercase()
            Box(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).graphicsLayer { translationX = shake.value * shakePx }.testTag("games_loop_word"),
                Alignment.Center,
            ) {
                Text(
                    draftText.ifEmpty { stringResource(R.string.games_loop_start_hint) },
                    color = if (draftText.isEmpty()) ink.copy(alpha = .75f) else tone.asInk(),
                    fontSize = if (draftText.isEmpty()) 16.sp else 40.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, letterSpacing = if (draftText.isEmpty()) 0.sp else 4.sp,
                )
            }
            GameMessageLine(message)

            BoxWithConstraints(Modifier.widthIn(max = 380.dp).fillMaxWidth().aspectRatio(1f)) {
                val side = with(LocalDensity.current) { maxWidth.toPx() }
                val tile = with(LocalDensity.current) { (side * LOOP_LETTER).toDp() }
                val centres = remember(side) { loopCentres(side) }
                val draft = play.draft
                val used = play.used

                // Taps and drags pick letters; a drag can pass over several letters.
                Box(
                    Modifier.fillMaxSize()
                        .pointerInput(centres, run.day) {
                            fun nearest(at: Offset): Int? {
                                val best = centres.indices.minByOrNull { (centres[it] - at).getDistance() } ?: return null
                                return if ((centres[best] - at).getDistance() <= side * LOOP_LETTER * .75f) best else null
                            }
                            // The letter under the finger, so staying on one does not pick it again and again.
                            var over: Int? = null
                            detectDragGestures(
                                onDragStart = { at ->
                                    over = nearest(at)
                                    over?.let { if (it != currentPlay.draft.lastOrNull()) currentPick(it) }
                                },
                                onDrag = { change, _ ->
                                    val now = nearest(change.position)
                                    if (now != null && now != over && now != currentPlay.draft.lastOrNull()) currentPick(now)
                                    over = now ?: over
                                },
                            )
                        }
                        .pointerInput(centres, run.day) {
                            detectTapGestures(onTap = { at ->
                                val best = centres.indices.minByOrNull { (centres[it] - at).getDistance() }
                                if (best != null && (centres[best] - at).getDistance() <= side * LOOP_LETTER * .75f) currentPick(best)
                            })
                        }
                        .testTag("games_loop_ring"),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = size.minDimension * .008f
                        // The faint track of the circle.
                        drawCircle(tone.copy(alpha = .10f), radius = side * LOOP_RADIUS, center = Offset(side / 2, side / 2), style = Stroke(stroke * 2))
                        // Finished words: thin, calm lines.
                        play.words.forEach { word ->
                            word.zipWithNext().forEach { (a, b) ->
                                drawLine(tone.copy(alpha = .45f), centres[a], centres[b], strokeWidth = stroke, cap = StrokeCap.Round)
                            }
                        }
                        // The word being made: a thick line, its last piece growing as the letter is added.
                        draft.zipWithNext().forEachIndexed { k, (a, b) ->
                            val last = k == draft.size - 2
                            val end = if (last) Offset(
                                centres[a].x + (centres[b].x - centres[a].x) * grow.value,
                                centres[a].y + (centres[b].y - centres[a].y) * grow.value,
                            ) else centres[b]
                            drawLine(tone, centres[a], end, strokeWidth = stroke * 3, cap = StrokeCap.Round)
                        }
                        // Finish: one trip round the circle.
                        if (trace.value > 0f) {
                            drawArc(
                                tone, startAngle = -90f, sweepAngle = 360f * trace.value, useCenter = false,
                                topLeft = Offset(side / 2 - side * LOOP_RADIUS, side / 2 - side * LOOP_RADIUS),
                                size = androidx.compose.ui.geometry.Size(side * LOOP_RADIUS * 2, side * LOOP_RADIUS * 2),
                                style = Stroke(stroke * 3, cap = StrokeCap.Round),
                            )
                        }
                    }
                    (0 until LOOP_SIZE).forEach { i ->
                        LoopLetter(
                            letter = puzzle.letters[i], index = i, arc = loopArc(i), centre = centres[i], tile = tile,
                            filled = i in used, inWord = i in draft, wave = wave.value, enabled = live,
                            onPick = { currentPick(i) },
                        )
                    }
                }
            }

            // Words so far, joined with arrows.
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("games_loop_words"), Alignment.Center) {
                Text(
                    if (play.words.isEmpty()) stringResource(R.string.games_loop_none_yet)
                    else play.words.joinToString("  \u2192  ") { loopWord(puzzle.letters, it).uppercase() },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    color = if (play.words.isEmpty()) ink.copy(alpha = .6f) else ink,
                )
            }

            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f).testTag("games_loop_delete")) {
                    GameButton(
                        stringResource(R.string.games_delete), { if (live) update(play.delete(), run.motion) }, Modifier.fillMaxWidth(),
                        enabled = live && play != LoopPlay(),
                    )
                }
                Box(Modifier.weight(1f).testTag("games_loop_restart")) {
                    GameButton(
                        stringResource(R.string.games_restart), { if (live) update(LoopPlay(), run.motion) }, Modifier.fillMaxWidth(),
                        enabled = live && play != LoopPlay(),
                    )
                }
                Box(Modifier.weight(1f).testTag("games_loop_submit")) {
                    GameButton(
                        stringResource(R.string.games_submit), { if (live) update(play.submit(puzzle.letters, puzzle.words), run.motion) },
                        Modifier.fillMaxWidth(), enabled = live && play.draft.size >= LOOP_MIN_WORD, strong = true,
                    )
                }
            }
        }
    }
}

/** One letter on the circle: a solid arc tint when it is in a word, an outline while it is free. */
@Composable
private fun LoopLetter(
    letter: Char,
    index: Int,
    arc: Int,
    centre: Offset,
    tile: androidx.compose.ui.unit.Dp,
    filled: Boolean,
    inWord: Boolean,
    wave: Float,
    enabled: Boolean,
    onPick: () -> Unit,
) {
    val colour = LoopArcColours[arc]
    val pop by animateFloatAsState(if (filled) 1f else .92f, spring(.45f, 700f), label = "loop letter")
    val state = when {
        filled -> stringResource(R.string.games_loop_filled)
        inWord -> stringResource(R.string.games_loop_in_word)
        else -> stringResource(R.string.games_loop_free)
    }
    val name = letter.uppercaseChar().toString()
    val arcName = stringResource(R.string.games_loop_arc, arc + 1)
    val label = stringResource(R.string.games_loop_letter, name, arcName)
    val pick = stringResource(R.string.games_loop_pick)
    val half = with(LocalDensity.current) { tile.toPx() / 2 }
    val lift = (sin((wave * 1.6f - index / 12f * .6f).coerceIn(0f, 1f) * Math.PI).toFloat()) * half * .35f
    Box(
        Modifier
            .offset { IntOffset((centre.x - half).roundToInt(), (centre.y - half - lift).roundToInt()) }
            .size(tile)
            .graphicsLayer { scaleX = pop; scaleY = pop }
            .testTag("games_loop_letter_$index")
            .semantics {
                contentDescription = label
                stateDescription = state
                onClick(label = pick) { if (enabled) onPick(); enabled }
            }
            .then(if (filled) Modifier.background(colour, CircleShape) else Modifier.background(MaterialTheme.colorScheme.surfaceContainer, CircleShape))
            .border(if (inWord) 3.dp else 2.dp, if (inWord) MaterialTheme.colorScheme.primary else colour.asInk(), CircleShape),
        Alignment.Center,
    ) {
        Text(
            name, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            color = if (filled) Color.White else colour.asInk(),
        )
    }
}
