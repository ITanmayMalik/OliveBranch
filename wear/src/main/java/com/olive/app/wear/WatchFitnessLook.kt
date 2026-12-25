// Watch fitness users: the expressive black look, with bright text tints and rounded shapes that sit behind icons.
package com.olive.app.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.wear.compose.material3.Icon
import kotlin.math.cos
import kotlin.math.sin

// Black page with light tints of the fitness colours, so every word stays readable on black.
internal val WatchNight = Color(0xFF000000)
internal val WatchNightCard = Color(0xFF1B221E)
internal val WatchNightTrack = Color(0xFF2A322D)
internal val WatchInk = Color(0xFFF4F7F5)
internal val WatchInkSubtle = Color(0xFFB9C6BE)
internal val WatchAccentLight = Color(0xFF9BDDB5)
internal val WatchHeartLight = Color(0xFFFF9AAE)
internal val WatchBurnedLight = Color(0xFFFFB27A)

// Unfilled part of a ring that sits on a coloured block.
internal val WatchRingTrack = Color(0x59FFFFFF)

/**
 * A rounded shape with soft scallops around the edge, used as a badge or a colour block behind an icon.
 *
 * @param lobes Number of scallops around the edge.
 * @param depth How deep each scallop cuts in, from 0 (a circle) to about 0.2.
 */
internal class WatchScallop(private val lobes: Int, private val depth: Float) : Shape {
    /**
     * Draws the scalloped outline inside the given size.
     *
     * @return The outline as a closed path.
     */
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        val centerX = size.width / 2f
        val centerY = size.height / 2f
        val steps = 240
        for (i in 0..steps) {
            val angle = 2.0 * Math.PI * i / steps
            val scale = 1.0 - depth * (0.5 + 0.5 * cos(lobes * angle))
            val x = centerX + centerX * scale * cos(angle)
            val y = centerY + centerY * scale * sin(angle)
            if (i == 0) path.moveTo(x.toFloat(), y.toFloat()) else path.lineTo(x.toFloat(), y.toFloat())
        }
        path.close()
        return Outline.Generic(path)
    }
}

/** Soft eight-lobed badge, used behind most fitness icons. */
internal val WatchCookie: Shape = WatchScallop(lobes = 8, depth = .07f)

/** Gentle six-lobed badge, used behind the heart and the workout icon. */
internal val WatchFlower: Shape = WatchScallop(lobes = 6, depth = .12f)

/**
 * Shows one icon on a coloured scalloped block. The icon is white, so the block colour must be dark enough.
 *
 * @param icon Icon drawn in the middle of the block.
 * @param color Colour of the block.
 * @param badge Width and height of the block.
 * @param shape Outline of the block.
 */
@Composable
internal fun WatchShapeBadge(icon: ImageVector, color: Color, badge: Dp, shape: Shape = WatchCookie) {
    Box(
        Modifier.size(badge).background(color, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(badge * .5f), tint = WatchSurface)
    }
}
