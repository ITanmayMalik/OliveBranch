// Glass finish shared by buttons, bars and floating panels.
package com.olive.app.ui.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Raised neutral panel for bars, trays and floating controls. It only takes on colour when [tint] is given.
 */
@Composable
internal fun Modifier.oliveGlass(shape: Shape, elevation: Dp = 10.dp, tint: Color = Color.Unspecified): Modifier {
    val dark = LocalOliveDark.current
    val base = ElevatedPaper
    val accent = if (tint == Color.Unspecified) base else if (dark) tint else oliveFreshTint(tint)
    val fill = accent.copy(alpha = .10f).compositeOver(base)
    val edge = if (dark) Color.White.copy(alpha = .12f) else OliveHairline
    return shadow(
        if (dark) 0.dp else elevation, shape, clip = false,
        ambientColor = Color.Black.copy(alpha = .14f), spotColor = Color.Black.copy(alpha = .16f),
    ).clip(shape).background(fill).border(1.dp, edge, shape)
}
