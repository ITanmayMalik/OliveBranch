// The Tile Pairs board: tiles with three layers, matched layer by layer in runs.
package com.olive.app.ui.covers.games

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import com.olive.app.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

/** The colours of the layers. Each reads well on the page in light and dark. */
private fun hueColour(hue: TileHue): Color = when (hue) {
    TileHue.RED -> Color(0xFFE15A4F)
    TileHue.ORANGE -> Color(0xFFF08A2E)
    TileHue.GOLD -> Color(0xFFE9B13A)
    TileHue.GREEN -> Color(0xFF3DAA6B)
    TileHue.TEAL -> Color(0xFF1F9EA0)
    TileHue.BLUE -> Color(0xFF3F74D8)
    TileHue.INDIGO -> Color(0xFF5B5BD6)
    TileHue.PURPLE -> Color(0xFF9360D4)
    TileHue.PINK -> Color(0xFFE0609E)
    TileHue.BROWN -> Color(0xFF9C6B45)
}

@StringRes
private fun shapeName(shape: TileShape): Int = when (shape) {
    TileShape.CIRCLE -> R.string.games_tiles_shape_circle
    TileShape.SQUARE -> R.string.games_tiles_shape_square
    TileShape.TRIANGLE -> R.string.games_tiles_shape_triangle
    TileShape.DIAMOND -> R.string.games_tiles_shape_diamond
    TileShape.HALF -> R.string.games_tiles_shape_half
    TileShape.RING -> R.string.games_tiles_shape_ring
    TileShape.PETAL -> R.string.games_tiles_shape_petal
    TileShape.LEAF -> R.string.games_tiles_shape_leaf
    TileShape.WAVE -> R.string.games_tiles_shape_wave
    TileShape.STAR -> R.string.games_tiles_shape_star
}

@StringRes
private fun hueName(hue: TileHue): Int = when (hue) {
    TileHue.RED -> R.string.games_tiles_hue_red
    TileHue.ORANGE -> R.string.games_tiles_hue_orange
    TileHue.GOLD -> R.string.games_tiles_hue_gold
    TileHue.GREEN -> R.string.games_tiles_hue_green
    TileHue.TEAL -> R.string.games_tiles_hue_teal
    TileHue.BLUE -> R.string.games_tiles_hue_blue
    TileHue.INDIGO -> R.string.games_tiles_hue_indigo
    TileHue.PURPLE -> R.string.games_tiles_hue_purple
    TileHue.PINK -> R.string.games_tiles_hue_pink
    TileHue.BROWN -> R.string.games_tiles_hue_brown
}

/** Share of the tile each layer takes: background, middle, centre. */
private val LayerSize = listOf(.92f, .62f, .32f)

/** One layer that is clearing: its place, what it was, and how far the clearing has gone. */
private class TileGone(val tile: Int, val role: Int, val layer: TileLayer, val progress: Animatable<Float, AnimationVector1D>)

private fun tilesSaver(board: TilesBoard) = Saver<TilesPlay, String>(
    save = { it.encode() }, restore = { TilesPlay.decode(board, it) },
)

/** The outline of a shape, centred on [c] with a width of [s]. */
private fun shapePath(shape: TileShape, c: Offset, s: Float): Path {
    val path = Path()
    val half = s / 2
    val left = c.x - half
    val top = c.y - half
    val right = c.x + half
    val bottom = c.y + half
    when (shape) {
        TileShape.CIRCLE -> path.addOval(Rect(left, top, right, bottom))
        TileShape.SQUARE -> path.addRoundRect(RoundRect(Rect(left, top, right, bottom), CornerRadius(s * .16f)))
        TileShape.TRIANGLE -> {
            path.moveTo(c.x, top)
            path.lineTo(right, bottom)
            path.lineTo(left, bottom)
            path.close()
        }
        TileShape.DIAMOND -> {
            path.moveTo(c.x, top)
            path.lineTo(right, c.y)
            path.lineTo(c.x, bottom)
            path.lineTo(left, c.y)
            path.close()
        }
        TileShape.HALF -> {
            path.arcTo(Rect(left, top, right, bottom), 180f, 180f, true)
            path.close()
        }
        TileShape.RING -> {
            path.fillType = PathFillType.EvenOdd
            path.addOval(Rect(left, top, right, bottom))
            path.addOval(Rect(c.x - half * .5f, c.y - half * .5f, c.x + half * .5f, c.y + half * .5f))
        }
        TileShape.PETAL -> {
            val r = half * .52f
            val d = half * .48f
            path.addOval(Rect(c.x - d - r, c.y - r, c.x - d + r, c.y + r))
            path.addOval(Rect(c.x + d - r, c.y - r, c.x + d + r, c.y + r))
            path.addOval(Rect(c.x - r, c.y - d - r, c.x + r, c.y - d + r))
            path.addOval(Rect(c.x - r, c.y + d - r, c.x + r, c.y + d + r))
        }
        TileShape.LEAF -> {
            path.moveTo(left, bottom)
            path.quadraticBezierTo(left, top, right, top)
            path.quadraticBezierTo(right, bottom, left, bottom)
            path.close()
        }
        TileShape.WAVE -> {
            val h = s * .2f
            val t = s * .14f
            path.moveTo(left, c.y)
            path.cubicTo(left + s * .17f, c.y - h, left + s * .33f, c.y - h, c.x, c.y)
            path.cubicTo(c.x + s * .17f, c.y + h, c.x + s * .33f, c.y + h, right, c.y)
            path.lineTo(right, c.y + t)
            path.cubicTo(left + s * .83f, c.y + h + t, left + s * .67f, c.y + h + t, c.x, c.y + t)
            path.cubicTo(left + s * .33f, c.y - h + t, left + s * .17f, c.y - h + t, left, c.y + t)
            path.close()
        }
        TileShape.STAR -> for (i in 0 until 10) {
            val radius = if (i % 2 == 0) half else half * .46f
            val angle = -PI / 2 + i * PI / 5
            val x = c.x + radius * cos(angle).toFloat()
            val y = c.y + radius * sin(angle).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
    }
    path.close()
    return path
}

/** Draws every layer of a tile, background first, in the middle of the tile. */
private fun DrawScope.drawLayers(pattern: TilePattern, layers: List<TileLayer?>, size: Float) {
    val centre = Offset(this.size.width / 2, this.size.height / 2)
    layers.forEachIndexed { role, layer ->
        if (layer != null) {
            drawPath(shapePath(pattern.shapes[layer.shape], centre, size * LayerSize[role]), hueColour(pattern.hues[layer.colour]))
        }
    }
}

@Composable
internal fun TilesGame(run: GameRun, modifier: Modifier = Modifier) {
    val board = remember(run.puzzle) { parseTilesLine(run.puzzle) } ?: return
    val saver = remember(run.puzzle) { tilesSaver(board) }
    val initial = remember(run.day) { TilesPlay.decode(board, run.saved) ?: TilesPlay.fresh(board) }
    val startedDone = remember(run.day) { initial.cleared }
    var play by rememberSaveable(run.day, stateSaver = saver) { mutableStateOf(initial) }
    val message = rememberGameMessage()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val motion = run.motion
    val live = run.enabled && run.result == null && !play.cleared
    val gone = remember(run.day) { mutableStateListOf<TileGone>() }
    val intro = remember(run.day) { Animatable(if (motion && !startedDone) 0f else 1f) }
    val wave = remember(run.day) { Animatable(0f) }
    val shake = remember(run.day) { Animatable(0f) }
    var shakeTile by remember(run.day) { mutableIntStateOf(-1) }
    val pop = remember(run.day) { Animatable(1f) }
    val noMatch = stringResource(R.string.games_tiles_no_match)

    LaunchedEffect(run.day) {
        if (motion && !startedDone) intro.animateTo(1f, tween(950)) else intro.snapTo(1f)
    }
    LaunchedEffect(play.run) {
        if (motion && play.run > 0) {
            pop.snapTo(1.35f)
            pop.animateTo(1f, spring(.45f, 600f))
        }
    }
    LaunchedEffect(play.cleared, run.result) {
        if (play.cleared && run.result == null) {
            if (motion && !startedDone) wave.animateTo(1f, tween(900)) else wave.snapTo(1f)
            run.finish(GameResult(tilesStars(play.best, board.matches), play.best), null)
        }
    }

    fun tap(index: Int) {
        if (!live) return
        val next = play.tap(index)
        if (next == play) return
        run.save(next.encode())
        if (next.miss >= 0) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            message.show(noMatch)
            if (motion) {
                shakeTile = index
                scope.launch {
                    shake.snapTo(0f)
                    repeat(3) { shake.animateTo(if (it % 2 == 0) 1f else -1f, tween(50)) }
                    shake.animateTo(0f, tween(60))
                }
            }
        } else {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        if (motion) {
            play.layers.forEachIndexed { tile, layers ->
                layers.forEachIndexed { role, layer ->
                    if (layer != null && next.layers[tile][role] == null) {
                        val item = TileGone(tile, role, layer, Animatable(0f))
                        gone.add(item)
                        scope.launch {
                            item.progress.animateTo(1f, tween(460))
                            gone.remove(item)
                        }
                    }
                }
            }
        }
        play = next
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp).verticalScroll(rememberScrollState())
                .testTag("games_tiles"),
            Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
        ) {
            // The run that is going on, and the best run so far. Both pop when they change.
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.games_tiles_run, play.run),
                    Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }.testTag("games_tiles_run"),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.games_count_best_run, play.best),
                    Modifier.testTag("games_tiles_best"),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                )
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), Alignment.Center) {
                GameMessageLine(message)
            }
            Text(
                stringResource(if (play.selected < 0) R.string.games_tiles_pick else R.string.games_tiles_next),
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                modifier = Modifier.testTag("games_tiles_hint"),
            )

            BoxWithConstraints(Modifier.widthIn(max = 440.dp).fillMaxWidth().aspectRatio(TILES_COLUMNS / TILES_ROWS.toFloat())) {
                Column(Modifier.fillMaxSize()) {
                    repeat(TILES_ROWS) { row ->
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            repeat(TILES_COLUMNS) { col ->
                                val index = row * TILES_COLUMNS + col
                                TileCell(
                                    board = board,
                                    index = index,
                                    layers = play.layers[index],
                                    selected = play.selected == index,
                                    enabled = live,
                                    intro = intro,
                                    row = row,
                                    col = col,
                                    wave = wave,
                                    shake = shake,
                                    shaking = shakeTile == index,
                                    gone = gone.filter { it.tile == index },
                                    onTap = { tap(index) },
                                    modifier = Modifier.weight(1f).fillMaxSize().padding(4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One tile: its layers, drawn in Canvas, with the drop, shake, clearing and finish motion read in the draw phase. */
@Composable
private fun TileCell(
    board: TilesBoard,
    index: Int,
    layers: List<TileLayer?>,
    selected: Boolean,
    enabled: Boolean,
    intro: Animatable<Float, AnimationVector1D>,
    row: Int,
    col: Int,
    wave: Animatable<Float, AnimationVector1D>,
    shake: Animatable<Float, AnimationVector1D>,
    shaking: Boolean,
    gone: List<TileGone>,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = tilesDescription(board, index, layers)
    val state = if (selected) stringResource(R.string.games_tiles_selected) else ""
    val pick = stringResource(R.string.games_tiles_pick_tile)
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val edge = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier
            .graphicsLayer {
                // The drop starts a little later for each tile, so the pieces fall in one after another.
                val t = ((intro.value - index / 30f * .4f) / .6f).coerceIn(0f, 1f)
                val lift = sin((wave.value * 1.7f - (col + row) / 11f * .6f).coerceIn(0f, 1f) * PI).toFloat() * .3f
                translationX = if (shaking) shake.value * 10.dp.toPx() else 0f
                translationY = -(1f - easeOut(t)) * 48.dp.toPx() - lift * 14.dp.toPx()
                alpha = t
            }
            .testTag("games_tiles_tile_$index")
            .background(surface, GameTileShape)
            .border(if (selected) 3.dp else 1.dp, edge, GameTileShape)
            .clickable(enabled = enabled, onClick = onTap)
            .semantics {
                contentDescription = description
                if (state.isNotEmpty()) stateDescription = state
                onClick(label = pick) { if (enabled) onTap(); enabled }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val side = minOf(this.size.width, this.size.height)
            val pattern = board.pattern
            drawLayers(pattern, layers, side)
            // Layers that are clearing: they shrink, turn and throw a few sparks.
            gone.forEach { item ->
                val p = item.progress.value
                val centre = Offset(this.size.width / 2, this.size.height / 2)
                val colour = hueColour(pattern.hues[item.layer.colour])
                withTransform({
                    rotate(degrees = 120f * p, pivot = centre)
                    scale(1f - p, 1f - p, pivot = centre)
                }) {
                    drawPath(shapePath(pattern.shapes[item.layer.shape], centre, side * LayerSize[item.role]), colour, alpha = 1f - p)
                }
                for (k in 0 until 6) {
                    val angle = k * PI / 3 + p
                    val from = side * (.12f + .2f * p)
                    val to = side * (.2f + .34f * p)
                    drawLine(
                        colour, Offset(centre.x + from * cos(angle).toFloat(), centre.y + from * sin(angle).toFloat()),
                        Offset(centre.x + to * cos(angle).toFloat(), centre.y + to * sin(angle).toFloat()),
                        strokeWidth = side * .028f, cap = StrokeCap.Round, alpha = 1f - p,
                    )
                }
            }
        }
    }
}

private fun easeOut(t: Float): Float = 1f - (1f - t) * (1f - t)

/** Describes a tile in words, layer by layer: "Tile 3: background circle in red, middle ...". */
@Composable
private fun tilesDescription(board: TilesBoard, index: Int, layers: List<TileLayer?>): String {
    val number = index + 1
    if (layers.all { it == null }) return stringResource(R.string.games_tiles_empty, number)
    val nothing = stringResource(R.string.games_tiles_nothing)
    val parts = layers.map { layer ->
        if (layer == null) nothing else stringResource(
            R.string.games_tiles_layer,
            stringResource(shapeName(board.pattern.shapes[layer.shape])),
            stringResource(hueName(board.pattern.hues[layer.colour])),
        )
    }
    return stringResource(R.string.games_tiles_describe, number, parts[0], parts[1], parts[2])
}
