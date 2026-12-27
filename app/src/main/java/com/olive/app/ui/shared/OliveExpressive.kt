// Natural accents of the private area: five soft tints, one icon shape and calm topic cards.
package com.olive.app.ui.shared

import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.PI
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The natural accent families. [soft] fills tiles, [solid] is the readable text colour on top of it, and [fill] is the
 * livelier colour of an icon badge.
 */
internal enum class OliveTint(
    internal val lightSoft: Color,
    internal val lightSolid: Color,
    internal val darkSoft: Color,
    internal val darkSolid: Color,
    private val lightFill: Color,
    private val darkFill: Color,
) {
    Olive(Color(0xFFE0EBD6), Color(0xFF4C6330), Color(0xFF364F1D), Color(0xFFC4DE88), Color(0xFF5B7F35), Color(0xFF9CCB55)),
    Gold(Color(0xFFF6E8C4), Color(0xFF755010), Color(0xFF6B4A0C), Color(0xFFFFD57A), Color(0xFFB67E17), Color(0xFFF2B544)),
    Clay(Color(0xFFF3DFD3), Color(0xFF8D4526), Color(0xFF7A3A20), Color(0xFFFFC2A3), Color(0xFFC5613D), Color(0xFFF28C63)),
    Sky(Color(0xFFDBE7EA), Color(0xFF30606F), Color(0xFF124A5E), Color(0xFFAEE3F5), Color(0xFF2F7F99), Color(0xFF62BFE0)),
    Plum(Color(0xFFE8DEE8), Color(0xFF66446A), Color(0xFF5C3569), Color(0xFFEFC4F7), Color(0xFF8B5A96), Color(0xFFCE93E0)),
    Teal(Color(0xFFD5E8E1), Color(0xFF22655A), Color(0xFF10594B), Color(0xFF9CE8D4), Color(0xFF27857A), Color(0xFF50CBB2));

    internal val soft: Color
        @Composable get() = if (LocalOliveDark.current) darkSoft else lightSoft

    internal val solid: Color
        @Composable get() = if (LocalOliveDark.current) darkSolid else lightSolid

    /** Badge colour. Only icons go on it, not text. */
    internal val fill: Color
        @Composable get() = if (LocalOliveDark.current) darkFill else lightFill

    /** Icon or text colour on a [solid] or [fill] background. */
    internal val onSolid: Color
        @Composable get() = if (LocalOliveDark.current) OliveDepth.charcoal else Color.White
}

/** The tint family of a named accent, or null for colours outside the five families, such as error red. */
internal fun oliveTintOf(accent: Color): OliveTint? = when (accent) {
    OliveTileColor.Leaf, OliveDepth.petrol -> OliveTint.Olive
    OliveTileColor.Teal -> OliveTint.Teal
    OliveTileColor.Honey -> OliveTint.Gold
    OliveTileColor.Rose -> OliveTint.Clay
    OliveTileColor.Sky -> OliveTint.Sky
    OliveTileColor.Plum -> OliveTint.Plum
    else -> null
}

/** Closed curve through a ring of points that swing between two radii, given as shares of the size. */
private class OliveRing(private val bumps: Int, private val outer: Float, private val inner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val total = bumps * 4
        val middle = (outer + inner) / 2f
        fun radius(step: Int) = when (step % 4) { 0 -> outer; 2 -> inner; else -> middle }
        fun x(step: Int) = size.width * (.5f + radius(step) * cos(step.toFloat() / total * 2 * PI.toFloat() - PI.toFloat() / 2))
        fun y(step: Int) = size.height * (.5f + radius(step) * sin(step.toFloat() / total * 2 * PI.toFloat() - PI.toFloat() / 2))
        return Outline.Generic(Path().apply {
            moveTo(x(1), y(1))
            for (step in 2..total step 2) quadraticTo(x(step), y(step), x(step + 1), y(step + 1))
            close()
        })
    }
}

/** Playful outlines used behind icons. */
internal object OliveShapes {
    val Flower: Shape = OliveRing(8, .52f, .38f)
    val Cookie: Shape = OliveRing(6, .51f, .42f)
    val Burst: Shape = OliveRing(12, .51f, .42f)
    val Clover: Shape = OliveRing(4, .56f, .34f)
    val Circle: Shape = RoundedCornerShape(50)
    val Square: Shape = RoundedCornerShape(38)
}

/** Every colour keeps its own outline, so features stay recognisable without relying on colour. */
internal val OliveTint.shape: Shape
    get() = when (this) {
        OliveTint.Olive -> OliveShapes.Cookie
        OliveTint.Gold -> OliveShapes.Cookie
        OliveTint.Clay -> OliveShapes.Clover
        OliveTint.Sky -> OliveShapes.Flower
        OliveTint.Plum -> OliveShapes.Square
        OliveTint.Teal -> OliveShapes.Circle
    }

/** Plain rounded outline for pictures and markers that are not feature icons. */
internal val OliveIconShape: Shape = RoundedCornerShape(32)

/**
 * Decorative icon on the outline of its colour.
 *
 * @param solid Fills the shape with the strong colour. Use it on a fill of the same tint.
 */
@Composable
internal fun OliveShapeIcon(
    icon: ImageVector,
    tint: OliveTint,
    shape: Shape = tint.shape,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    solid: Boolean = false,
) {
    Box(modifier.size(size).background(if (solid) tint.fill else tint.soft, shape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, Modifier.size(size * .5f), tint = if (solid) tint.onSolid else tint.solid)
    }
}

/** Plain soft fill in a feature's colour. Quiet enough for a whole grid of them. */
@Composable
internal fun Modifier.oliveWash(tint: OliveTint): Modifier = background(tint.soft)

/** Raised card surface for content that is not itself a Material card. */
@Composable
internal fun Modifier.oliveCardFace(shape: Shape = oliveBlockShape()): Modifier =
    oliveLayer(OliveLevel.Card, shape).clip(shape).background(ElevatedPaper)

/** Outline of every topic card. */
internal fun oliveBlockShape(): Shape = RoundedCornerShape(26.dp)

/**
 * Card that groups one topic. Its heading carries the topic's tint, so the card itself stays calm.
 *
 * @param title Optional bold heading at the top of the card.
 */
@Composable
internal fun OliveBlock(
    tint: OliveTint,
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier.fillMaxWidth().oliveLayer(OliveLevel.Card, oliveBlockShape()),
        shape = oliveBlockShape(), color = ElevatedPaper, contentColor = Ink,
    ) {
        Column(Modifier.fillMaxWidth().padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            if (!title.isNullOrBlank()) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = tint.solid)
            }
            CompositionLocalProvider(LocalOliveInset provides true) { content() }
        }
    }
}

/** Clickable version of [OliveBlock]. */
@Composable
internal fun OliveBlock(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    OliveActionSurface(onClick = onClick, modifier = modifier, enabled = enabled, shape = oliveBlockShape(), contentColor = Ink) {
        CompositionLocalProvider(LocalOliveInset provides true) {
            Column(Modifier.fillMaxWidth().padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md), content = content)
        }
    }
}

/** One short idea shown in an [OliveIdeas] list. */
internal data class OliveIdea(val text: String, val icon: ImageVector, val tint: OliveTint, val shape: Shape)

/** Short coloured tips that fill the quiet space under a list or on an empty page. */
@Composable
internal fun OliveIdeas(ideas: List<OliveIdea>, modifier: Modifier = Modifier, title: String? = null) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        if (!title.isNullOrBlank()) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        }
        ideas.forEach { idea ->
            Surface(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                shape = oliveBlockShape(), color = idea.tint.soft, contentColor = Ink,
            ) {
                Row(
                    Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
                ) {
                    OliveShapeIcon(idea.icon, idea.tint, idea.shape, size = 52.dp, solid = true)
                    Text(idea.text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
