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
 * Raised neutral panel for bars, trays and floating controls. It only takes on colour when [tint] is given.
 */
@Composable
internal fun Modifier.oliveGlass(shape: Shape, elevation: Dp = 10.dp, tint: Color = Color.Unspecified): Modifier {
    val dark = LocalOliveDark.current
    val base = if (dark) OliveDepth.slate else Color.White
    val accent = if (tint == Color.Unspecified) base else if (dark) tint else oliveFreshTint(tint)
    val top = accent.copy(alpha = if (dark) .10f else .08f).compositeOver(base)
    val bottom = accent.copy(alpha = if (dark) .06f else .14f).compositeOver(base)
    val edge = if (dark) listOf(Color.White.copy(alpha = .18f), Color.White.copy(alpha = .08f))
    else listOf(Color(0xFF1C2430).copy(alpha = .10f), Color(0xFF1C2430).copy(alpha = .16f))
    return shadow(
        if (dark) 0.dp else elevation, shape, clip = false,
        ambientColor = Color.Black.copy(alpha = .14f), spotColor = Color.Black.copy(alpha = .16f),
    ).clip(shape).background(Brush.verticalGradient(listOf(top, bottom))).border(1.dp, Brush.verticalGradient(edge), shape)
}

/** Very soft light across a filled button. It is faint enough to leave label contrast intact. */
internal fun Modifier.oliveGloss(shape: Shape, enabled: Boolean = true): Modifier = if (!enabled) this else drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val sheen = Brush.verticalGradient(
        0f to Color.White.copy(alpha = .07f), 1f to Color.Transparent,
    )
    onDrawWithContent {
        drawContent()
        drawOutline(outline, sheen)
    }
}
