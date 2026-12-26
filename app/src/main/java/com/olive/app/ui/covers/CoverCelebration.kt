// The win effects shared by the game covers: confetti, stars that land one by one and numbers that count up.
package com.olive.app.ui.covers

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.rememberOliveMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val CONFETTI_SECONDS = 2.6f

private class Scrap(random: Random, count: Int) {
    val fromLeft = random.nextBoolean()
    val angle = (if (fromLeft) -72f else -108f) + random.nextInt(-22, 23)
    val speed = .75f + random.nextFloat() * .75f
    val spin = random.nextInt(-420, 420).toFloat()
    val flutter = 5f + random.nextFloat() * 7f
    val wide = .6f + random.nextFloat() * .7f
    val round = random.nextInt(3) == 0
    val color = random.nextInt(count)
    val late = random.nextFloat() * .16f
}

/** Throws paper from both lower corners once. It draws nothing when animations are turned off, and never takes a tap. */
@Composable
internal fun CoverConfetti(colors: List<Color>, modifier: Modifier = Modifier) {
    if (!rememberOliveMotion()) return
    val scraps = remember { Random(11).let { random -> List(84) { Scrap(random, colors.size) } } }
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) { time.animateTo(1f, tween((CONFETTI_SECONDS * 1000).toInt(), easing = LinearEasing)) }
    Canvas(modifier.clearAndSetSemantics { }) {
        if (time.value >= 1f) return@Canvas
        val piece = 9.dp.toPx()
        scraps.forEach { scrap ->
            val t = time.value * CONFETTI_SECONDS - scrap.late
            if (t <= 0f) return@forEach
            val radians = scrap.angle * PI.toFloat() / 180f
            // The air slows a scrap, so it shoots up and then floats down.
            val travel = (1f - 1f / (1f + 2.4f * t)) * size.height * scrap.speed * .95f
            val x = (if (scrap.fromLeft) 0f else size.width) + cos(radians) * travel + sin(t * scrap.flutter) * piece * .8f
            val y = size.height * .86f + sin(radians) * travel + size.height * .17f * t * t
            val fade = ((CONFETTI_SECONDS - scrap.late - t) / .6f).coerceIn(0f, 1f)
            withTransform({
                translate(x, y)
                rotate(scrap.spin * t, Offset.Zero)
                scale(1f, abs(cos(t * scrap.flutter)).coerceAtLeast(.15f), Offset.Zero)
            }) {
                val paint = colors[scrap.color].copy(alpha = fade)
                if (scrap.round) drawCircle(paint, piece * .45f, Offset.Zero)
                else drawRoundRect(paint, Offset(-piece * scrap.wide / 2, -piece / 2), Size(piece * scrap.wide, piece), CornerRadius(piece * .2f))
            }
        }
    }
}

/**
 * Three stars, the middle one larger. Earned stars land one after another with a ring and sparks.
 *
 * @param celebrate Whether to play the landing. Without it the stars are simply there.
 * @param onStar Runs as each star lands, for a small vibration.
 */
@Composable
internal fun CoverStarsReveal(
    count: Int,
    lit: Color,
    unlit: Color,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    celebrate: Boolean = true,
    onStar: () -> Unit = {},
) {
    val play = rememberOliveMotion() && celebrate
    val land = remember { List(3) { Animatable(if (play) 0f else 1f) } }
    val burst = remember { List(3) { Animatable(if (play) 0f else 1f) } }
    val landed by rememberUpdatedState(onStar)
    LaunchedEffect(Unit) {
        if (!play) return@LaunchedEffect
        delay(320)
        repeat(count.coerceIn(0, 3)) { index ->
            launch { land[index].animateTo(1f, spring(dampingRatio = .42f, stiffness = 330f)) }
            delay(110)
            landed()
            launch { burst[index].animateTo(1f, tween(560, easing = LinearOutSlowInEasing)) }
            delay(210)
        }
    }
    Row(modifier.clearAndSetSemantics { }, Arrangement.spacedBy(size * .12f), Alignment.Bottom) {
        repeat(3) { index ->
            val middle = index == 1
            Canvas(Modifier.size(if (middle) size * 1.28f else size).offset(y = if (middle) 0.dp else size * .06f)) {
                val centre = Offset(this.size.width / 2, this.size.height / 2)
                val radius = this.size.minDimension * .46f
                val lean = if (middle) 0f else if (index == 0) -9f else 9f
                withTransform({ rotate(lean, centre) }) { drawCoverStar(centre, radius, unlit) }
                if (index < count) {
                    val rise = land[index].value
                    if (rise > .01f) withTransform({
                        rotate(lean + (1f - rise) * -70f, centre)
                        scale(rise, rise, centre)
                    }) { drawCoverStar(centre, radius, lit) }
                    val ring = burst[index].value
                    if (ring > 0f && ring < 1f) {
                        drawCircle(lit.copy(alpha = (1f - ring) * .7f), radius * (.8f + ring * .75f), centre, style = Stroke(radius * .16f * (1f - ring)))
                        repeat(8) { spark ->
                            val turn = spark * PI.toFloat() / 4 + .39f
                            val from = radius * (1f + ring * .45f)
                            val to = from + radius * .34f * (1f - ring)
                            val way = Offset(cos(turn), sin(turn))
                            drawLine(lit, centre + way * from, centre + way * to, radius * .1f, StrokeCap.Round, alpha = 1f - ring)
                        }
                    }
                }
            }
        }
    }
}

/** A plump five-pointed star. */
internal fun DrawScope.drawCoverStar(centre: Offset, radius: Float, color: Color) {
    val path = Path()
    repeat(10) { point ->
        val reach = radius * if (point % 2 == 0) .86f else .44f
        val turn = -PI.toFloat() / 2 + point * PI.toFloat() / 5
        val at = Offset(centre.x + cos(turn) * reach, centre.y + sin(turn) * reach)
        if (point == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
    }
    path.close()
    drawPath(path, color)
    drawPath(path, color, style = Stroke(radius * .28f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Counts up to [value] when it first appears, or shows it at once when [play] is off or animations are. */
@Composable
internal fun rememberCountUp(value: Int, play: Boolean = true, millis: Int = 700): Int {
    val moves = rememberOliveMotion() && play
    var target by remember { mutableIntStateOf(if (moves) 0 else value) }
    LaunchedEffect(value) { target = value }
    val shown by animateIntAsState(target, if (moves) tween(millis, easing = LinearOutSlowInEasing) else snap(), label = "count up")
    return shown
}
