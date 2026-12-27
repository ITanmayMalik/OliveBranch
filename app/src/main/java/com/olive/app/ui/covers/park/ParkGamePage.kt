// The level grid of a pack and the page where a puzzle is played.
package com.olive.app.ui.covers.park

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.covers.CoverFigure
import com.olive.app.ui.covers.CoverWinNote
import com.olive.app.ui.covers.CoverWinPanel
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveFreshen
import com.olive.app.ui.shared.oliveScrollbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every level of one pack, with the stars earned so far. */
@Composable
internal fun ParkPackPage(pack: ParkPack, results: Map<String, ParkResult>, enabled: Boolean, onPlay: (ParkLevel) -> Unit) {
    val state = rememberLazyGridState()
    val colors = MaterialTheme.colorScheme
    val upNext = pack.levels.firstOrNull { it.id !in results }?.id
    LazyVerticalGrid(
        GridCells.Adaptive(76.dp),
        Modifier.fillMaxSize().oliveScrollbar(state).navigationBarsPadding().testTag("park_levels"),
        state = state,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(pack.levels, key = { it.id }) { level ->
            val stars = results[level.id]?.stars ?: 0
            val name = stringResource(R.string.park_level, level.number)
            val earned = stringResource(R.string.park_stars_spoken, stars)
            Surface(
                { onPlay(level) },
                Modifier.testTag("park_level_${level.number}").semantics { contentDescription = "$name, $earned" },
                enabled, ParkTileShape,
                if (level.id == upNext) colors.primary else if (stars > 0) colors.primaryContainer else colors.surfaceContainer,
                if (level.id == upNext) colors.onPrimary else colors.onSurface,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Column(
                    Modifier.heightIn(min = 84.dp).padding(vertical = 10.dp).clearAndSetSemantics { },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("${level.number}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (level.id == upNext) Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp)) else ParkStars(stars, 18.dp)
                }
            }
        }
    }
}

private val playSaver = listSaver<ParkPlay, List<Int>>(
    save = { listOf(ArrayList(it.positions), ArrayList(it.steps)) },
    restore = { ParkPlay(it[0], it[1]) },
)

/**
 * One puzzle on the board.
 *
 * @param best Best result so far, or null.
 * @param packDone Name of the pack when every level in it is solved, or null.
 * @param onSolved Saves the result once the red car is out.
 * @param onNext Opens the next level, or null after the last one and after a daily puzzle.
 */
@Composable
internal fun ParkGamePage(
    level: ParkLevel,
    best: ParkResult?,
    enabled: Boolean,
    packDone: String?,
    onSolved: (ParkResult) -> Unit,
    onNext: (() -> Unit)?,
) {
    val board = level.board
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val scope = rememberCoroutineScope()
    var play by rememberSaveable(level.id, stateSaver = playSaver) { mutableStateOf(ParkPlay(board.start)) }
    var hinted by rememberSaveable(level.id) { mutableStateOf(false) }
    var hint by remember(level.id) { mutableStateOf<ParkMove?>(null) }
    var search by remember(level.id) { mutableStateOf<Job?>(null) }
    val out = play.positions[0] == PARK_EXIT
    val stars = parkStars(play.moves, level.goal, hinted)
    // Whether the win panel is up, whether this win just happened, and the best result before it.
    var panel by rememberSaveable(level.id) { mutableStateOf(false) }
    var fresh by remember(level.id) { mutableStateOf(false) }
    var before by rememberSaveable(level.id) { mutableIntStateOf(0) }
    val arriving = remember(level.id) { play.moves == 0 }
    LaunchedEffect(out) {
        if (out && fresh && motion) delay(PARK_WAIT_MILLIS + PARK_DRIVE_MILLIS - 60L)
        if (out && fresh) panel = true
        if (!out) panel = false
    }
    val change: (ParkPlay) -> Unit = {
        search?.cancel()
        hint = null
        play = it
    }
    val restart = {
        change(ParkPlay(board.start))
        hinted = false
        fresh = false
    }
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().oliveScrollbar(scroll).verticalScroll(scroll, enabled = !panel)
                .padding(horizontal = 16.dp).padding(bottom = 24.dp).navigationBarsPadding().testTag("park_game").then(if (panel) Modifier.clearAndSetSemantics { } else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ParkCard(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                Row(Modifier.fillMaxWidth()) {
                    Score("${play.moves}", stringResource(R.string.park_moves))
                    Score("${level.goal}", stringResource(R.string.park_goal))
                    Score(best?.moves?.toString() ?: "–", stringResource(R.string.park_best))
                }
            }
            ParkBoardView(board, play.positions, enabled, hint, out, Modifier.widthIn(max = 520.dp).fillMaxWidth(), arriving) {
                val next = board.driveOut(play.slide(it))
                val won = next.positions[0] == PARK_EXIT
                haptic.performHapticFeedback(if (won) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
                if (won) {
                    before = best?.moves ?: 0
                    fresh = true
                }
                change(next)
                if (won) onSolved(ParkResult(parkStars(next.moves, level.goal, hinted), next.moves))
            }
            // The outline on the board is only seen, so the same hint is also read out.
            val hintSpoken = hint?.let { "${stringResource(R.string.park_hint)}: ${parkSpoken(board.pieces[it.piece], it.piece, it.to)}" }.orEmpty()
            Spacer(Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = hintSpoken
            })
            AnimatedContent(
                out, Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                transitionSpec = {
                    if (motion) (fadeIn() + scaleIn(spring(dampingRatio = .6f, stiffness = 400f), initialScale = .85f)) togetherWith fadeOut()
                    else fadeIn(androidx.compose.animation.core.snap()) togetherWith fadeOut(androidx.compose.animation.core.snap())
                },
                label = "park result",
            ) { solved ->
                if (solved) WinButtons(enabled && !panel, restart, onNext, Modifier.testTag("park_solved_row"))
                else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Control(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.park_undo), "park_undo", enabled && !out && play.moves > 0) { change(play.undo()) }
                        Control(Icons.Outlined.RestartAlt, stringResource(R.string.park_restart), "park_restart", enabled && !out && play.moves > 0, restart)
                        Control(Icons.Outlined.Lightbulb, stringResource(R.string.park_hint), "park_hint", enabled && !out) {
                            search?.cancel()
                            val from = play.positions
                            search = scope.launch {
                                val way = withContext(Dispatchers.Default) { board.solve(from) }
                                hint = way?.firstOrNull()
                                hinted = true
                            }
                        }
                    }
                    if (level.id == parkLevels.first().id && play.moves == 0) Text(
                        stringResource(R.string.park_how), Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                }
            }
        }
        if (panel) CoverWinPanel(
            title = stringResource(when (stars) { 3 -> R.string.park_win_perfect; 2 -> R.string.park_win_good; else -> R.string.park_solved }),
            stars = stars, starsSpoken = stringResource(R.string.park_stars_spoken, stars),
            confetti = ParkColor.cars + ParkColor.red, celebrate = fresh, tag = "park_solved",
            top = { WinRoad(fresh && motion) },
        ) {
            Row(Modifier.fillMaxWidth()) {
                CoverFigure(play.moves, stringResource(R.string.park_moves), fresh)
                CoverFigure(level.goal, stringResource(R.string.park_goal), fresh)
                CoverFigure(best?.moves, stringResource(R.string.park_best), fresh)
            }
            if (packDone != null) CoverWinNote(stringResource(R.string.park_pack_done, packDone))
            else if (before > play.moves) CoverWinNote(stringResource(R.string.park_new_best))
            WinButtons(enabled, restart, onNext)
            OliveTextButton({ panel = false }, Modifier.testTag("park_see_board"), enabled) { Text(stringResource(R.string.park_see_board)) }
        }
    }
}

/** The red car drives in along a stretch of road and stops in the middle. */
@Composable
private fun WinRoad(play: Boolean) {
    val asphalt = ParkColor.asphalt
    val way = remember { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(Unit) { if (play) way.animateTo(1f, tween(1_150, 120, LinearOutSlowInEasing)) }
    Canvas(Modifier.fillMaxWidth().height(104.dp).clipToBounds().clearAndSetSemantics { }) {
        drawRect(asphalt)
        val cell = 64.dp.toPx()
        val dash = 30.dp.toPx()
        // The lane marks run the other way while the car is moving.
        val slip = (way.value * size.width * 1.4f) % (dash * 2)
        for (edge in listOf(.1f, .9f)) drawLine(
            ParkColor.line.copy(alpha = .5f), Offset(0f, size.height * edge), Offset(size.width, size.height * edge), 3.dp.toPx(),
        )
        var x = -slip
        while (x < size.width) {
            drawLine(ParkColor.line.copy(alpha = .28f), Offset(x, size.height / 2), Offset(x + dash, size.height / 2), 4.dp.toPx(), StrokeCap.Round)
            x += dash * 2
        }
        val left = -2.4f * cell + (size.width / 2 + 1.4f * cell) * way.value
        withTransform({ translate(left, (size.height - cell) / 2) }) { drawVehicle(0, winCar, cell) }
    }
}

private val winCar = ParkPiece(horizontal = true, line = 0, length = 2)

@Composable
private fun RowScope.Score(value: String, label: String) {
    Column(
        Modifier.weight(1f).clearAndSetSemantics { contentDescription = "$label: $value" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, Modifier.oliveFreshen(value), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RowScope.Control(icon: ImageVector, label: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick, Modifier.weight(1f).testTag(tag), enabled, ParkTileShape,
        if (enabled) colors.primaryContainer else colors.surfaceContainer,
        if (enabled) colors.onPrimaryContainer else colors.onSurfaceVariant,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            Modifier.heightIn(min = 72.dp).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, Modifier.size(26.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun WinButtons(enabled: Boolean, onAgain: () -> Unit, onNext: (() -> Unit)?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OliveButton(
            onAgain, Modifier.weight(1f).testTag("park_again"), enabled,
            colors = ButtonDefaults.buttonColors(colors.primaryContainer, colors.onPrimaryContainer),
        ) { Text(stringResource(R.string.park_play_again), textAlign = TextAlign.Center) }
        if (onNext != null) OliveButton(onNext, Modifier.weight(1f).testTag("park_next"), enabled) {
            Text(stringResource(R.string.park_next), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}
