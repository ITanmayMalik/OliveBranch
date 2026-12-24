// Glass finish shared by buttons, bars and floating panels.
package com.olive.app.ui.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Frosted green glass for bars, trays and panels. The fill is opaque underneath, so text keeps its
 * contrast and the shadow stays clean, while the gradient and bright edge give the glass look.
 */
@Composable
internal fun Modifier.oliveGlass(shape: Shape, elevation: Dp = 10.dp, tint: Color = Color.Unspecified): Modifier {
    val dark = LocalOliveDark.current
    val base = if (dark) OliveDepth.slate else Color.White
    val accent = if (tint == Color.Unspecified) OliveDepth.mint else if (dark) tint else oliveFreshTint(tint)
    val top = accent.copy(alpha = if (dark) .14f else .10f).compositeOver(base)
    val bottom = accent.copy(alpha = if (dark) .05f else .26f).compositeOver(base)
    val edge = if (dark) listOf(OliveDepth.mint.copy(alpha = .55f), OliveDepth.mint.copy(alpha = .14f))
    else listOf(Color.White, OliveDepth.petrol.copy(alpha = .34f))
    return shadow(
        if (dark) 0.dp else elevation, shape, clip = false,
        ambientColor = OliveDepth.pine.copy(alpha = .34f), spotColor = OliveDepth.pine.copy(alpha = .26f),
    ).clip(shape).background(Brush.verticalGradient(listOf(top, bottom))).border(1.2.dp, Brush.verticalGradient(edge), shape)
}

/** Soft light across the top half of a filled button. It is faint enough to leave label contrast intact. */
internal fun Modifier.oliveGloss(shape: Shape, enabled: Boolean = true): Modifier = if (!enabled) this else drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val sheen = Brush.verticalGradient(
        0f to Color.White.copy(alpha = .16f), .5f to Color.White.copy(alpha = .04f), .52f to Color.Transparent,
    )
    onDrawWithContent {
        drawContent()
        drawOutline(outline, sheen)
    }
}
