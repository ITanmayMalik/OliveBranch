// Water effects for the Zen cover: layered ripples, soft light and rings that follow a touch.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/** Seconds a touch ripple stays on the water. */
private const val TOUCH_SECONDS = 2.8f
private const val MAX_TOUCHES = 14

/** One place the water was touched and when, in drift seconds. */
private data class ZenTouch(val at: Offset, val born: Float)

/** Recent touches on one piece of water. They live in memory only. */
internal class ZenRipples {
    private val touches = mutableStateListOf<ZenTouch>()

    /** Counts every touch, so the water can move for a moment on a still page. */
    var taps by mutableIntStateOf(0)
        private set

    fun add(at: Offset, now: Float) {
        taps++
        touches.removeAll { now - it.born > TOUCH_SECONDS }
        if (touches.size >= MAX_TOUCHES) touches.removeAt(0)
        touches.add(ZenTouch(at, now))
    }

    /** Draws each touch as three rings that spread, thin out and fade. */
    fun DrawScope.drawTouches(now: Float) {
        touches.forEach { touch ->
            val age = now - touch.born
            repeat(3) { ring ->
                val progress = (age - ring * .28f) / (TOUCH_SECONDS - ring * .28f)
                if (progress > 0f && progress < 1f) {
                    val eased = 1f - (1f - progress) * (1f - progress)
                    softRing(touch.at, 8.dp.toPx() + eased * 150.dp.toPx(), (1f - progress) * (.75f - ring * .2f), 1f)
                }
            }
        }
    }
}

/** True for a short while after a touch, so still water only moves while its ripples last. */
@Composable
internal fun rememberZenRippling(ripples: ZenRipples): Boolean {
    var rippling by remember(ripples) { mutableStateOf(false) }
    LaunchedEffect(ripples, ripples.taps) {
        if (ripples.taps == 0) return@LaunchedEffect
        rippling = true
        delay((TOUCH_SECONDS * 1000).toLong())
        rippling = false
    }
    return rippling
}

/**
 * Drops ripples where the water is touched or stroked. Touches are only watched, never taken,
 * so buttons and scrolling above the water keep working.
 */
internal fun Modifier.zenTouchRipples(ripples: ZenRipples, drift: FloatState, moving: Boolean): Modifier =
    if (!moving) this else pointerInput(ripples) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            ripples.add(down.position, drift.floatValue)
            var last = down.position
            do {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull() ?: break
                if ((change.position - last).getDistance() > 40.dp.toPx()) {
                    last = change.position
                    ripples.add(last, drift.floatValue)
                }
            } while (change.pressed)
        }
    }

/** The rings left by touches, drawn over a scene. */
@Composable
internal fun ZenTouchLayer(ripples: ZenRipples, drift: FloatState, modifier: Modifier = Modifier) {
    Canvas(modifier) { with(ripples) { drawTouches(drift.floatValue) } }
}

/** A ring with a wide faint glow under a thin bright edge, flattened by [squash] to lie on water. */
internal fun DrawScope.softRing(center: Offset, radius: Float, alpha: Float, squash: Float, color: Color = ZenColor.lilac) {
    if (radius <= 0f || alpha <= 0f) return
    val topLeft = Offset(center.x - radius, center.y - radius * squash)
    val size = Size(radius * 2f, radius * 2f * squash)
    drawOval(color.copy(alpha = (alpha * .28f).coerceAtMost(1f)), topLeft, size, style = Stroke(7.dp.toPx()))
    drawOval(color.copy(alpha = alpha.coerceAtMost(1f)), topLeft, size, style = Stroke(1.4f.dp.toPx()))
}

/** Slow patches of light under the surface. */
internal fun DrawScope.drawCaustics(time: Float, color: Color = ZenColor.lilac) {
    repeat(6) { light ->
        val center = Offset(
            size.width * (fraction(light * .618f + .13f) + .08f * sin(time * .11f + light * 1.9f)),
            size.height * (fraction(light * .371f + .21f) + .05f * sin(time * .09f + light)),
        )
        val radius = size.maxDimension * (.14f + .05f * (light % 3) + .02f * sin(time * .2f + light))
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .13f), Color.Transparent), center, radius), radius, center)
    }
}

/** Faint wavy lines that move at different speeds, so the water has depth. */
internal fun DrawScope.drawSwell(time: Float, from: Float = 0f) {
    repeat(9) { line ->
        val depth = line / 8f
        val y = size.height * (from + (1f - from) * (.06f + depth * .9f))
        val amplitude = (2f + depth * 5f).dp.toPx()
        val path = Path()
        for (step in 0..32) {
            val x = step / 32f
            val wave = sin(x * (3f + depth * 2f) * PI.toFloat() + time * (.25f + depth * .35f) + line * 1.7f)
            val point = Offset(x * size.width, y + wave * amplitude)
            if (step == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        drawPath(path, Color.White.copy(alpha = .035f + depth * .045f), style = Stroke((1f + depth).dp.toPx()))
    }
}

/** Rings spreading from a few quiet places, each on its own slow beat. */
internal fun DrawScope.drawSpreadingRings(time: Float, sources: List<Pair<Offset, Float>>, squash: Float = .42f) {
    sources.forEachIndexed { source, (place, offset) ->
        val reach = size.maxDimension * if (source == 0) .6f else .3f
        val center = Offset(size.width * place.x, size.height * place.y)
        repeat(5) { ring ->
            val progress = fraction(time / 16f + ring / 5f + offset)
            // Each ring eases out as it travels and fades in, so none appears out of nowhere.
            val eased = 1f - (1f - progress) * (1f - progress)
            val alpha = (1f - progress) * (progress * 8f).coerceAtMost(1f) * if (source == 0) .5f else .32f
            softRing(center, reach * (.06f + eased * .94f), alpha, squash)
        }
    }
}

/** Keeps the part after the decimal point, so a value loops between 0 and 1. */
internal fun fraction(value: Float): Float = value - floor(value)
