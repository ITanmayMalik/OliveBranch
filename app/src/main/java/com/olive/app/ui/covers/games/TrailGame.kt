// Word Trail: trace theme words through a grid of letters. Finding them fills the grid, and other words earn hints.
package com.olive.app.ui.covers.games

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.rememberOliveMotion
import kotlinx.coroutines.delay

/** Time the finish wave takes before the win screen comes up. */
private const val FINISH_MILLIS = 820L

/** Side to side jolt when a word is refused. */
private val SHAKE = listOf(-12f, 12f, -8f, 8f, -4f, 0f)

@Composable
internal fun TrailGame(run: GameRun, modifier: Modifier = Modifier) {
    val puzzle = remember(run.puzzle) { parseTrail(run.puzzle) }
    if (puzzle != null) TrailPlay(puzzle, run, modifier)
}

@Composable
private fun TrailPlay(puzzle: TrailPuzzle, run: GameRun, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    val motion = run.motion
    val colors = MaterialTheme.colorScheme
    val keyColor = if (LocalOliveDark.current) Color(0xFFA78BEA) else Color(0xFF6D4BC3)
    val wordColor = GameId.TRAIL.tone()
    val cover = remember(puzzle) { trailCover(puzzle) }
    val answers = remember(puzzle) { TrailProgress(found = puzzle.words.indices.toList()) }
    var text by rememberSaveable(run.day) { mutableStateOf(run.saved.orEmpty()) }
    val progress = remember(text, run.result) {
        TrailProgress.decode(text, puzzle) ?: if (run.result != null) answers else TrailProgress()
    }
    val complete = progress.complete(puzzle)
    // A day that was already solved when the screen opened finishes at once, without the wave.
    val opening = remember(run.day) { complete }
    val live = run.enabled && run.result == null && !complete
    var path by remember(run.day) { mutableStateOf(emptyList<Int>()) }
    var finishing by remember(run.day) { mutableStateOf(false) }
    var wrong by remember(run.day) { mutableIntStateOf(0) }
    val message = rememberGameMessage()
    val shake = remember { Animatable(0f) }
    val ring: State<Float> = rememberInfiniteTransition(label = "trail ring").animateFloat(
        .35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "trail ring",
    )
    val foundIt = stringResource(R.string.games_trail_found_it)
    val bonusWord = stringResource(R.string.games_trail_bonus)
    val already = stringResource(R.string.games_already_found)
    val tooShort = stringResource(R.string.games_too_short)
    val notWord = stringResource(R.string.games_not_word)
    val hintGiven = stringResource(R.string.games_trail_hint_given)
    val earn = stringResource(R.string.games_trail_earn)
    val stars = trailStars(progress.hints)

    fun commit(next: TrailProgress) {
        text = next.encode()
        run.save(text)
    }

    fun submit() {
        val result = trailTry(puzzle, progress, trailSpell(puzzle.letters, path))
        path = emptyList()
        when (result.outcome) {
            TrailOutcome.THEME -> {
                commit(result.progress)
                message.show(foundIt)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            TrailOutcome.BONUS -> {
                commit(result.progress)
                message.show(bonusWord)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            TrailOutcome.ALREADY -> message.show(already)
            TrailOutcome.SHORT -> {
                message.show(tooShort)
                wrong++
            }
            TrailOutcome.NOT_WORD -> {
                message.show(notWord)
                wrong++
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }

    fun tap(cell: Int) {
        if (cell < 0) return
        val step = trailTap(path, cell)
        if (step.submit) {
            submit()
        } else {
            if (step.path.size > path.size) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            path = step.path
        }
    }

    fun hint() {
        if (progress.ready > 0) {
            commit(progress.withHint(puzzle))
            message.show(hintGiven)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else {
            message.show(earn)
        }
    }

    LaunchedEffect(wrong) {
        if (wrong > 0 && motion) {
            for (offset in SHAKE) shake.animateTo(offset, tween(50))
        }
    }
    LaunchedEffect(complete) {
        if (complete && run.result == null) {
            if (motion && !opening) {
                finishing = true
                delay(FINISH_MILLIS)
            }
            if (run.result == null) run.finish(GameResult(stars, progress.hints), null)
        }
    }

    val scroll = rememberScrollState()
    Column(
        modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 24.dp)
            .navigationBarsPadding().testTag("games_trail_game"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TrailClue(puzzle.clue)
        Row(Modifier.widthIn(max = 520.dp).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(
                stringResource(R.string.games_trail_found, progress.found.size, puzzle.words.size),
                Modifier.testTag("games_trail_found"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            TrailHintButton(progress.meter, progress.ready > 0, live) { hint() }
        }
        BoxWithConstraints(Modifier.widthIn(max = 520.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth / TRAIL_COLUMNS, 54.dp)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier.size(side * TRAIL_COLUMNS, side * TRAIL_ROWS)
                        .graphicsLayer { translationX = shake.value }
                        .testTag("games_trail_board")
                        .pointerInput(live, progress, puzzle) {
                            if (!live) return@pointerInput
                            detectTapGestures(
                                onTap = { offset ->
                                    tap(trailCellAt(offset.x, offset.y, size.width.toFloat(), size.height.toFloat()))
                                },
                            )
                        }
                        .pointerInput(live, progress, puzzle) {
                            if (!live) return@pointerInput
                            detectDragGestures(
                                onDragStart = { offset ->
                                    val cell = trailCellAt(offset.x, offset.y, size.width.toFloat(), size.height.toFloat())
                                    if (cell >= 0) {
                                        path = listOf(cell)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val cell = trailCellAt(
                                        change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat(),
                                    )
                                    val next = if (cell >= 0) trailDrag(path, cell) else path
                                    if (next != path) {
                                        if (next.size > path.size) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        path = next
                                    }
                                },
                                onDragEnd = {
                                    if (path.size >= 2) {
                                        submit()
                                    } else {
                                        path = emptyList()
                                    }
                                },
                                onDragCancel = { path = emptyList() },
                            )
                        },
                ) {
                    Canvas(Modifier.matchParentSize()) {
                        val width = size.width / TRAIL_COLUMNS * .34f
                        progress.found.forEach { index ->
                            val word = puzzle.words[index]
                            drawTrailLine(word.cells, if (word.key) keyColor else wordColor, width)
                        }
                        drawTrailLine(path, colors.primary.copy(alpha = .5f), width)
                    }
                    Column {
                        for (row in 0 until TRAIL_ROWS) {
                            Row {
                                for (column in 0 until TRAIL_COLUMNS) {
                                    val index = row * TRAIL_COLUMNS + column
                                    val (owner, step) = cover[index]
                                    val theme = puzzle.words[owner]
                                    val won = owner in progress.found
                                    val hinted = !won && owner == progress.hinted && progress.level > 0
                                    TrailCell(
                                        letter = puzzle.letters[index],
                                        index = index,
                                        side = side,
                                        live = live,
                                        motion = motion,
                                        finishing = finishing,
                                        fill = if (!won) null else if (theme.key) keyColor else wordColor,
                                        waveDelay = step * 70,
                                        keyCell = theme.key,
                                        star = theme.key && step == theme.cells.size / 2,
                                        inPath = index in path,
                                        hinted = hinted,
                                        order = if (hinted && progress.level == 2) step + 1 else 0,
                                        ring = ring,
                                        onTap = { tap(it) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        GameMessageLine(message, Modifier.widthIn(max = 520.dp).fillMaxWidth())
        Row(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = 48.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Text(
                if (path.isEmpty()) stringResource(R.string.games_trail_pick)
                else path.joinToString(" ") { puzzle.letters[it].toString() },
                Modifier.weight(1f).padding(end = 12.dp).testTag("games_trail_path"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            GameButton(
                stringResource(R.string.games_clear),
                { path = emptyList() },
                Modifier.testTag("games_trail_clear"),
                enabled = live && path.isNotEmpty(),
            )
        }
    }
}

/** The theme, at the top of the page. */
@Composable
private fun TrailClue(clue: String) {
    Surface(
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
        shape = GameCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Text(
                stringResource(R.string.games_trail_clue),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                clue,
                Modifier.testTag("games_trail_clue"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Hint button. Its background fills as the hint meter fills, and turns solid when a hint is ready. */
@Composable
private fun TrailHintButton(meter: Int, ready: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val spec: AnimationSpec<Float> = if (rememberOliveMotion()) tween(420) else snap()
    val fraction by animateFloatAsState(if (ready) 1f else meter / 3f, spec, label = "trail meter")
    val fill = colors.primaryContainer
    val readyText = stringResource(R.string.games_trail_ready)
    val meterText = stringResource(R.string.games_trail_meter_short, meter)
    Surface(
        onClick = onClick,
        modifier = Modifier.testTag("games_trail_hint").semantics { stateDescription = if (ready) readyText else meterText },
        enabled = enabled,
        shape = GamePillShape,
        color = if (ready) colors.primary else colors.surfaceContainer,
        contentColor = if (ready) colors.onPrimary else colors.onSurface,
        border = if (ready) null else BorderStroke(1.dp, colors.outline),
    ) {
        Column(
            Modifier.heightIn(min = 48.dp).widthIn(min = 124.dp).drawBehind {
                if (!ready) drawRect(fill, size = Size(size.width * fraction, size.height))
            }.padding(horizontal = 18.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.games_hint), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(if (ready) readyText else meterText, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun TrailCell(
    letter: Char,
    index: Int,
    side: Dp,
    live: Boolean,
    motion: Boolean,
    finishing: Boolean,
    fill: Color?,
    waveDelay: Int,
    keyCell: Boolean,
    star: Boolean,
    inPath: Boolean,
    hinted: Boolean,
    order: Int,
    ring: State<Float>,
    onTap: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val row = index / TRAIL_COLUMNS + 1
    val column = index % TRAIL_COLUMNS + 1
    // A found word fills in a wave: each letter starts a little after the one before it.
    val fillSpec: AnimationSpec<Color> = if (motion) tween(380, delayMillis = waveDelay) else snap()
    val tint by animateColorAsState(fill ?: colors.surfaceContainerLowest, fillSpec, label = "trail fill")
    val swellSpec: AnimationSpec<Float> = if (motion) spring(dampingRatio = .6f, stiffness = 500f) else snap()
    val swell by animateFloatAsState(if (inPath) 1.1f else 1f, swellSpec, label = "trail swell")
    val orderSpec: AnimationSpec<Float> = if (motion) tween(260, delayMillis = (order - 1).coerceAtLeast(0) * 140) else snap()
    val shown by animateFloatAsState(if (order > 0) 1f else 0f, orderSpec, label = "trail order")
    val flash = remember { Animatable(0f) }
    LaunchedEffect(finishing) {
        if (finishing && motion) {
            // The finish wave runs along the diagonals, from the top left corner to the bottom right.
            delay((row + column - 2) * 28L)
            flash.animateTo(1f, tween(170))
            flash.animateTo(0f, tween(260))
        }
    }
    val stateText = when {
        fill != null && keyCell -> stringResource(R.string.games_trail_state_key_found)
        fill != null -> stringResource(R.string.games_trail_state_found)
        inPath -> stringResource(R.string.games_trail_state_path)
        hinted -> stringResource(R.string.games_trail_state_hint)
        else -> ""
    }
    val coordinates = stringResource(R.string.games_trail_cell, letter.toString(), row, column)
    val tapLabel = stringResource(R.string.games_trail_tap)
    val ringColor = colors.primary
    Box(
        Modifier.size(side).testTag("games_trail_cell_$index").semantics {
            contentDescription = coordinates
            if (stateText.isNotEmpty()) stateDescription = stateText
            if (live) onClick(label = tapLabel) {
                onTap(index)
                true
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(side * .9f).graphicsLayer { scaleX = swell; scaleY = swell }
                .drawBehind {
                    if (hinted) {
                        val alpha = if (motion) ring.value else 1f
                        drawCircle(
                            ringColor.copy(alpha = alpha),
                            size.minDimension / 2 + 4.dp.toPx(),
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
                            ),
                        )
                    }
                }
                .background(lerp(tint, Color.White, flash.value * .5f), CircleShape)
                .border(if (inPath) 3.dp else 1.dp, if (inPath) colors.primary else colors.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                letter.toString(),
                color = if (fill != null) Color.White else colors.onSurface,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            if (star) Icon(Icons.Filled.Star, null, Modifier.align(Alignment.TopEnd).size(14.dp), Color.White)
            if (order > 0) {
                Text(
                    "$order",
                    Modifier.align(Alignment.BottomEnd)
                        .graphicsLayer { alpha = shown; scaleX = shown; scaleY = shown }
                        .background(Color.White, CircleShape)
                        .padding(horizontal = 4.dp),
                    color = Color(0xFF1B2033),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** A line through the centres of the cells of one path. It stays on the board once its word is found. */
private fun DrawScope.drawTrailLine(cells: List<Int>, color: Color, width: Float) {
    if (cells.size < 2) return
    val side = size.width / TRAIL_COLUMNS
    val line = Path()
    cells.forEachIndexed { i, cell ->
        val x = (cell % TRAIL_COLUMNS + .5f) * side
        val y = (cell / TRAIL_COLUMNS + .5f) * side
        if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
    }
    drawPath(line, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
