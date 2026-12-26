// More drawn scenes of the Zen cover, and the small picture that stands for each practice.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Still picture for one practice. Sessions show their scene, and everything else has its own small drawing. */
@Composable
internal fun ZenPracticeArt(practice: ZenPractice, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (size.minDimension <= 0f) return@Canvas
        clipRect {
            when (practice) {
                is ZenPractice.Breathe -> drawBreath(practice.pattern)
                is ZenPractice.Timer -> drawEnso(practice.minutes)
                is ZenPractice.Guide -> drawFittedScene(practice.kind.scene, 8f)
                ZenPractice.Grounding -> drawPebbles()
                ZenPractice.WindDown -> drawCrescent()
            }
        }
    }
}

/** One soft disc for every part of the breath, sharing a centre like a slow exhale. */
private fun DrawScope.drawBreath(pattern: ZenPattern) {
    val (top, low) = when (pattern) {
        ZenPattern.UNWIND -> Color(0xFF3F86A0) to Color(0xFF1C4666)
        ZenPattern.BOX -> Color(0xFF5367B4) to Color(0xFF272F6C)
        ZenPattern.DEEP -> Color(0xFF66589F) to Color(0xFF29234F)
        ZenPattern.EVEN -> Color(0xFF3C8A86) to Color(0xFF194A55)
    }
    drawRect(Brush.verticalGradient(listOf(top, low)))
    val steps = pattern.breath.steps.size
    val full = size.minDimension * .44f
    repeat(steps) { index ->
        val radius = full * (1f - index / (steps + .6f))
        drawCircle(Color.White.copy(alpha = .13f + index * .05f), radius)
        drawCircle(Color.White.copy(alpha = .35f), radius, style = Stroke(1.dp.toPx()))
    }
    drawCircle(ZenColor.marigold, full * .13f)
}

/** An ink circle drawn in one stroke. Longer timers close more of it. */
private fun DrawScope.drawEnso(minutes: Int) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFFB0705A), Color(0xFF6E3B4C))))
    val radius = size.minDimension * .31f
    val corner = Offset(center.x - radius, center.y - radius)
    val box = Size(radius * 2f, radius * 2f)
    val sweep = 130f + 200f * (minutes / 15f).coerceAtMost(1f)
    // The brush is wet at the start and thins out toward the end.
    repeat(10) { part ->
        val width = size.minDimension * (.085f - part * .0055f)
        drawArc(
            ZenColor.petal, -70f + sweep * part / 10f, sweep / 10f + 1f, false, corner, box,
            style = Stroke(width, cap = StrokeCap.Round),
        )
    }
}

/** Three balanced stones on raked sand. */
private fun DrawScope.drawPebbles() {
    drawRect(Brush.verticalGradient(listOf(Color(0xFFA77A83), Color(0xFF6B4A62))))
    val foot = Offset(center.x, size.height * .8f)
    repeat(5) { ring ->
        softRing(foot, size.minDimension * (.32f + ring * .13f), .30f - ring * .04f, .24f, ZenColor.petal)
    }
    var y = foot.y
    listOf(
        Triple(.25f, .10f, Color(0xFF3E3A5C)), Triple(.18f, .085f, Color(0xFF6E6A8F)), Triple(.11f, .07f, Color(0xFFD9CBD8)),
    ).forEachIndexed { index, (wide, tall, color) ->
        val halfWidth = size.minDimension * wide
        val halfHeight = size.minDimension * tall
        val x = center.x + size.minDimension * .02f * (index - 1)
        val corner = Offset(x - halfWidth, y - halfHeight * 2f)
        val whole = Size(halfWidth * 2f, halfHeight * 2f)
        drawOval(color, corner, whole)
        drawOval(
            Brush.verticalGradient(listOf(Color.White.copy(alpha = .26f), Color.Transparent), corner.y, corner.y + halfHeight),
            corner, whole,
        )
        y -= halfHeight * 1.86f
    }
}

/** A crescent moon with a few stars and one low cloud. */
private fun DrawScope.drawCrescent() {
    drawRect(Brush.verticalGradient(listOf(ZenColor.night, Color(0xFF2B2D66), Color(0xFF5A4A86))))
    val radius = size.minDimension * .22f
    val moon = Offset(size.width * .52f, size.height * .42f)
    drawCircle(Brush.radialGradient(listOf(ZenColor.marigold.copy(alpha = .3f), Color.Transparent), moon, radius * 2.4f), radius * 2.4f, moon)
    val crescent = Path().apply {
        moveTo(moon.x + radius * .28f, moon.y - radius)
        cubicTo(moon.x - radius * 1.5f, moon.y - radius * .9f, moon.x - radius * 1.5f, moon.y + radius * .9f, moon.x + radius * .28f, moon.y + radius)
        cubicTo(moon.x - radius * .55f, moon.y + radius * .5f, moon.x - radius * .55f, moon.y - radius * .5f, moon.x + radius * .28f, moon.y - radius)
        close()
    }
    drawPath(crescent, ZenColor.marigold)
    listOf(.2f to .24f, .78f to .2f, .86f to .5f, .14f to .56f).forEachIndexed { index, (x, y) ->
        drawCircle(ZenColor.petal.copy(alpha = .8f), (1f + index % 2 * .8f).dp.toPx(), Offset(size.width * x, size.height * y))
    }
    drawMist(.78f, .16f, 3f, Color.White.copy(alpha = .22f))
}

/** Morning sun coming up through bands of mist. */
internal fun DrawScope.drawSunrise(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF324684), Color(0xFF74609A), Color(0xFFB9736F))))
    val sun = Offset(size.width * .64f, size.height * (.44f - .008f * sin(time * .15f)))
    val radius = size.minDimension * .15f
    drawCircle(Brush.radialGradient(listOf(ZenColor.marigold.copy(alpha = .5f), Color.Transparent), sun, radius * 4f), radius * 4f, sun)
    drawCircle(Brush.verticalGradient(listOf(Color(0xFFFBE0A8), ZenColor.coral), sun.y - radius, sun.y + radius), radius, sun)
    val ridges = listOf(Color(0xFF95678A) to .52f, Color(0xFF6D5386) to .63f, Color(0xFF453E72) to .75f, Color(0xFF272A57) to .88f)
    ridges.forEachIndexed { layer, (color, level) ->
        drawPath(ridgePath(level, .055f, layer * 2.1f, 1.6f + layer * .5f, soft = true), color)
        drawMist(level + .05f, .08f, time * (.5f + layer * .2f) + layer * 5f, Color(0xFFFFE3D2).copy(alpha = .18f))
    }
    // A few birds far away.
    repeat(4) { bird ->
        val at = Offset(
            size.width * fraction(.12f + bird * .075f + time * .004f),
            size.height * (.2f + bird % 2 * .035f + .006f * sin(time * .8f + bird)),
        )
        val wing = (5f + bird % 2 * 2f).dp.toPx()
        val path = Path().apply {
            moveTo(at.x - wing, at.y - wing * .35f)
            quadraticTo(at.x - wing * .4f, at.y - wing * .6f, at.x, at.y)
            quadraticTo(at.x + wing * .4f, at.y - wing * .6f, at.x + wing, at.y - wing * .35f)
        }
        drawPath(path, ZenColor.petal.copy(alpha = .7f), style = Stroke(1.5f.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** A beach from above. The foam slides up the sand and draws back, about as slowly as a calm breath. */
internal fun DrawScope.drawShore(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFFA8806E), Color(0xFF8F6A66)), size.height * .5f, size.height))
    val reach = .6f + .035f * sin(time * .55f)
    // Sand stays dark where the last wave reached.
    drawPath(waterPath(.655f, time * .1f), Color(0xFF6F5260).copy(alpha = .55f))
    val water = listOf(
        Triple(0f, Color(0xFFDCE8F4), .75f), Triple(-.018f, Color(0xFF6FA9B5), 1f),
        Triple(-.10f, Color(0xFF3E8198), 1f), Triple(-.24f, Color(0xFF295F85), 1f),
        Triple(-.40f, Color(0xFF1E456F), 1f),
    )
    water.forEachIndexed { layer, (offset, color, strength) ->
        drawPath(waterPath(reach + offset, time * (.22f - layer * .03f) + layer * 1.3f), color.copy(alpha = strength))
    }
    // Broken lines of foam ride in with the waves.
    repeat(3) { line ->
        val travel = fraction(time * .03f + line / 3f)
        val path = waterLine(.08f + travel * .46f, time * .2f + line * 2f)
        val strength = (.34f * sin(travel * PI.toFloat())).coerceIn(0f, 1f)
        drawPath(path, Color.White.copy(alpha = strength), style = Stroke((1.5f + travel * 2f).dp.toPx()))
    }
    repeat(9) { shell ->
        drawCircle(
            ZenColor.petal.copy(alpha = .35f), (1.2f + shell % 3 * .7f).dp.toPx(),
            Offset(size.width * fraction(shell * .618f + .1f), size.height * (.76f + .2f * fraction(shell * .381f))),
        )
    }
}

/** Blue mountains, one behind the other, with snow on the tallest and mist between them. */
internal fun DrawScope.drawPeaks(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF29477C), Color(0xFF4F7299), Color(0xFF8B93AE))))
    val far = ridgePath(.36f, .20f, .4f, 1.7f, soft = false)
    drawPath(far, Color(0xFF6B86A8))
    drawPath(far, Brush.verticalGradient(listOf(Color.White.copy(alpha = .75f), Color.Transparent), size.height * .16f, size.height * .36f))
    listOf(
        Triple(.52f, .15f, Color(0xFF486A93)), Triple(.68f, .13f, Color(0xFF314F7B)), Triple(.86f, .10f, Color(0xFF1D3159)),
    ).forEachIndexed { layer, (level, rise, color) ->
        drawMist(level - .05f, .10f, time * (.6f - layer * .12f) + layer * 4f, ZenColor.mist.copy(alpha = .28f))
        drawPath(ridgePath(level, rise, 1.9f + layer * 2.3f, 2.1f + layer * .6f, soft = false), color)
    }
}

/** A bamboo grove in haze. The nearest stalks and their leaves move a little in the wind. */
internal fun DrawScope.drawBamboo(time: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF4D8E94), Color(0xFF2C666F), Color(0xFF143843))))
    val light = Offset(size.width * .62f, size.height * .1f)
    val glow = size.maxDimension * .6f
    drawCircle(Brush.radialGradient(listOf(Color(0xFFE6F3E6).copy(alpha = .4f), Color.Transparent), light, glow), glow, light)
    val depths = listOf(
        Triple(9, 5f, Color(0xFF6DA7A6).copy(alpha = .45f)), Triple(6, 9f, Color(0xFF3E7F80)), Triple(4, 15f, Color(0xFF1B4D55)),
    )
    depths.forEachIndexed { depth, (count, width, color) ->
        repeat(count) { stalk ->
            val x = size.width * fraction(stalk * .618f + depth * .27f + .08f)
            val lean = (sin(time * .35f + stalk * 1.7f + depth) * .8f + (stalk % 3 - 1)) * (.6f + depth * .3f)
            rotate(lean, Offset(x, size.height)) { drawStalk(x, width.dp.toPx(), stalk, color, depth, time) }
        }
        drawMist(.72f + depth * .12f, .18f, time * .4f + depth * 6f, ZenColor.mist.copy(alpha = .16f))
    }
}

/** One stalk made of joints, with leaves at some of them. */
private fun DrawScope.drawStalk(x: Float, width: Float, seed: Int, color: Color, depth: Int, time: Float) {
    val joint = size.height * (.17f + seed % 3 * .02f)
    var y = size.height + joint * .4f
    var index = 0
    // Reaches past the top edge, so a leaning stalk never shows its end.
    while (y > -joint) {
        drawLine(color, Offset(x, y - width * .6f), Offset(x, y - joint + width * .6f), width, StrokeCap.Round)
        if (depth > 0 && (index + seed) % 3 == 0) {
            val side = if ((index + seed) % 2 == 0) 1f else -1f
            repeat(3) { leaf ->
                val sway = sin(time * .8f + leaf + seed) * 4f
                rotate(side * (58f + leaf * 26f) + sway, Offset(x, y)) {
                    drawLeaf(Offset(x, y), width * (3.4f - leaf * .4f), width * .42f, color)
                }
            }
        }
        y -= joint
        index++
    }
}

/** Slim leaf that starts at [base] and points up. */
private fun DrawScope.drawLeaf(base: Offset, length: Float, half: Float, color: Color) {
    val path = Path().apply {
        moveTo(base.x, base.y)
        quadraticTo(base.x - half * 2f, base.y - length * .4f, base.x, base.y - length)
        quadraticTo(base.x + half * 2f, base.y - length * .4f, base.x, base.y)
        close()
    }
    drawPath(path, color)
}

/**
 * Outline of a mountain ridge down to the lower edge.
 *
 * @param level Height of the foot, where 0 is the top of the picture and 1 the bottom.
 * @param rise Height of the tallest summit as a share of the picture.
 * @param seed Moves the summits along, so no two ridges match.
 * @param soft Rounds the summits into hills.
 */
private fun DrawScope.ridgePath(level: Float, rise: Float, seed: Float, summits: Float, soft: Boolean): Path {
    val area = size
    return Path().apply {
        moveTo(0f, area.height)
        for (step in 0..60) {
            val x = step / 60f
            val wide = sin(x * summits * PI.toFloat() + seed)
            val small = sin(x * summits * 3.7f * PI.toFloat() + seed * 2.3f)
            val height = if (soft) (wide + 1f) / 2f + small * .06f else (1f - abs(wide)) * .82f + (1f - abs(small)) * .18f
            lineTo(x * area.width, area.height * (level - rise * height))
        }
        lineTo(area.width, area.height)
        close()
    }
}

/** Water from the upper edge down to a wavy line at [level]. */
private fun DrawScope.waterPath(level: Float, time: Float): Path {
    val width = size.width
    return waterLine(level, time).apply {
        lineTo(width, 0f)
        lineTo(0f, 0f)
        close()
    }
}

private fun DrawScope.waterLine(level: Float, time: Float): Path {
    val area = size
    return Path().apply {
        for (step in 0..40) {
            val x = step / 40f
            val wave = sin(x * 5.1f + time) * .020f + sin(x * 11.3f - time * 1.4f) * .009f
            val point = Offset(x * area.width, area.height * (level + wave))
            if (step == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
        }
    }
}

/** Long flat clouds of mist around [level] that drift sideways. */
internal fun DrawScope.drawMist(level: Float, height: Float, time: Float, color: Color) {
    repeat(4) { cloud ->
        val wide = size.width * (.55f + cloud % 2 * .25f)
        val x = -wide + (size.width + wide) * fraction(cloud * .27f + .16f + time * .008f)
        val tall = size.height * height * (1f + cloud % 3 * .3f)
        val radius = wide / 2f
        val middle = Offset(x + radius, size.height * level + (cloud % 3 - 1) * tall * .3f)
        // A round glow pressed flat, so its edges fade on every side.
        scale(1f, tall / wide, middle) {
            drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), middle, radius), radius, middle)
        }
    }
}
