// Draws the breathing orb and the quiet timer scenes. Everything is green and made on the phone.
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.OliveDepth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

private val OrbLight = Color(0xFF467A3B)
private val Lime = Color(0xFFDCEBA8)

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
 * Layered glass orb. It grows with the breath and stays readable behind white text.
 *
 * @param scale Current size from 0 to 1, read while drawing so the page does not recompose.
 * @param drift Seconds of slow movement for the soft halo.
 * @param content Text drawn in the middle.
 */
@Composable
internal fun ZenOrb(
    scale: () -> Float,
    drift: FloatState,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = LocalOliveDark.current
    Box(modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            if (size.minDimension <= 0f) return@Canvas
            val full = size.minDimension / 2f
            val radius = full * .8f * scale()
            val sway = sin(drift.floatValue * .8f) * full * .015f
            val glow = if (dark) OliveDepth.mint else OliveDepth.petrol
            // Wide halo, then two drifting veils, so the orb looks as if it sits in light.
            drawCircle(
                Brush.radialGradient(listOf(glow.copy(alpha = .30f), Color.Transparent), center, full),
                full,
            )
            drawCircle(OliveDepth.mint.copy(alpha = if (dark) .14f else .30f), radius * 1.2f, center + Offset(sway, -sway))
            drawCircle(OliveDepth.teal.copy(alpha = if (dark) .22f else .16f), radius * 1.1f, center + Offset(-sway, sway))
            drawCircle(OliveDepth.mint.copy(alpha = .45f), radius * 1.2f, center, style = Stroke(1.dp.toPx()))
            drawCircle(
                Brush.radialGradient(
                    listOf(OrbLight, OliveDepth.petrol, OliveDepth.pine),
                    center + Offset(-radius * .3f, -radius * .35f),
                    radius * 1.6f,
                ),
                radius,
            )
            // Light pooled at the bottom edge and a bright sheen near the top make it read as glass.
            drawCircle(
                Brush.radialGradient(
                    listOf(OliveDepth.mint.copy(alpha = .38f), Color.Transparent),
                    center + Offset(0f, radius * .95f),
                    radius * .6f,
                ),
                radius,
            )
            rotate(-24f, center) {
                drawOval(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = .5f), Color.White.copy(alpha = .02f)),
                        center.y - radius * .88f, center.y - radius * .5f,
                    ),
                    Offset(center.x - radius * .44f, center.y - radius * .88f),
                    Size(radius * .88f, radius * .38f),
                )
            }
            drawCircle(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = .75f), OliveDepth.mint.copy(alpha = .35f)),
                    center.y - radius, center.y + radius,
                ),
                radius, style = Stroke(1.6.dp.toPx()),
            )
        }
        content()
    }
}

/** Draws one quiet scene. It looks finished at rest, so nothing is lost when motion is off. */
@Composable
internal fun ZenScenePicture(scene: ZenScene, drift: FloatState, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (size.minDimension <= 0f) return@Canvas
        val time = drift.floatValue
        when (scene) {
            ZenScene.RIPPLES -> drawRipples(time)
            ZenScene.DUSK -> drawDusk(time)
            ZenScene.LEAVES -> drawLeaves(time)
        }
    }
}

/** Slow rings spreading over dark green water. */
private fun DrawScope.drawRipples(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF2B5A45), OliveDepth.petrol, OliveDepth.pine)))
    val centers = listOf(Offset(.5f, .55f) to 0f, Offset(.16f, .24f) to .35f, Offset(.86f, .8f) to .7f)
    centers.forEachIndexed { source, (place, offset) ->
        val reach = size.maxDimension * if (source == 0) .62f else .34f
        repeat(4) { ring ->
            val progress = fraction(time / 14f + ring / 4f + offset)
            val width = reach * (.08f + progress * .92f) * 2f
            val height = width * .42f
            drawOval(
                OliveDepth.mint.copy(alpha = (1f - progress) * if (source == 0) .55f else .32f),
                Offset(size.width * place.x - width / 2f, size.height * place.y - height / 2f),
                Size(width, height),
                style = Stroke((2.4f - progress * 1.4f).dp.toPx()),
            )
        }
    }
}

/** Low pale sun behind layered hills, with a few faint stars. */
private fun DrawScope.drawDusk(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF12271A), Color(0xFF2A5139), Color(0xFF4A7440))))
    repeat(14) { star ->
        val x = fraction(star * .381f + .07f) * size.width
        val y = fraction(star * .617f + .11f) * size.height * .42f
        val twinkle = .35f + .25f * sin(time * .7f + star)
        drawCircle(Lime.copy(alpha = twinkle), (1f + star % 3 * .5f).dp.toPx(), Offset(x, y))
    }
    val sun = Offset(size.width * .72f, size.height * (.46f + .015f * sin(time * .12f)))
    val radius = size.minDimension * .13f
    drawCircle(Brush.radialGradient(listOf(Lime.copy(alpha = .4f), Color.Transparent), sun, radius * 3f), radius * 3f, sun)
    drawCircle(Lime.copy(alpha = .85f), radius, sun)
    val hills = listOf(Color(0xFF3B6647) to .58f, Color(0xFF284B31) to .7f, Color(0xFF162C1A) to .83f)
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
}

/** Leaves drifting down through soft light. */
private fun DrawScope.drawLeaves(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF3F6B34), Color(0xFF284A2A), OliveDepth.pine)))
    drawCircle(
        Brush.radialGradient(
            listOf(Lime.copy(alpha = .28f), Color.Transparent),
            Offset(size.width * .2f, 0f), size.maxDimension * .7f,
        ),
        size.maxDimension * .7f, Offset(size.width * .2f, 0f),
    )
    val colors = listOf(OliveDepth.mint, Color(0xFF7FAE5C), Color(0xFFB9CF7A), Color(0xFF5E9470))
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
                OliveDepth.pine.copy(alpha = depth * .6f),
                Offset(place.x - length * .42f, place.y), Offset(place.x + length * .42f, place.y), 1.dp.toPx(),
            )
        }
    }
}

/** Keeps the part after the decimal point, so a value loops between 0 and 1. */
private fun fraction(value: Float): Float = value - floor(value)
