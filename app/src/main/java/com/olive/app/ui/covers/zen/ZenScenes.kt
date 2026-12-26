// Draws the breathing lotus and the quiet scenes. Everything is made on the phone.
package com.olive.app.ui.covers.zen

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.SMALL_BREATH_CIRCLE
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Counts seconds for slow background movement and holds still while [moving] is false.
 *
 * @param moving Whether the picture may move. Pass false when motion is off or the page is hidden.
 */
@Composable
internal fun rememberZenDrift(moving: Boolean): FloatState {
    val drift = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(moving) {
        if (!moving) return@LaunchedEffect
        var last = withInfiniteAnimationFrameMillis { it }
        while (true) {
            withInfiniteAnimationFrameMillis { now ->
                drift.floatValue += (now - last) / 1000f
                last = now
            }
        }
    }
    return drift
}

/**
 * Lotus seen from above. Its petals open as the breath goes in and fold as it goes out.
 *
 * @param scale Current size from 0 to 1, read while drawing so the page does not recompose.
 * @param drift Seconds of slow movement, which turns the flower a little.
 * @param resting Whether nothing is being counted, which shows the golden heart of the flower.
 * @param content Text drawn in the middle while it is not resting.
 */
@Composable
internal fun ZenLotus(
    scale: () -> Float,
    drift: FloatState,
    resting: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = LocalOliveDark.current
    Box(modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            if (size.minDimension <= 0f) return@Canvas
            val full = size.minDimension / 2f
            val open = ((scale() - SMALL_BREATH_CIRCLE) / (1f - SMALL_BREATH_CIRCLE)).coerceIn(0f, 1f)
            val glow = if (dark) ZenColor.lilac else ZenColor.violet
            drawCircle(
                Brush.radialGradient(listOf(glow.copy(alpha = .16f + .16f * open), Color.Transparent), center, full),
                full,
            )
            // Rings ride the breath: they travel out as the flower opens and draw back as it folds.
            repeat(3) { ring ->
                val travel = fraction(ring / 3f + open * .6f + drift.floatValue * .03f)
                softRing(center, full * (.58f + travel * .4f), sin(travel * PI.toFloat()) * .32f, 1f, glow)
            }
            rotate(drift.floatValue * 1.5f, center) {
                val outer = full * (.58f + .36f * open)
                repeat(8) { drawPetal(center, outer, full * (.15f + .07f * open), it * 45f, ZenColor.grape, ZenColor.violet, dark) }
                val inner = full * (.50f + .24f * open)
                repeat(8) { drawPetal(center, inner, full * (.13f + .06f * open), it * 45f + 22.5f, Color(0xFF7F80DA), ZenColor.lilac, dark) }
            }
            if (resting) {
                drawCircle(ZenColor.marigold, full * .17f)
                repeat(8) { seed ->
                    rotate(seed * 45f, center) {
                        drawCircle(ZenColor.coral, full * .018f, center - Offset(0f, full * .1f))
                    }
                }
            } else {
                drawCircle(ZenColor.plum, full * .32f)
                drawCircle(ZenColor.marigold, full * .32f, style = Stroke(2.dp.toPx()))
            }
        }
        content()
    }
}

/** One pointed petal that starts at [base] and points away at [angle] degrees. */
private fun DrawScope.drawPetal(
    base: Offset, length: Float, width: Float, angle: Float, root: Color, tip: Color, edge: Boolean,
) = rotate(angle, base) {
    val path = petalPath(base, length, width)
    drawPath(path, Brush.verticalGradient(listOf(tip, root), base.y - length, base.y - length * .2f))
    drawPath(path, Color.White.copy(alpha = if (edge) .30f else .55f), style = Stroke(1.dp.toPx()))
}

private fun petalPath(base: Offset, length: Float, width: Float) = Path().apply {
    moveTo(base.x, base.y)
    cubicTo(base.x - width * 1.3f, base.y - length * .4f, base.x - width, base.y - length * .75f, base.x, base.y - length)
    cubicTo(base.x + width, base.y - length * .75f, base.x + width * 1.3f, base.y - length * .4f, base.x, base.y)
    close()
}

/** The small side-on lotus of the app icon. */
@Composable
internal fun ZenMark(modifier: Modifier = Modifier) {
    val dark = LocalOliveDark.current
    Canvas(modifier.aspectRatio(1.35f)) {
        val base = Offset(size.width / 2f, size.height * .96f)
        val length = size.height * .92f
        val shades = if (dark) listOf(Color(0xFF7F80DA), Color(0xFFA3A6F2), ZenColor.petal)
        else listOf(ZenColor.violet, Color(0xFF7F80DA), Color(0xFFB4B8F8))
        listOf(-66f to 0, 66f to 0, -34f to 1, 34f to 1, 0f to 2).forEach { (angle, shade) ->
            rotate(angle, base) { drawPath(petalPath(base, length * (.8f + shade * .1f), size.height * .22f), shades[shade]) }
        }
    }
}

/** Draws one quiet scene. It looks finished at rest, so nothing is lost when motion is off. */
@Composable
internal fun ZenScenePicture(scene: ZenScene, drift: FloatState, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (size.minDimension <= 0f) return@Canvas
        clipRect { drawFittedScene(scene, drift.floatValue) }
    }
}

/** Scenes are drawn for a large page, so a small picture shows the whole scene shrunk. */
internal fun DrawScope.drawFittedScene(scene: ZenScene, time: Float) {
    val real = size
    val fit = (size.minDimension / 200.dp.toPx()).coerceAtMost(1f)
    scale(fit, Offset.Zero) {
        drawContext.size = Size(real.width / fit, real.height / fit)
        drawZenScene(scene, time)
        drawContext.size = real
    }
}

/** Draws [scene] as it looks after [time] seconds. */
internal fun DrawScope.drawZenScene(scene: ZenScene, time: Float) = when (scene) {
    ZenScene.RIPPLES -> drawRipples(time)
    ZenScene.DUSK -> drawDusk(time)
    ZenScene.LEAVES -> drawLeaves(time)
    ZenScene.RAIN -> drawRain(time)
    ZenScene.SUNRISE -> drawSunrise(time)
    ZenScene.SHORE -> drawShore(time)
    ZenScene.PEAKS -> drawPeaks(time)
    ZenScene.BAMBOO -> drawBamboo(time)
}

/** Layered blue water: light below the surface, a slow swell and spreading rings. */
private fun DrawScope.drawRipples(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF3A7C9C), Color(0xFF2A5488), Color(0xFF1A2A5C))))
    drawCaustics(time)
    drawSwell(time)
    drawSpreadingRings(time, listOf(Offset(.5f, .55f) to 0f, Offset(.16f, .24f) to .35f, Offset(.86f, .8f) to .7f))
}

/** Soft rain on a still pond. Each drop leaves its own small rings. */
private fun DrawScope.drawRain(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF45658C), Color(0xFF2E4774), Color(0xFF1A2650))))
    drawCaustics(time, Color(0xFF7FA6FF))
    repeat(18) { drop ->
        val beat = time / (3.2f + drop % 4 * .7f) + drop * .379f
        val progress = fraction(beat)
        // A drop lands somewhere new every time round.
        val turn = floor(beat)
        val place = Offset(
            size.width * fraction(drop * .618f + turn * .331f),
            size.height * (.12f + .86f * fraction(drop * .417f + turn * .273f)),
        )
        if (progress < .18f) {
            val fall = progress / .18f
            val top = place - Offset(0f, (1f - fall) * 90.dp.toPx())
            drawLine(ZenColor.petal.copy(alpha = .15f + .4f * fall), top - Offset(0f, 14.dp.toPx()), top, 1.4f.dp.toPx())
        } else {
            val spread = (progress - .18f) / .82f
            softRing(place, (4f + spread * 46f).dp.toPx(), (1f - spread) * .55f, .4f)
            if (spread > .25f) softRing(place, (4f + (spread - .25f) * 46f).dp.toPx(), (1f - spread) * .3f, .4f)
        }
    }
}

/** Golden moon over layered hills, with a few faint stars and its light on the water. */
private fun DrawScope.drawDusk(time: Float) {
    drawRect(Brush.verticalGradient(listOf(ZenColor.night, Color(0xFF2B2D66), Color(0xFF6D4C86), Color(0xFFB57263))))
    repeat(14) { star ->
        val x = fraction(star * .381f + .07f) * size.width
        val y = fraction(star * .617f + .11f) * size.height * .42f
        val twinkle = .35f + .25f * sin(time * .7f + star)
        drawCircle(ZenColor.petal.copy(alpha = twinkle), (1f + star % 3 * .5f).dp.toPx(), Offset(x, y))
    }
    val moon = Offset(size.width * .3f, size.height * (.15f + .01f * sin(time * .12f)))
    val radius = size.minDimension * .11f
    drawCircle(Brush.radialGradient(listOf(ZenColor.marigold.copy(alpha = .45f), Color.Transparent), moon, radius * 3f), radius * 3f, moon)
    drawCircle(ZenColor.marigold, radius, moon)
    val hills = listOf(Color(0xFF59447F) to .58f, Color(0xFF3A3468) to .7f, Color(0xFF23244F) to .83f)
    hills.forEachIndexed { layer, (color, level) ->
        val path = Path().apply {
            moveTo(0f, size.height)
            for (step in 0..24) {
                val x = step / 24f
                val wave = sin(x * (2.2f + layer) * PI.toFloat() + layer * 1.7f + time * .02f * (layer + 1))
                lineTo(x * size.width, size.height * (level - wave * .05f))
            }
            lineTo(size.width, size.height)
            close()
        }
        drawPath(path, color)
    }
    // A strip of water in front catches the light.
    val shore = size.height * .84f
    drawRect(
        Brush.verticalGradient(listOf(Color(0xFF34315F), ZenColor.night), shore, size.height),
        Offset(0f, shore), Size(size.width, size.height - shore),
    )
    repeat(7) { line ->
        val y = shore + (size.height - shore) * (line + .5f) / 7f
        val half = size.width * (.03f + line * .016f) * (1f + .25f * sin(time * .9f + line * 1.4f))
        drawLine(ZenColor.marigold.copy(alpha = .5f - line * .045f), Offset(moon.x - half, y), Offset(moon.x + half, y), 1.6f.dp.toPx())
    }
    drawSwell(time, .84f)
}

/** Warm leaves drifting down over still water. */
private fun DrawScope.drawLeaves(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFFA25C50), Color(0xFF774461), Color(0xFF33264F))))
    drawCircle(
        Brush.radialGradient(
            listOf(ZenColor.marigold.copy(alpha = .30f), Color.Transparent),
            Offset(size.width * .2f, 0f), size.maxDimension * .7f,
        ),
        size.maxDimension * .7f, Offset(size.width * .2f, 0f),
    )
    drawSwell(time)
    drawSpreadingRings(time, listOf(Offset(.3f, .72f) to .2f, Offset(.74f, .4f) to .6f))
    val colors = listOf(ZenColor.coral, ZenColor.marigold, ZenColor.rose, Color(0xFFD96B4A))
    repeat(16) { leaf ->
        val fall = fraction(leaf * .379f + time / (26f + leaf % 5 * 4f))
        val sway = sin(time * .5f + leaf * 1.3f)
        val length = (16f + leaf % 4 * 6f).dp.toPx()
        val place = Offset(
            size.width * (fraction(leaf * .618f + .05f) + sway * .03f),
            -length + (size.height + length * 2f) * fall,
        )
        rotate(leaf * 47f + sway * 24f, place) {
            val path = Path().apply {
                moveTo(place.x - length / 2f, place.y)
                quadraticTo(place.x, place.y - length * .42f, place.x + length / 2f, place.y)
                quadraticTo(place.x, place.y + length * .42f, place.x - length / 2f, place.y)
                close()
            }
            val depth = .45f + .4f * ((1f + cos(leaf * 2.1f)) / 2f)
            drawPath(path, colors[leaf % colors.size].copy(alpha = depth))
            drawLine(
                ZenColor.plum.copy(alpha = depth * .6f),
                Offset(place.x - length * .42f, place.y), Offset(place.x + length * .42f, place.y), 1.dp.toPx(),
            )
        }
    }
}
