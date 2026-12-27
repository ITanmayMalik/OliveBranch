// Draws the car park and lets each car slide along its own line.
package com.olive.app.ui.covers.park

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import com.olive.app.R
import com.olive.app.ui.shared.isMotionEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Kerb around the car park, as a share of one cell. */
private const val KERB = .28f

/** How far, in cells, a car must be pulled before letting go moves it on. */
private const val PULL = .32f

/** Where the red car ends up after it drives out, past the edge of the picture. */
private const val GONE = PARK_SIZE + 1f

/** The red car rolls back a touch, then pulls away. */
private val DriveOff = CubicBezierEasing(.6f, -.18f, .85f, .5f)

/** How long the drive out takes, for the win screen that follows it. */
internal const val PARK_DRIVE_MILLIS = 720

/** How long the red car waits for the last car to slide out of its way. */
internal const val PARK_WAIT_MILLIS = 200L

/**
 * The board to play on. It always runs left to right, because the exit is on the right.
 *
 * @param hint Move to point out, or null.
 * @param out Whether the red car has left.
 * @param arriving Whether the cars drop into place one by one, for a level that was just opened.
 */
@Composable
internal fun ParkBoardView(
    board: ParkBoard,
    positions: List<Int>,
    enabled: Boolean,
    hint: ParkMove?,
    out: Boolean,
    modifier: Modifier = Modifier,
    arriving: Boolean = false,
    onMove: (ParkMove) -> Unit,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.aspectRatio(1f).clipToBounds().testTag("park_board")) {
            val cell = constraints.maxWidth / (PARK_SIZE + 2 * KERB)
            val clear = !out && board.range(positions, 0).last == PARK_EXIT
            ParkGround(Modifier.fillMaxSize(), hint?.let { board.pieces[it.piece].cells(it.to) }, clear)
            // Only one car moves at a time, so two fingers can never push cars into each other.
            var held by remember(board) { mutableIntStateOf(-1) }
            board.pieces.indices.forEach { index ->
                key(board, index) {
                    ParkVehicle(
                        board, index, positions, cell, enabled && !out, out && index == 0, hint?.piece == index, arriving,
                        grab = { if (held == -1) { held = index; true } else false },
                        release = { if (held == index) held = -1 },
                        onMove = onMove,
                    )
                }
            }
        }
    }
}

/** A still picture of a board. */
@Composable
internal fun ParkPreview(board: ParkBoard, modifier: Modifier = Modifier) {
    val asphalt = ParkColor.asphalt
    val kerb = ParkColor.kerb
    Canvas(modifier.aspectRatio(1f)) {
        val cell = size.width / (PARK_SIZE + 2 * KERB)
        drawGround(cell, asphalt, kerb)
        board.pieces.forEachIndexed { index, piece ->
            val first = piece.cells(board.start[index]).first()
            val corner = Offset((first % PARK_SIZE + KERB) * cell, (first / PARK_SIZE + KERB) * cell)
            withTransform({ translate(corner.x, corner.y) }) { drawVehicle(index, piece, cell) }
        }
    }
}

@Composable
private fun ParkVehicle(
    board: ParkBoard,
    index: Int,
    positions: List<Int>,
    cell: Float,
    enabled: Boolean,
    leaving: Boolean,
    pointedOut: Boolean,
    arriving: Boolean,
    grab: () -> Boolean,
    release: () -> Unit,
    onMove: (ParkMove) -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val piece = board.pieces[index]
    val place = positions[index]
    val shown = remember { Animatable(place.toFloat()) }
    val scope = rememberCoroutineScope()
    val places by rememberUpdatedState(positions)
    val move by rememberUpdatedState(onMove)
    val settle: suspend (Float) -> Unit = {
        if (motion) shown.animateTo(it, spring(dampingRatio = .78f, stiffness = 700f)) else shown.snapTo(it)
    }
    LaunchedEffect(place, leaving) {
        when {
            !leaving -> settle(place.toFloat())
            motion -> {
                // A red car let go halfway leaves at once. One that stood still waits for the way to clear.
                if (shown.value == shown.value.roundToInt().toFloat()) delay(PARK_WAIT_MILLIS)
                shown.animateTo(GONE, tween(PARK_DRIVE_MILLIS, easing = DriveOff))
            }
            else -> shown.snapTo(GONE)
        }
    }
    val haptic = LocalHapticFeedback.current
    var lifted by remember { mutableStateOf(false) }
    val lift by animateFloatAsState(if (lifted && motion) 1f else 0f, spring(dampingRatio = .6f, stiffness = 600f), label = "car lift")
    val drop = remember { Animatable(if (arriving && motion) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (drop.value < 1f) {
            delay(90L + index * 38L)
            drop.animateTo(1f, spring(dampingRatio = .62f, stiffness = 380f))
        }
    }
    val range = remember(positions) { board.range(positions, index) }
    val beat = if (pointedOut) hintPulse(motion) else null
    val spoken = parkSpoken(piece, index, place)
    val back = stringResource(if (piece.horizontal) R.string.park_move_left else R.string.park_move_up)
    val forward = stringResource(if (piece.horizontal) R.string.park_move_right else R.string.park_move_down)
    val density = LocalDensity.current
    val long = with(density) { (cell * piece.length).toDp() }
    val wide = with(density) { cell.toDp() }
    Canvas(
        Modifier
            .zIndex(if (lifted) 1f else 0f)
            .offset {
                val along = ((shown.value + KERB) * cell).roundToInt()
                val across = ((piece.line + KERB) * cell).roundToInt()
                if (piece.horizontal) IntOffset(along, across) else IntOffset(across, along)
            }
            .size(if (piece.horizontal) long else wide, if (piece.horizontal) wide else long)
            .graphicsLayer {
                val scale = (.55f + .45f * drop.value) * (1f + .045f * lift)
                scaleX = scale
                scaleY = scale
                alpha = (drop.value * 2f).coerceIn(0f, 1f)
            }
            .testTag("park_piece_$index")
            .semantics {
                contentDescription = spoken
                if (enabled) customActions = buildList {
                    if (range.first < place) add(CustomAccessibilityAction(back) { onMove(ParkMove(index, place - 1)); true })
                    if (range.last > place) add(CustomAccessibilityAction(forward) { onMove(ParkMove(index, place + 1)); true })
                }
            }
            .pointerInput(enabled, board, cell) {
                if (!enabled) return@pointerInput
                var holding = false
                var limits = 0..0
                var pulled by mutableFloatStateOf(0f)
                val begin: (Offset) -> Unit = {
                    holding = grab()
                    if (holding) {
                        lifted = true
                        limits = board.range(places, index)
                        pulled = shown.value
                    }
                }
                val drag: (Float) -> Unit = { amount ->
                    if (holding) {
                        val before = pulled
                        pulled = (pulled + amount / cell).coerceIn(limits.first.toFloat(), limits.last.toFloat())
                        // A small knock when the car touches the next one or the kerb.
                        val touches = pulled == limits.first.toFloat() || pulled == limits.last.toFloat()
                        if (touches && pulled != before) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val to = pulled
                        scope.launch { shown.snapTo(to) }
                    }
                }
                val end = {
                    if (holding) {
                        holding = false
                        lifted = false
                        release()
                        val from = places[index]
                        // Checked again, because Undo may have brought another car back meanwhile.
                        val target = parkLanding(from, pulled).coerceIn(board.range(places, index))
                        if (target != from) move(ParkMove(index, target)) else scope.launch { settle(from.toFloat()) }
                    }
                }
                try {
                    if (piece.horizontal) detectHorizontalDragGestures(begin, end, end) { change, amount -> change.consume(); drag(amount) }
                    else detectVerticalDragGestures(begin, end, end) { change, amount -> change.consume(); drag(amount) }
                } finally {
                    // The page can close under a finger. The car goes back, so the board never stays held.
                    if (holding) {
                        lifted = false
                        release()
                        scope.launch { settle(places[index].toFloat()) }
                    }
                }
            },
    ) {
        // The shadow falls further away from a lifted car.
        val shade = cell * (.05f + .07f * lift)
        val edge = Offset(cell * .13f, cell * .13f)
        drawRoundRect(
            ParkColor.glass.copy(alpha = .28f), edge + Offset(shade * .6f, shade),
            Size(size.width - 2 * edge.x, size.height - 2 * edge.y), CornerRadius(cell * .2f),
        )
        val speed = if (leaving) ((shown.value - place) / 1.6f).coerceIn(0f, 1f) else 0f
        if (speed > 0f) for (streak in 0..2) {
            val across = cell * (.3f + streak * .2f)
            drawLine(
                ParkColor.line.copy(alpha = .55f * speed), Offset(-cell * (.25f + (.7f + streak % 2 * .5f) * speed), across),
                Offset(-cell * .12f, across), cell * .05f, StrokeCap.Round,
            )
        }
        drawVehicle(index, piece, cell)
        if (pointedOut) {
            val inset = cell * (.03f - .05f * (beat?.value ?: 0f))
            drawRoundRect(
                ParkColor.line, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset),
                CornerRadius(cell * .26f), Stroke(cell * .06f),
            )
        }
    }
}

/** A vehicle and its place, in words. */
@Composable
internal fun parkSpoken(piece: ParkPiece, index: Int, place: Int): String {
    val name = when {
        index == 0 -> stringResource(R.string.park_red_car)
        piece.length == 2 -> stringResource(R.string.park_car, index)
        else -> stringResource(R.string.park_truck, index)
    }
    val row = if (piece.horizontal) piece.line else place
    val column = if (piece.horizontal) place else piece.line
    return "$name, ${stringResource(R.string.park_place, row + 1, column + 1)}"
}

/** Cell a car settles on. A short pull is enough, so nobody has to drag exactly halfway. */
internal fun parkLanding(from: Int, pulled: Float): Int {
    val distance = pulled - from
    val whole = distance.toInt()
    val rest = abs(distance - whole)
    return from + whole + if (rest >= PULL) (if (distance > 0) 1 else -1) else 0
}

/** Asphalt, bays and kerb, with the cells a hint points to. */
@Composable
private fun ParkGround(modifier: Modifier, target: List<Int>?, clear: Boolean) {
    val asphalt = ParkColor.asphalt
    val kerb = ParkColor.kerb
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    // The arrows light up one after another once nothing is left in the red car's way.
    val run = if (clear && motion) rememberInfiniteTransition(label = "exit").animateFloat(
        0f, PARK_SIZE + 2f, infiniteRepeatable(tween(1_100, easing = LinearEasing)), label = "exit arrows",
    ) else null
    val pulse = if (target != null) hintPulse(motion) else null
    Canvas(modifier) {
        val cell = size.width / (PARK_SIZE + 2 * KERB)
        drawGround(cell, asphalt, kerb, run?.value)
        if (target != null) {
            val first = target.first()
            val last = target.last()
            val corner = Offset((first % PARK_SIZE + KERB + .08f) * cell, (first / PARK_SIZE + KERB + .08f) * cell)
            val end = Offset((last % PARK_SIZE + KERB + .92f) * cell, (last / PARK_SIZE + KERB + .92f) * cell)
            drawRoundRect(ParkColor.line.copy(alpha = .16f + .16f * (pulse?.value ?: .4f)), corner, Size(end.x - corner.x, end.y - corner.y), CornerRadius(cell * .22f))
            drawRoundRect(
                ParkColor.line, corner, Size(end.x - corner.x, end.y - corner.y), CornerRadius(cell * .22f),
                Stroke(cell * .05f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(cell * .16f, cell * .11f))),
            )
        }
    }
}

/** Swings between 0 and 1, for the car and the place a hint points to. */
@Composable
private fun hintPulse(motion: Boolean): State<Float> =
    if (!motion) remember { mutableFloatStateOf(0f) }
    else rememberInfiniteTransition(label = "hint").animateFloat(
        0f, 1f, infiniteRepeatable(tween(620, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "hint pulse",
    )

/** @param run Place of the light running along the arrows, or null when they rest. */
private fun DrawScope.drawGround(cell: Float, asphalt: Color, kerb: Color, run: Float? = null) {
    val edge = KERB * cell
    val inner = PARK_SIZE * cell
    drawRoundRect(kerb, cornerRadius = CornerRadius(cell * .45f))
    drawRoundRect(asphalt, Offset(edge, edge), Size(inner, inner), CornerRadius(cell * .2f))
    // The gap in the kerb is the way out.
    val exit = Offset(edge + inner - cell * .3f, edge + 2 * cell)
    drawRect(asphalt, exit, Size(edge + cell * .3f, cell))
    val paint = ParkColor.line.copy(alpha = .16f)
    for (row in 0 until PARK_SIZE) for (column in 0 until PARK_SIZE) {
        if (row == 2) continue
        val gap = cell * .07f
        drawRoundRect(
            paint, Offset(edge + column * cell + gap, edge + row * cell + gap), Size(cell - 2 * gap, cell - 2 * gap),
            CornerRadius(cell * .14f), Stroke(cell * .025f),
        )
    }
    // Arrows along the red car's row point to the exit.
    val middle = edge + 2.5f * cell
    for (column in 0 until PARK_SIZE) {
        val tip = edge + (column + .62f) * cell
        val wing = cell * .14f
        val glow = if (run == null) .4f else .4f + .6f * (1f - abs(run - column - .5f) / 1.4f).coerceIn(0f, 1f)
        drawLine(paint.copy(alpha = glow), Offset(tip - wing, middle - wing), Offset(tip, middle), cell * .06f, StrokeCap.Round)
        drawLine(paint.copy(alpha = glow), Offset(tip - wing, middle + wing), Offset(tip, middle), cell * .06f, StrokeCap.Round)
    }
}

/** Draws one vehicle from above, at the origin. Some face the other way, so the park looks lived in. */
internal fun DrawScope.drawVehicle(index: Int, piece: ParkPiece, cell: Float) {
    val color = if (index == 0) ParkColor.red else ParkColor.cars[(index - 1) % ParkColor.cars.size]
    val long = cell * piece.length
    withTransform({
        if (!piece.horizontal) {
            translate(cell, 0f)
            rotate(90f, Offset.Zero)
        }
        if (index != 0 && index % 2 == 0) rotate(180f, Offset(long / 2f, cell / 2f))
    }) {
        val left = cell * .09f
        val top = cell * .15f
        val length = long - 2 * left
        val width = cell - 2 * top
        fun block(paint: Color, x: Float, y: Float, w: Float, h: Float, round: Float) =
            drawRoundRect(paint, Offset(left + x * cell, top + y * cell), Size(w * cell, h * cell), CornerRadius(round * cell))
        val l = length / cell
        val w = width / cell
        // Wheels show just past the body.
        for (x in listOf(.24f, l - .46f)) {
            block(ParkColor.glass, x, -.05f, .22f, .12f, .04f)
            block(ParkColor.glass, x, w - .07f, .22f, .12f, .04f)
        }
        block(color, 0f, 0f, l, w, .2f)
        block(ParkColor.lamp, l - .09f, .07f, .07f, .15f, .03f)
        block(ParkColor.lamp, l - .09f, w - .22f, .07f, .15f, .03f)
        if (piece.length == 2) {
            block(ParkColor.glass, .3f, .07f, l - .82f, w - .14f, .14f)
            block(color, .46f, .11f, l - 1.2f, w - .22f, .08f)
            if (index == 0) {
                block(ParkColor.line, .04f, w / 2 - .055f, .2f, .11f, .03f)
                block(ParkColor.line, .5f, w / 2 - .055f, l - 1.28f, .11f, .03f)
                block(ParkColor.line, l - .46f, w / 2 - .055f, .32f, .11f, .03f)
            }
        } else {
            // A truck has a windscreen near the front and a ribbed load bed behind it.
            block(ParkColor.glass, l - .56f, .08f, .22f, w - .16f, .07f)
            block(ParkColor.glass.copy(alpha = .2f), .1f, .08f, l - .82f, w - .16f, .09f)
            for (rib in 1..4) block(ParkColor.glass.copy(alpha = .28f), .1f + rib * (l - .82f) / 5f - .02f, .08f, .04f, w - .16f, .02f)
        }
    }
}
