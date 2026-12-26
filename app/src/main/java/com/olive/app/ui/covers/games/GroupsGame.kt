// Four Groups: sixteen words to sort into four hidden groups. Found groups slide up as solid bands.
package com.olive.app.ui.covers.games

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

/** Solid band colours, easiest group first. Each has white text that reads well on it. */
private val BandColours = listOf(Color(0xFF0F766E), Color(0xFF2D5DA8), Color(0xFF6D4BC3), Color(0xFFB4533F))

/** Motion of one tile or band: a hop, a sideways shake and the grow in when it appears. */
private class GroupsMotion {
    val hop = Animatable(0f)
    val shake = Animatable(0f)
    val grow = Animatable(0f)
}

/** The board of a day: the saved one, with every group shown when the day is already over. */
private fun startBoard(run: GameRun): GroupsBoard {
    val saved = decodeGroupsBoard(run.saved) ?: freshGroupsBoard(run.day)
    return if (run.result == null) saved else saved.copy(solved = saved.solved + saved.unsolvedGroups())
}

@Composable
internal fun GroupsGame(run: GameRun, modifier: Modifier = Modifier) {
    val puzzle = remember(run.puzzle) { parseGroupsPuzzle(run.puzzle) } ?: return
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val message = rememberGameMessage()
    val picked = remember(run.day) { mutableStateListOf<Int>() }
    val tiles = remember(run.day) { List(GROUPS_COUNT * GROUPS_SIZE) { GroupsMotion() } }
    val bands = remember(run.day) { List(GROUPS_COUNT) { GroupsMotion() } }
    var board by remember(run.day) { mutableStateOf(startBoard(run)) }
    var busy by remember(run.day) { mutableStateOf(false) }
    var ended by remember(run.day) { mutableStateOf(false) }
    val open = run.enabled && run.result == null && !busy && !ended
    val hopPx = with(density) { 12.dp.toPx() }
    val shakePx = with(density) { 8.dp.toPx() }
    val oneAway = stringResource(R.string.games_groups_one_away)

    fun save(next: GroupsBoard) {
        board = next
        run.save(encodeGroupsBoard(next))
    }

    fun conclude() {
        if (ended) return
        ended = true
        run.finish(GameResult(groupsStars(board.mistakes), board.mistakes), null)
    }

    // Shows the groups still hidden, one after another when animating, then ends the day.
    suspend fun revealRest(animate: Boolean) {
        for (group in board.unsolvedGroups()) {
            if (animate) delay(420)
            save(board.solve(group))
        }
    }

    fun submit() {
        if (!open || picked.size != GROUPS_SIZE) return
        val chosen = picked.toList()
        val guess = guessGroups(puzzle, chosen)
        picked.clear()
        busy = true
        scope.launch {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (guess is GroupsGuess.Right) {
                if (run.motion) hopWave(chosen.map { tiles[it] }, hopPx)
                save(board.solve(guess.group))
                if (board.solved.size == GROUPS_COUNT) {
                    if (run.motion) celebrate(board.solved.map { bands[it] }, hopPx)
                    conclude()
                }
            } else {
                if (run.motion) shakeWords(chosen.map { tiles[it] }, shakePx)
                if (guess is GroupsGuess.OneAway) message.show(oneAway)
                save(board.miss())
                if (board.mistakes >= GROUPS_MISTAKES) {
                    revealRest(run.motion)
                    conclude()
                }
            }
            busy = false
        }
    }

    // A day that was left during its finish animation ends at once.
    LaunchedEffect(run.day) {
        if (run.result == null && board.done) {
            revealRest(animate = false)
            conclude()
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp)) {
        val gap = 8.dp
        val width = minOf(maxWidth, 560.dp)
        val tileW = (width - gap * 3) / 4
        val rowH = (tileW * .8f).coerceIn(52.dp, 96.dp)
        val colStep = with(density) { (tileW + gap).toPx() }
        val rowStep = with(density) { (rowH + gap).toPx() }
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val left = GROUPS_MISTAKES - board.mistakes
            val leftSpoken = stringResource(R.string.games_groups_mistakes_left, left, GROUPS_MISTAKES)
            Row(
                Modifier.padding(top = 8.dp).semantics {
                    contentDescription = leftSpoken
                },
                Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                repeat(GROUPS_MISTAKES) { index ->
                    AnimatedVisibility(
                        visible = index < left,
                        exit = if (run.motion) scaleOut() + fadeOut() else androidx.compose.animation.ExitTransition.None,
                    ) {
                        Box(Modifier.size(14.dp).testTag("games_groups_dot_$index").background(colors.primary, CircleShape))
                    }
                }
            }
            GameMessageLine(message)
            Box(Modifier.fillMaxWidth().height(rowH * 4 + gap * 3).testTag("games_groups_board")) {
                val pending = board.open()
                for (word in 0 until GROUPS_COUNT * GROUPS_SIZE) {
                    val solved = board.isSolved(word)
                    val row: Int
                    val col: Int
                    if (solved) {
                        row = board.solved.indexOf(word / GROUPS_SIZE)
                        col = word % GROUPS_SIZE
                    } else {
                        val place = pending.indexOf(word)
                        row = board.solved.size + place / GROUPS_SIZE
                        col = place % GROUPS_SIZE
                    }
                    GroupsTile(
                        word = puzzle.words[word],
                        row = row,
                        col = col,
                        colStep = colStep,
                        rowStep = rowStep,
                        tileW = tileW,
                        tileH = rowH,
                        selected = word in picked,
                        solved = solved,
                        tappable = open,
                        motion = tiles[word],
                        animate = run.motion,
                        onTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (word in picked) picked.remove(word) else if (picked.size < GROUPS_SIZE) picked.add(word)
                        },
                    )
                }
                board.solved.forEachIndexed { rank, group ->
                    key(group) {
                        GroupsBand(
                            group = puzzle.groups[group],
                            level = group,
                            height = rowH,
                            offsetY = rank * rowStep,
                            motion = bands[group],
                            animate = run.motion,
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                GameButton(
                    stringResource(R.string.games_shuffle),
                    {
                        if (!open) return@GameButton
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        save(board.shuffledOpen(Random.Default))
                    },
                    Modifier.testTag("games_groups_shuffle"),
                    enabled = open,
                    icon = Icons.Outlined.Shuffle,
                )
                GameButton(
                    stringResource(R.string.games_clear),
                    {
                        if (!open) return@GameButton
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        picked.clear()
                    },
                    Modifier.testTag("games_groups_clear"),
                    enabled = open && picked.isNotEmpty(),
                )
                GameButton(
                    stringResource(R.string.games_submit),
                    { submit() },
                    Modifier.testTag("games_groups_submit"),
                    enabled = open && picked.size == GROUPS_SIZE,
                    strong = true,
                )
            }
        }
    }
}

/** One word tile. It glides to its place, fades out once its group is a band, and shakes when it is wrong. */
@Composable
private fun GroupsTile(
    word: String,
    row: Int,
    col: Int,
    colStep: Float,
    rowStep: Float,
    tileW: Dp,
    tileH: Dp,
    selected: Boolean,
    solved: Boolean,
    tappable: Boolean,
    motion: GroupsMotion,
    animate: Boolean,
    onTap: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val x by animateFloatAsState(col * colStep, if (animate) spring(dampingRatio = .8f, stiffness = 520f) else snap(), label = "groups x")
    val y by animateFloatAsState(row * rowStep, if (animate) spring(dampingRatio = .8f, stiffness = 520f) else snap(), label = "groups y")
    val fade by animateFloatAsState(if (solved) 0f else 1f, tween(if (animate) 260 else 0), label = "groups fade")
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed && animate) .94f else 1f, spring(.5f, 900f), label = "groups press")
    val fill = if (selected) colors.primaryContainer else colors.surfaceContainer
    val ink = if (selected) colors.onPrimaryContainer else colors.onSurface
    val edge = if (selected) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outline)
    val state = stringResource(if (selected) R.string.games_groups_selected else R.string.games_groups_not_selected)
    Box(
        Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(tileW, tileH)
            .graphicsLayer {
                translationX = motion.shake.value
                translationY = motion.hop.value
                scaleX = press
                scaleY = press
                alpha = fade
            }
            .clip(GameTileShape)
            .background(fill, GameTileShape)
            .border(edge, GameTileShape)
            .testTag("games_groups_tile_${word.lowercase()}")
            .clickable(
                enabled = tappable && !solved,
                role = Role.Button,
                interactionSource = source,
                indication = LocalIndication.current,
                onClick = onTap,
            )
            .semantics {
                contentDescription = word.lowercase().replaceFirstChar { it.uppercase() }
                stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            word,
            Modifier.padding(horizontal = 4.dp),
            color = ink,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 18.sp, stepSize = .5.sp),
        )
    }
}

/** A found group: a solid full-width band with its name, its words and dots for its level (1 to 4). */
@Composable
private fun GroupsBand(
    group: GroupsGroup,
    level: Int,
    height: Dp,
    offsetY: Float,
    motion: GroupsMotion,
    animate: Boolean,
) {
    LaunchedEffect(group) {
        if (animate) motion.grow.animateTo(1f, tween(380)) else motion.grow.snapTo(1f)
    }
    val words = group.words.joinToString("  ·  ")
    val spoken = stringResource(R.string.games_groups_band, group.name, level + 1, words)
    Box(
        Modifier
            .offset { IntOffset(0, offsetY.roundToInt()) }
            .fillMaxWidth()
            .height(height)
            .graphicsLayer {
                translationY = motion.hop.value
                val s = .9f + .1f * motion.grow.value
                scaleX = s
                scaleY = s
                alpha = motion.grow.value
            }
            .clip(GameTileShape)
            .background(BandColours[level], GameTileShape)
            .testTag("games_groups_band_$level")
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.wrapContentHeight(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                repeat(level + 1) { Box(Modifier.size(5.dp).background(Color.White, CircleShape)) }
            }
            Text(
                group.name,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 16.sp, stepSize = .5.sp),
            )
            Text(
                words,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 13.sp, stepSize = .5.sp),
            )
        }
    }
}

/** Tiles hop one after another, as a wave, when the four are right. */
private suspend fun hopWave(tiles: List<GroupsMotion>, hopPx: Float) = coroutineScope {
    tiles.forEachIndexed { index, tile ->
        launch {
            delay(index * 70L)
            tile.hop.animateTo(-hopPx, tween(150))
            tile.hop.animateTo(0f, spring(dampingRatio = .5f, stiffness = 600f))
        }
    }
}

/** The bands take turns to hop when the last group is found. */
private suspend fun celebrate(bands: List<GroupsMotion>, hopPx: Float) = coroutineScope {
    bands.forEachIndexed { index, band ->
        launch {
            delay(index * 110L)
            band.hop.animateTo(-hopPx, tween(170))
            band.hop.animateTo(0f, spring(dampingRatio = .5f, stiffness = 600f))
        }
    }
}

/** The four picked tiles shake sideways when they are not a group. */
private suspend fun shakeWords(tiles: List<GroupsMotion>, shakePx: Float) = coroutineScope {
    tiles.forEach { tile ->
        launch {
            for (offset in listOf(shakePx, -shakePx, shakePx * .7f, -shakePx * .7f, shakePx * .35f, 0f)) {
                tile.shake.animateTo(offset, tween(55))
            }
        }
    }
}
