// The Expressive look of the private area: five soft tints, playful icon shapes and blocks of colour.
package com.olive.app.ui.shared

import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The five accent families. [soft] fills blocks and icon shapes, [solid] is the readable colour on top of it.
 * They are the same values as the website.
 */
internal enum class OliveTint(
    internal val lightSoft: Color,
    internal val lightSolid: Color,
    internal val darkSoft: Color,
    internal val darkSolid: Color,
) {
    Mint(Color(0xFFCDEEDB), Color(0xFF1A6B46), Color(0xFF1F3D2E), Color(0xFFA9E5C3)),
    Sun(Color(0xFFFFE3A3), Color(0xFF7A4B00), Color(0xFF42351A), Color(0xFFFFD98A)),
    Rose(Color(0xFFFFD0DA), Color(0xFF8F1F4B), Color(0xFF48262F), Color(0xFFFFB9CB)),
    Sky(Color(0xFFCFE0FF), Color(0xFF1D4F91), Color(0xFF22344F), Color(0xFFB3D0FF)),
    Lilac(Color(0xFFE2D5FF), Color(0xFF5A3AA0), Color(0xFF372C53), Color(0xFFD3C2FF));

    internal val soft: Color
        @Composable get() = if (LocalOliveDark.current) darkSoft else lightSoft

    internal val solid: Color
        @Composable get() = if (LocalOliveDark.current) darkSolid else lightSolid

    /** Icon or text colour on a [solid] fill. */
    internal val onSolid: Color
        @Composable get() = if (LocalOliveDark.current) OliveDepth.charcoal else Color.White
}

/** The tint family of a named accent, or null for colours outside the five families, such as error red. */
internal fun oliveTintOf(accent: Color): OliveTint? = when (accent) {
    OliveTileColor.Leaf, OliveTileColor.Teal, OliveDepth.petrol -> OliveTint.Mint
    OliveTileColor.Honey -> OliveTint.Sun
    OliveTileColor.Rose -> OliveTint.Rose
    OliveTileColor.Sky -> OliveTint.Sky
    OliveTileColor.Plum -> OliveTint.Lilac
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

/** Every accent keeps its own outline, so features stay recognisable without relying on colour. */
internal fun oliveShapeOf(accent: Color): Shape = when (accent) {
    OliveTileColor.Leaf, OliveDepth.petrol -> OliveShapes.Cookie
    OliveTileColor.Teal -> OliveShapes.Circle
    OliveTileColor.Honey -> OliveShapes.Burst
    OliveTileColor.Rose -> OliveShapes.Clover
    OliveTileColor.Sky -> OliveShapes.Flower
    else -> OliveShapes.Square
}

/**
 * Decorative icon on a playful shape.
 *
 * @param solid Fills the shape with the strong colour. Use it on a block of the same tint.
 */
@Composable
internal fun OliveShapeIcon(
    icon: ImageVector,
    tint: OliveTint,
    shape: Shape,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    solid: Boolean = false,
) {
    Box(modifier.size(size).background(if (solid) tint.solid else tint.soft, shape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, Modifier.size(size * .5f), tint = if (solid) tint.onSolid else tint.solid)
    }
}

/** Which corner of a colour block is stretched into a big curve. */
internal enum class OliveCurve { None, TopEnd, BottomEnd }

/** Very round block outline with one optional big curve. */
internal fun oliveBlockShape(curve: OliveCurve = OliveCurve.None): Shape = RoundedCornerShape(
    topStart = 32.dp,
    topEnd = if (curve == OliveCurve.TopEnd) 64.dp else 32.dp,
    bottomEnd = if (curve == OliveCurve.BottomEnd) 64.dp else 32.dp,
    bottomStart = 32.dp,
)

/**
 * Flat block of colour that groups one topic. Put white [OliveCard]s, rows or buttons on top of it.
 *
 * @param title Optional bold heading at the top of the block.
 */
@Composable
internal fun OliveBlock(
    tint: OliveTint,
    modifier: Modifier = Modifier,
    title: String? = null,
    curve: OliveCurve = OliveCurve.None,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = oliveBlockShape(curve), color = tint.soft, contentColor = Ink) {
        Column(Modifier.fillMaxWidth().padding(OliveSpace.xl), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            if (!title.isNullOrBlank()) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

/** Clickable version of [OliveBlock]. */
@Composable
internal fun OliveBlock(
    onClick: () -> Unit,
    tint: OliveTint,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    curve: OliveCurve = OliveCurve.None,
    content: @Composable ColumnScope.() -> Unit,
) {
    OliveActionSurface(
        onClick = onClick, modifier = modifier, enabled = enabled,
        shape = oliveBlockShape(curve), color = tint.soft, contentColor = Ink,
    ) {
        Column(Modifier.fillMaxWidth().padding(OliveSpace.xl), verticalArrangement = Arrangement.spacedBy(OliveSpace.md), content = content)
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
                shape = RoundedCornerShape(28.dp), color = idea.tint.soft, contentColor = Ink,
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
