// The Domino Dots page: a small board of coloured areas, a tray of dominoes to lay on it, and the rule of each area.
package com.olive.app.ui.covers.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.rememberOliveMotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.math.roundToInt
import kotlin.math.sin

/** Largest square on the board, so a small board keeps its size on tall screens. */
private val CellMax = 52.dp

/** Size of a tray slot, and of one square of a tray domino. */
private val TraySlot = 84.dp
private val TrayCell = 36.dp

/** Dot positions on a 3 by 3 grid, row by row, for each value. */
private val Pips = listOf(
    emptyList(), listOf(4), listOf(0, 8), listOf(0, 4, 8), listOf(0, 2, 6, 8), listOf(0, 2, 4, 6, 8), listOf(0, 2, 3, 5, 6, 8),
)

private val AreaLight = listOf(Color(0xFFDCE7F7), Color(0xFFF7E1D3), Color(0xFFD8EEE6), Color(0xFFE8E0F6), Color(0xFFF4DCE4), Color(0xFFDDE9D3))
private val AreaDark = listOf(Color(0xFF2D4166), Color(0xFF5B4134), Color(0xFF2A4D45), Color(0xFF3D3362), Color(0xFF5B3447), Color(0xFF3C4D31))
private val Ink = Color(0xFF1B2033)

/** Game state for one day. */
private class DotsSession(puzzle: DotsPuzzle, saved: String?) {
    private val restored = DotsLogic.decode(puzzle, saved)
    var hints by mutableIntStateOf(restored?.first ?: 0)
    var placements by mutableStateOf(restored?.second ?: emptyList<DotsPlacement>())
}

@Composable
internal fun DotsGame(run: GameRun, modifier: Modifier = Modifier) {
    val puzzle = remember(run.puzzle) { DotsLogic.parse(run.puzzle) }
    if (puzzle == null) {
        Box(modifier.fillMaxSize().padding(16.dp), Alignment.Center) {
            Text(stringResource(R.string.games_dots_unavailable), textAlign = TextAlign.Center)
        }
        return
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        DotsPage(run, puzzle, minOf((maxWidth - 32.dp) / puzzle.cols, CellMax))
    }
}

@Composable
private fun DotsPage(run: GameRun, puzzle: DotsPuzzle, cell: Dp) {
    val session = remember(run.day, run.puzzle) { DotsSession(puzzle, run.saved) }
    val finished = run.result != null
    val shown = if (finished) puzzle.pairs.indices.map { DotsPlacement(it, puzzle.pairs[it][0], puzzle.pairs[it][1], false) } else session.placements
    val solved = DotsLogic.solved(puzzle, shown)
    val motion = run.motion && rememberOliveMotion()
    val interactive = run.enabled && !finished && !solved
    val haptic = LocalHapticFeedback.current
    val message = rememberGameMessage()
    val dark = LocalOliveDark.current
    val paper = if (dark) Color(0xFFD3DAE8) else Color(0xFFFBF6EA)
    val right = GamesColor.right
    val wrong = GamesColor.wrong
    val noFitText = stringResource(R.string.games_dots_no_fit)
    val pickText = stringResource(R.string.games_dots_pick_first)
    val brokenText = stringResource(R.string.games_dots_rules_broken)
    val hintText = stringResource(R.string.games_dots_hint_used)
    val noHintText = stringResource(R.string.games_dots_hint_none)
    val placeLabel = stringResource(R.string.games_dots_place_here)
    val turnLabel = stringResource(R.string.games_dots_turn)
    val order = remember(run.day) { DotsLogic.trayOrder(puzzle.pairs.size, run.day.toEpochDay()) }
    val turns = remember(run.day) { mutableStateListOf<Int>().apply { repeat(puzzle.pairs.size) { add(0) } } }
    var selected by remember(run.day) { mutableIntStateOf(-1) }
    var dragging by remember(run.day) { mutableIntStateOf(-1) }
    var dragAt by remember(run.day) { mutableStateOf(Offset.Zero) }
    var boardAt by remember(run.day) { mutableStateOf(Offset.Zero) }
    var rootAt by remember(run.day) { mutableStateOf(Offset.Zero) }
    var lastCell by remember(run.day) { mutableIntStateOf(-1) }
    var snaps by remember(run.day) { mutableIntStateOf(0) }
    var justSolved by remember(run.day) { mutableStateOf(false) }
    val origins = remember(run.day) { HashMap<Int, Offset>() }
    val done = remember(run.day) { mutableStateOf(false) }
    val snap = remember { Animatable(1f) }
    val hop = remember { Animatable(0f) }
    val wave = remember { Animatable(0f) }
    val density = LocalDensity.current
    val cellPx = with(density) { cell.toPx() }

    LaunchedEffect(snaps) {
        if (motion && snaps > 0) {
            snap.snapTo(1.14f)
            snap.animateTo(1f, spring(dampingRatio = .45f, stiffness = 500f))
        }
    }
    // A restored finished board ends at once. A win made here plays the wave and the hop first.
    LaunchedEffect(solved, finished) {
        if (solved && !finished && !done.value) {
            done.value = true
            if (justSolved && motion) {
                wave.snapTo(0f)
                wave.animateTo(1f, tween(700, easing = LinearEasing))
                hop.snapTo(0f)
                hop.animateTo(1f, tween(1000, easing = LinearEasing))
            }
            run.finish(GameResult(DotsLogic.stars(session.hints), session.hints), null)
        }
    }

    fun store(next: List<DotsPlacement>) {
        session.placements = next
        run.save(DotsLogic.encode(next, session.hints))
    }

    fun placeAt(domino: Int, first: Int): Boolean {
        val turn = turns[domino]
        val second = DotsLogic.partner(puzzle, first, turn % 2 == 0)
        val next = DotsLogic.place(puzzle, session.placements, domino, first, second, turn >= 2)
        if (next == null) {
            message.show(noFitText)
            return false
        }
        store(next)
        lastCell = first
        snaps++
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (next.size == puzzle.pairs.size) {
            if (DotsLogic.solved(puzzle, next)) {
                justSolved = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            } else {
                message.show(brokenText)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
        return true
    }

    fun boardTap(cell: Int) {
        if (!interactive || cell < 0) return
        val covering = session.placements.firstOrNull { it.first == cell || it.second == cell }
        if (covering != null) {
            store(session.placements.filter { it != covering })
            selected = -1
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            return
        }
        if (selected < 0) {
            message.show(pickText)
            return
        }
        if (placeAt(selected, cell)) selected = -1
    }

    fun turn(domino: Int) {
        if (!interactive) return
        turns[domino] = (turns[domino] + 1) % 4
        selected = domino
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun drop(domino: Int, at: Offset) {
        dragging = -1
        val local = at - boardAt
        val first = DotsLogic.anchorAt(puzzle, turns[domino] % 2 == 0, local.x / cellPx, local.y / cellPx)
        if (first >= 0) placeAt(domino, first)
    }

    fun hint() {
        if (!interactive) return
        val before = session.placements
        val next = DotsLogic.hintPlacement(puzzle, before)
        if (next == null) {
            message.show(noHintText)
            return
        }
        session.hints++
        store(next)
        lastCell = next.first { pl -> before.none { it == pl } }.first
        snaps++
        selected = -1
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        message.show(hintText)
        if (DotsLogic.solved(puzzle, next)) justSolved = true
    }

    val values = DotsLogic.valuesOf(puzzle, shown)
    val ruleTexts = puzzle.areas.map { ruleSpoken(it) }
    val placed = shown.map { it.domino }
    val tray = order.filter { it !in placed }
    val hintCount = stringResource(R.string.games_count_hints, session.hints)
    val palette = if (dark) AreaDark else AreaLight

    Box(Modifier.fillMaxSize().onGloballyPositioned { rootAt = it.positionInRoot() }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(cell * puzzle.cols, cell * puzzle.rows).onGloballyPositioned { boardAt = it.positionInRoot() }
                    .testTag("games_dots_board"),
            ) {
                Canvas(
                    Modifier.fillMaxSize().pointerInput(interactive) {
                        detectTapGestures { at -> boardTap(puzzle.at(floor(at.y / cellPx).toInt(), floor(at.x / cellPx).toInt())) }
                    },
                ) {
                    drawAreas(puzzle, cellPx, palette, if (dark) Color(0xFF8E96B8) else Color(0xFF565D76))
                    if (dragging >= 0) drawGhost(puzzle, shown, turns[dragging], dragAt - boardAt, cellPx, right, wrong)
                    shown.forEachIndexed { k, pl ->
                        val first = puzzle.cells[pl.first]
                        val second = puzzle.cells[pl.second]
                        val horizontal = first.row == second.row
                        val lift = if (finished || !motion) 0f else (sin(((hop.value - k * .06f) / .4f).coerceIn(0f, 1f) * PI).toFloat() * 10.dp.toPx())
                        val grow = if (pl.first == lastCell && !finished) snap.value else 1f
                        val x = minOf(first.col, second.col) * cellPx
                        val y = minOf(first.row, second.row) * cellPx
                        withTransform({
                            translate(0f, -lift)
                            scale(grow, grow, Offset(x + cellPx * (if (horizontal) 1f else .5f), y + cellPx * (if (horizontal) .5f else 1f)))
                        }) {
                            drawTile(
                                Offset(x + 3f, y + 3f), Size((if (horizontal) 2 else 1) * cellPx - 6f, (if (horizontal) 1 else 2) * cellPx - 6f),
                                values[minOf(pl.first, pl.second)], values[maxOf(pl.first, pl.second)], Ink, paper, cellPx,
                            )
                        }
                    }
                    if (wave.value in 0.001f..0.999f && lastCell >= 0) {
                        val col = puzzle.cells[lastCell]
                        for (c in puzzle.cells) {
                            val dr = (c.row - col.row).toFloat()
                            val dc = (c.col - col.col).toFloat()
                            val dist = sqrt(dr * dr + dc * dc)
                            val near = (1f - abs(wave.value * 10f - dist) / 1.5f).coerceIn(0f, 1f)
                            if (near > 0f) drawRect(right.copy(alpha = .3f * near), Offset(c.col * cellPx, c.row * cellPx), Size(cellPx, cellPx))
                        }
                    }
                }
                puzzle.areas.forEach { area ->
                    if (area.rule == DotsRule.FREE) return@forEach
                    // On the lower right corner of the area, where it covers no dots.
                    val last = puzzle.cells[area.cells.max()]
                    RuleBadge(ruleLabel(area), cell * (last.col + 1) - BadgeWidth / 2, cell * (last.row + 1) - BadgeHeight * .62f, DotsLogic.areaState(puzzle, area, values), right, wrong)
                }
                puzzle.cells.forEachIndexed { i, c ->
                    val state = if (values[i] < 0) stringResource(R.string.games_dots_cell_empty) else stringResource(R.string.games_dots_cell_dots, values[i])
                    val spoken = stringResource(R.string.games_dots_cell_spoken, c.row + 1, c.col + 1, ruleTexts[c.area], state)
                    Box(
                        Modifier.offset(cell * c.col, cell * c.row).size(cell).testTag("games_dots_cell_$i")
                            .semantics {
                                contentDescription = spoken
                                onClick(placeLabel) {
                                    boardTap(i)
                                    true
                                }
                            },
                    )
                }
            }
            GameMessageLine(message)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                GameButton(stringResource(R.string.games_hint), { hint() }, Modifier.testTag("games_dots_hint"), interactive)
                Text(hintCount, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            tray.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), Arrangement.Center) {
                    row.forEach { d ->
                        DotsTraySlot(
                            d, puzzle, turns[d], selected == d, dragging == d, interactive, paper, turnLabel,
                            onTurn = { turn(d) },
                            onStart = { at ->
                                if (interactive) {
                                    dragging = d
                                    dragAt = (origins[d] ?: Offset.Zero) + at
                                    selected = d
                                }
                            },
                            onMove = { at -> dragAt = (origins[d] ?: Offset.Zero) + at },
                            onEnd = { if (dragging == d) drop(d, dragAt) },
                            onCancel = { if (dragging == d) dragging = -1 },
                            onPlaced = { origins[d] = it },
                        )
                    }
                }
            }
        }
        if (dragging >= 0) {
            val turn = turns[dragging]
            val horizontal = turn % 2 == 0
            val (first, second) = firstSecond(puzzle, dragging, turn)
            val half = cellPx / 2
            Box(
                Modifier.offset {
                    IntOffset(
                        (dragAt.x - rootAt.x - (if (horizontal) cellPx else half)).roundToInt(),
                        (dragAt.y - rootAt.y - (if (horizontal) half else cellPx)).roundToInt(),
                    )
                }.graphicsLayer { scaleX = 1.08f; scaleY = 1.08f; shadowElevation = 10f }
                    .size(if (horizontal) cell * 2 else cell, if (horizontal) cell else cell * 2),
            ) {
                Canvas(Modifier.fillMaxSize()) { drawTile(Offset.Zero, size, first, second, Ink, paper, cellPx) }
            }
        }
    }
}

/** The dots a tray domino shows, first square (left or top) first, for its turn. */
private fun firstSecond(p: DotsPuzzle, domino: Int, turn: Int): Pair<Int, Int> {
    val (a, b) = DotsLogic.dotsOf(p, domino)
    return if (turn < 2) a to b else b to a
}

@Composable
private fun DotsTraySlot(
    domino: Int,
    p: DotsPuzzle,
    turn: Int,
    chosen: Boolean,
    lifted: Boolean,
    enabled: Boolean,
    paper: Color,
    turnLabel: String,
    onTurn: () -> Unit,
    onStart: (Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
    onPlaced: (Offset) -> Unit,
) {
    val (first, second) = firstSecond(p, domino, turn)
    val horizontal = turn % 2 == 0
    val spoken = stringResource(R.string.games_dots_tray_spoken, first, second)
    val density = LocalDensity.current
    val tileW = with(density) { (if (horizontal) TrayCell * 2 else TrayCell).toPx() }
    val tileH = with(density) { (if (horizontal) TrayCell else TrayCell * 2).toPx() }
    Box(
        Modifier.size(TraySlot).onGloballyPositioned { onPlaced(it.positionInRoot()) }
            .graphicsLayer { alpha = if (lifted) .35f else 1f }
            .testTag("games_dots_tray_$domino")
            .semantics {
                contentDescription = spoken
                onClick(turnLabel) {
                    onTurn()
                    true
                }
            }
            .pointerInput(domino, enabled) { if (enabled) detectTapGestures { onTurn() } }
            .pointerInput(domino, enabled) {
                if (enabled) {
                    detectDragGestures(
                        onDragStart = onStart,
                        onDrag = { change, _ ->
                            change.consume()
                            onMove(change.position)
                        },
                        onDragEnd = onEnd,
                        onDragCancel = onCancel,
                    )
                }
            },
        Alignment.Center,
    ) {
        Canvas(Modifier.size(TraySlot)) {
            drawTile(
                Offset((size.width - tileW) / 2, (size.height - tileH) / 2), Size(tileW, tileH), first, second, Ink, paper, TrayCell.toPx(),
            )
            if (chosen) drawRoundRect(Ink.copy(alpha = .5f), Offset(2f, 2f), Size(size.width - 4f, size.height - 4f), CornerRadius(14f), Stroke(3f))
        }
    }
}

/** Area fills, and dashed lines where one area meets another or the edge. */
private fun DrawScope.drawAreas(p: DotsPuzzle, cellPx: Float, palette: List<Color>, line: Color) {
    val gap = 2f
    for (c in p.cells) {
        drawRoundRect(
            palette[c.area % palette.size], Offset(c.col * cellPx + gap, c.row * cellPx + gap), Size(cellPx - 2 * gap, cellPx - 2 * gap),
            CornerRadius(cellPx * .16f),
        )
    }
    val dash = PathEffect.dashPathEffect(floatArrayOf(cellPx * .12f, cellPx * .08f))
    val width = 1.5f
    for (c in p.cells) {
        val x = c.col * cellPx
        val y = c.row * cellPx
        val sides = listOf(
            Triple(-1 to 0, Offset(x + gap, y + gap), Offset(x + cellPx - gap, y + gap)),
            Triple(1 to 0, Offset(x + gap, y + cellPx - gap), Offset(x + cellPx - gap, y + cellPx - gap)),
            Triple(0 to -1, Offset(x + gap, y + gap), Offset(x + gap, y + cellPx - gap)),
            Triple(0 to 1, Offset(x + cellPx - gap, y + gap), Offset(x + cellPx - gap, y + cellPx - gap)),
        )
        for ((step, start, end) in sides) {
            val n = p.at(c.row + step.first, c.col + step.second)
            if (n < 0 || p.cells[n].area != c.area) drawLine(line, start, end, width, pathEffect = dash)
        }
    }
}

/** A pale shape over the two squares a dragged domino would cover: right when it fits, wrong when it does not. */
private fun DrawScope.drawGhost(
    p: DotsPuzzle,
    placements: List<DotsPlacement>,
    turn: Int,
    local: Offset,
    cellPx: Float,
    right: Color,
    wrong: Color,
) {
    val horizontal = turn % 2 == 0
    val first = DotsLogic.anchorAt(p, horizontal, local.x / cellPx, local.y / cellPx)
    if (first < 0) return
    val second = DotsLogic.partner(p, first, horizontal)
    if (second < 0) return
    val a = p.cells[first]
    val b = p.cells[second]
    val x = minOf(a.col, b.col) * cellPx + 3f
    val y = minOf(a.row, b.row) * cellPx + 3f
    val w = (if (horizontal) 2 else 1) * cellPx - 6f
    val h = (if (horizontal) 1 else 2) * cellPx - 6f
    val fits = DotsLogic.canPlace(p, placements, -1, first, second)
    drawRoundRect(
        if (fits) right else wrong, Offset(x, y), Size(w, h), CornerRadius(cellPx * .24f), Stroke(3f),
    )
}

/** One domino with its dots, drawn at [topLeft] in the given [size]: left or top half gets [first]. */
private fun DrawScope.drawTile(topLeft: Offset, size: Size, first: Int, second: Int, ink: Color, paper: Color, cellPx: Float) {
    val radius = CornerRadius(cellPx * .2f)
    drawRoundRect(paper, topLeft, size, radius)
    drawRoundRect(ink.copy(alpha = .35f), topLeft, size, radius, Stroke(1.5f))
    val horizontal = size.width > size.height
    if (horizontal) {
        drawLine(ink.copy(alpha = .35f), Offset(topLeft.x + size.width / 2, topLeft.y + 6f), Offset(topLeft.x + size.width / 2, topLeft.y + size.height - 6f), 1.5f)
    } else {
        drawLine(ink.copy(alpha = .35f), Offset(topLeft.x + 6f, topLeft.y + size.height / 2), Offset(topLeft.x + size.width - 6f, topLeft.y + size.height / 2), 1.5f)
    }
    for ((k, value) in listOf(first, second).withIndex()) {
        val hx = if (horizontal) topLeft.x + size.width / 2 * k else topLeft.x
        val hy = if (horizontal) topLeft.y else topLeft.y + size.height / 2 * k
        val hw = if (horizontal) size.width / 2 else size.width
        val hh = if (horizontal) size.height else size.height / 2
        val pad = minOf(hw, hh) * .25f
        val gridW = hw - 2 * pad
        val gridH = hh - 2 * pad
        val dotRadius = minOf(hw, hh) * .08f
        for (i in Pips.getOrElse(value) { emptyList() }) {
            val col = i % 3
            val row = i / 3
            drawCircle(ink, dotRadius, Offset(hx + pad + gridW * (col / 2f), hy + pad + gridH * (row / 2f)))
        }
    }
}

private val BadgeWidth = 34.dp
private val BadgeHeight = 20.dp

/** The rule badge on an area: its label, with a tick when it is met or a cross when it is broken. */
@Composable
private fun RuleBadge(label: String, x: Dp, y: Dp, state: Boolean?, right: Color, wrong: Color) {
    val colors = MaterialTheme.colorScheme
    val back = when (state) {
        true -> right
        false -> wrong
        null -> colors.inverseSurface
    }
    val ink = if (state == null) colors.inverseOnSurface else colors.surface
    Box(Modifier.offset(x, y).size(BadgeWidth, BadgeHeight).testTag("games_dots_rule_$label"), Alignment.Center) {
        Row(
            Modifier.background(back, RoundedCornerShape(50)).height(BadgeHeight).widthIn(min = BadgeHeight).padding(horizontal = 5.dp),
            Arrangement.Center, Alignment.CenterVertically,
        ) {
            // The badge keeps its size on the board, so its number does not grow with the text size.
            Text(label, fontSize = with(LocalDensity.current) { 13.dp.toSp() }, lineHeight = with(LocalDensity.current) { 16.dp.toSp() }, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
            if (state != null) Canvas(Modifier.padding(start = 2.dp).size(8.dp)) {
                val wide = 1.8.dp.toPx()
                if (state) {
                    drawLine(ink, Offset(0f, size.height * .55f), Offset(size.width * .38f, size.height * .9f), wide, StrokeCap.Round)
                    drawLine(ink, Offset(size.width * .38f, size.height * .9f), Offset(size.width, size.height * .12f), wide, StrokeCap.Round)
                } else {
                    drawLine(ink, Offset(0f, 0f), Offset(size.width, size.height), wide, StrokeCap.Round)
                    drawLine(ink, Offset(size.width, 0f), Offset(0f, size.height), wide, StrokeCap.Round)
                }
            }
        }
    }
}

/** Short text for an area's rule, shown on its badge. */
private fun ruleLabel(area: DotsArea): String = when (area.rule) {
    DotsRule.SUM -> "${area.arg}"
    DotsRule.EQUAL -> "="
    DotsRule.DIFFERENT -> "≠"
    DotsRule.MORE -> ">${area.arg}"
    DotsRule.LESS -> "<${area.arg}"
    DotsRule.FREE -> ""
}

/** The rule in words, for screen readers. */
@Composable
private fun ruleSpoken(area: DotsArea): String = when (area.rule) {
    DotsRule.SUM -> stringResource(R.string.games_dots_rule_sum, area.arg)
    DotsRule.EQUAL -> stringResource(R.string.games_dots_rule_equal)
    DotsRule.DIFFERENT -> stringResource(R.string.games_dots_rule_different)
    DotsRule.MORE -> stringResource(R.string.games_dots_rule_more, area.arg)
    DotsRule.LESS -> stringResource(R.string.games_dots_rule_less, area.arg)
    DotsRule.FREE -> stringResource(R.string.games_dots_rule_free)
}
