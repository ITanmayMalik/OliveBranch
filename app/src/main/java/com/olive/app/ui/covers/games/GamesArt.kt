// A small drawing for each game, in white on the game's own colour.
package com.olive.app.ui.covers.games

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The sign of a game. It is only decoration; the game's name is always written beside it. */
@Composable
internal fun GameArt(game: GameId, modifier: Modifier = Modifier) = Canvas(modifier) { drawGame(game, Color.White, size.minDimension / 10f) }

/** Drawn on a square of ten by ten units. */
private fun DrawScope.drawGame(game: GameId, ink: Color, u: Float) {
    val soft = ink.copy(alpha = .38f)
    fun box(x: Float, y: Float, w: Float, h: Float, color: Color = ink, round: Float = .5f) =
        drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(round * u))
    fun dot(x: Float, y: Float, r: Float, color: Color = ink) = drawCircle(color, r * u, Offset(x * u, y * u))
    fun line(x: Float, y: Float, x2: Float, y2: Float, color: Color = ink, wide: Float = .7f) =
        drawLine(color, Offset(x * u, y * u), Offset(x2 * u, y2 * u), wide * u, StrokeCap.Round)
    when (game) {
        GameId.FIVE -> for (row in 0..2) for (column in 0..4) {
            val lit = row == 2 || (row == 1 && column in 1..3) || (row == 0 && column == 1)
            box(.2f + column * 1.96f, 2.1f + row * 1.96f, 1.72f, 1.72f, if (lit) ink else soft, .4f)
        }
        GameId.GROUPS -> for (row in 0..3) for (column in 0..3)
            box(.4f + column * 2.36f, .4f + row * 2.36f, 2.08f, 2.08f, if ((row * 3 + column * 2 + row / 2) % 4 == 0 || row == 3) ink else soft, .6f)
        GameId.QUICK, GameId.CROSS -> {
            val cells = if (game == GameId.QUICK) 4 else 5
            val step = 9.4f / cells
            for (row in 0 until cells) for (column in 0 until cells) {
                val hole = if (cells == 4) (row == 0 && column == 3) || (row == 3 && column == 0) else (row + column) % 2 == 1 && row % 2 == 1
                box(.3f + column * step, .3f + row * step, step - .3f, step - .3f, if (hole) soft.copy(alpha = .2f) else ink, .35f)
            }
        }
        GameId.TRAIL -> {
            val path = listOf(1.6f to 1.6f, 1.6f to 5f, 5f to 8.4f, 5f to 5f, 8.4f to 1.6f, 8.4f to 5f)
            for (row in 0..2) for (column in 0..2) dot(1.6f + column * 3.4f, 1.6f + row * 3.4f, .8f, soft)
            path.zipWithNext { a, b -> line(a.first, a.second, b.first, b.second, ink, .75f) }
            path.forEach { (x, y) -> dot(x, y, 1.05f) }
        }
        GameId.WHEEL -> {
            dot(5f, 5f, 1.75f)
            repeat(6) { val turn = it * PI.toFloat() / 3 - .52f; dot(5f + cos(turn) * 3.65f, 5f + sin(turn) * 3.65f, 1.2f, if (it % 2 == 0) ink else soft) }
        }
        GameId.SUDOKU -> {
            drawRoundRect(ink, Offset(.6f * u, .6f * u), Size(8.8f * u, 8.8f * u), CornerRadius(1.2f * u), Stroke(.6f * u))
            for (at in listOf(3.53f, 6.47f)) { line(at, 1f, at, 9f, soft, .4f); line(1f, at, 9f, at, soft, .4f) }
            dot(2.1f, 2.1f, .75f); dot(5f, 5f, .75f); dot(7.9f, 7.9f, .75f); dot(7.9f, 2.1f, .75f, soft); dot(2.1f, 7.9f, .75f, soft)
        }
        GameId.LOOP -> {
            drawCircle(soft, 3.9f * u, Offset(5f * u, 5f * u), style = Stroke(.55f * u))
            val at = List(8) { val turn = it * PI.toFloat() / 4 + .39f; (5f + cos(turn) * 3.9f) to (5f + sin(turn) * 3.9f) }
            listOf(0, 3, 6, 1).zipWithNext { a, b -> line(at[a].first, at[a].second, at[b].first, at[b].second, ink, .6f) }
            at.forEachIndexed { index, (x, y) -> dot(x, y, .85f, if (index in listOf(0, 3, 6, 1)) ink else Color.White.copy(alpha = .75f)) }
        }
        GameId.TILES -> for (row in 0..1) for (column in 0..1) {
            val x = .4f + column * 4.8f
            val y = .4f + row * 4.8f
            box(x, y, 4.4f, 4.4f, if (row == column) ink else soft, 1f)
            val inner = if (row == column) Color.Black.copy(alpha = .28f) else ink
            if (row == 0) dot(x + 2.2f, y + 2.2f, 1.2f, inner) else box(x + 1.1f, y + 1.1f, 2.2f, 2.2f, inner, .3f)
        }
        GameId.DOTS -> {
            val pip = Color.Black.copy(alpha = .5f)
            box(.3f, 1f, 9.4f, 3.7f, ink, .9f); box(.3f, 5.3f, 9.4f, 3.7f, ink.copy(alpha = .7f), .9f)
            for (y in listOf(1f, 5.3f)) line(5f, y + .7f, 5f, y + 3f, pip.copy(alpha = .3f), .25f)
            dot(1.7f, 2f, .42f, pip); dot(3.5f, 3.7f, .42f, pip); dot(2.6f, 2.85f, .42f, pip); dot(7.35f, 2.85f, .5f, pip)
            for (x in listOf(1.6f, 3.6f)) for (y in listOf(6.3f, 8f)) dot(x, y, .42f, pip)
            dot(6.5f, 6.3f, .42f, pip); dot(8.3f, 8f, .42f, pip)
        }
    }
}
