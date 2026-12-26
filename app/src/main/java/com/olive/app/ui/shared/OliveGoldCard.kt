// The gold line card: a deep olive card with a fine gold edge and a gold olive branch that draws itself once.
package com.olive.app.ui.shared

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Fixed colours of the gold line card. The card is dark in both themes. */
internal object OliveGold {
    val cardStart = Color(0xFF4B5C33)
    val cardMiddle = Color(0xFF303D20)
    val cardEnd = Color(0xFF28331B)
    val edge = Color(0xFFC9A65A)
    val line = Color(0xFFE6C477)
    val text = Color(0xFFF3DDA1)
    val done = Color(0xFFE2BD68)
    val body = Color(0xFFFFFDF3)
    val todo = Color.White.copy(alpha = .24f)
}

private val GoldCardShape = RoundedCornerShape(26.dp)

/**
 * The most important card on a page. Everything inside uses the dark colours, with gold as the accent.
 *
 * @param onClick Makes the whole card one button.
 */
@Composable
internal fun OliveGoldCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    faintBranch: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val drawn = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, tween(1800, easing = FastOutSlowInEasing)) }
    // Wide or enlarged text needs the whole card, so the branch fades back behind it.
    val strength = if (faintBranch || LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) .28f else 1f
    val inside: @Composable () -> Unit = {
        CompositionLocalProvider(LocalOliveDark provides true, LocalOliveInset provides true) {
            val scheme = oliveDarkColors.copy(primary = OliveGold.done, onPrimary = OliveGold.cardEnd, onSurface = OliveGold.body)
            MaterialTheme(scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
                Box(
                    Modifier.fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                0f to OliveGold.cardStart, .6f to OliveGold.cardMiddle, 1f to OliveGold.cardEnd,
                            ),
                        )
                        .goldBranch(drawn.asState(), strength),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(OliveSpace.xl),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                        content = content,
                    )
                }
            }
        }
    }
    val lifted = modifier.fillMaxWidth().shadow(
        if (LocalOliveDark.current) 0.dp else 10.dp, GoldCardShape, clip = false,
        ambientColor = OliveGold.cardEnd.copy(alpha = .35f), spotColor = OliveGold.cardEnd.copy(alpha = .45f),
    )
    val border = BorderStroke(1.dp, OliveGold.edge)
    if (onClick == null) {
        Surface(lifted, GoldCardShape, OliveGold.cardMiddle, OliveGold.body, border = border, content = inside)
    } else {
        val source = rememberOliveInteraction()
        Surface(
            onClick, lifted.olivePress(source, depth = .018f), shape = GoldCardShape, color = OliveGold.cardMiddle,
            contentColor = OliveGold.body, border = border, interactionSource = source, content = inside,
        )
    }
}

/** One leaf: where it leaves the stem, its angle from the stem, length, width share and bend share. */
private class GoldLeaf(val at: Float, val turn: Float, val length: Float, val width: Float, val bend: Float)

private val GoldLeaves = listOf(
    GoldLeaf(.13f, -58f, 46f, .19f, -.10f), GoldLeaf(.17f, 50f, 66f, .18f, .13f), GoldLeaf(.42f, -50f, 62f, .175f, -.12f),
    GoldLeaf(.40f, 54f, 54f, .20f, .10f), GoldLeaf(.60f, -50f, 56f, .18f, -.08f), GoldLeaf(.64f, 38f, 68f, .165f, .14f),
    GoldLeaf(.82f, -42f, 46f, .19f, -.12f), GoldLeaf(.86f, 44f, 40f, .20f, .10f), GoldLeaf(1f, -3f, 50f, .18f, -.06f),
)

/** Size the branch was drawn at. It scales with the height of its card. */
private const val BRANCH_WIDTH = 200f
private const val BRANCH_HEIGHT = 214f
private const val MAX_BRANCH_SCALE = 1.15f

/** A point on the stem and the stem's direction there, in radians. */
private fun stemPoint(t: Float): Pair<Offset, Float> {
    val u = 1 - t
    val a = Offset(168f, 240f)
    val b = Offset(170f, 172f)
    val c = Offset(136f, 100f)
    val d = Offset(82f, 54f)
    val point = a * (u * u * u) + b * (3 * u * u * t) + c * (3 * u * t * t) + d * (t * t * t)
    val slope = (b - a) * (u * u) + (c - b) * (2 * u * t) + (d - c) * (t * t)
    return point to atan2(slope.y, slope.x)
}

private fun goldStem() = Path().apply {
    val left = mutableListOf<Offset>()
    val right = mutableListOf<Offset>()
    for (step in 0..24) {
        val t = step / 24f
        val (point, angle) = stemPoint(t)
        val half = 6.5f * (1 - .78f * t) / 2
        val across = Offset(sin(angle) * half, -cos(angle) * half)
        left += point + across
        right += point - across
    }
    (left + right.reversed()).forEachIndexed { index, it -> if (index == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
    close()
}

/** Outline and midrib of [leaf], already turned and moved onto the stem. */
private fun goldLeafPaths(leaf: GoldLeaf): Pair<Path, Path> {
    val (base, stem) = stemPoint(leaf.at)
    val angle = stem + leaf.turn * PI.toFloat() / 180f
    val l = leaf.length
    val k = l * leaf.width
    val e = l * leaf.bend
    fun Path.curve(vararg p: Float) {
        fun x(i: Int) = base.x + p[i] * cos(angle) - p[i + 1] * sin(angle)
        fun y(i: Int) = base.y + p[i] * sin(angle) + p[i + 1] * cos(angle)
        cubicTo(x(0), y(0), x(2), y(2), x(4), y(4))
    }
    val outline = Path().apply {
        moveTo(base.x, base.y)
        curve(.22f * l, -1.05f * k, .68f * l, .55f * e - 1.12f * k, l, e)
        curve(.74f * l, .7f * e + .9f * k, .3f * l, .95f * k, 0f, 0f)
        close()
    }
    val rib = Path().apply {
        moveTo(base.x, base.y)
        curve(.35f * l, .08f * e, .6f * l, .38f * e, .8f * l, .68f * e)
    }
    return outline to rib
}

/** An olive on its short stalk. */
private fun goldOlive(at: Float, reach: Offset, radius: Float): Pair<Path, Rect> {
    val from = stemPoint(at).first
    val to = from + reach
    val stalk = Path().apply {
        moveTo(from.x, from.y)
        quadraticTo((from.x + to.x) / 2 + 3, (from.y + to.y) / 2 - 3, to.x, to.y)
    }
    val centre = Offset(to.x, to.y + .85f * radius)
    return stalk to Rect(centre.x - .8f * radius, centre.y - radius, centre.x + .8f * radius, centre.y + radius)
}

/** The first [share] of a path, so a line can look as if it is being drawn. */
private fun Path.partial(share: Float): Path {
    if (share >= 1f) return this
    val measure = PathMeasure().also { it.setPath(this, false) }
    return Path().also { measure.getSegment(0f, measure.length * share, it, true) }
}

/** Draws the branch at the end side of the card, growing in as [drawn] goes from 0 to 1. */
private fun Modifier.goldBranch(drawn: State<Float>, strength: Float): Modifier = drawWithCache {
    val leaves = GoldLeaves.map(::goldLeafPaths)
    val stem = goldStem()
    val olives = listOf(goldOlive(.30f, Offset(-25f, -9f), 10f), goldOlive(.735f, Offset(-21f, -3f), 7.5f))
    val ratio = minOf(size.height / BRANCH_HEIGHT, MAX_BRANCH_SCALE * density)
    val top = size.height - BRANCH_HEIGHT * ratio
    val mirror = layoutDirection == LayoutDirection.Rtl
    onDrawBehind {
        val share = drawn.value
        val filled = strength * (share * 1.8f).coerceAtMost(1f)
        scale(if (mirror) -1f else 1f, 1f) {
            translate(size.width - BRANCH_WIDTH * ratio, top) {
                scale(ratio, ratio, Offset.Zero) {
                    leaves.forEach { (outline, rib) ->
                        drawPath(outline.partial(share), OliveGold.line, strength, Stroke(1.7f, join = StrokeJoin.Round))
                        drawPath(rib.partial(share), OliveGold.line, strength, Stroke(1.1f, cap = StrokeCap.Round))
                    }
                    drawPath(stem, OliveGold.line, filled)
                    olives.forEach { (stalk, body) ->
                        drawPath(stalk, OliveGold.line, filled, Stroke(1.8f, cap = StrokeCap.Round))
                        drawOval(OliveGold.line, body.topLeft, body.size, filled)
                    }
                }
            }
        }
    }
}
