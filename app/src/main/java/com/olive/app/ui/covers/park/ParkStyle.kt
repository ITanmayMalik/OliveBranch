// Colours and shapes of Park Out: a sea-blue page, a dark car park and bright solid cars.
package com.olive.app.ui.covers.park

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.LocalizedIcon as Icon

internal object ParkColor {
    val red = Color(0xFFE5343F)
    val line = Color(0xFFFFFFFF)
    val glass = Color(0xFF1B2638)
    val lamp = Color(0xFFFFF3C9)

    /** Everyone else's cars. Red is kept for the one that has to get out. */
    val cars = listOf(
        Color(0xFF22A699), Color(0xFF4C86F0), Color(0xFFF2AC3D), Color(0xFF8F6AD8), Color(0xFF57B66E),
        Color(0xFF62BFEA), Color(0xFFEDEFF4), Color(0xFFA9CF5A), Color(0xFFB98CE0), Color(0xFF2F9FB8),
    )

    val asphalt @Composable get() = if (LocalOliveDark.current) Color(0xFF1B3B4D) else Color(0xFF37475F)
    val kerb @Composable get() = if (LocalOliveDark.current) Color(0xFF35627A) else Color(0xFFC3D9E2)
    val star @Composable get() = if (LocalOliveDark.current) Color(0xFFFFC857) else Color(0xFFB26A00)
}

internal val ParkCardShape = RoundedCornerShape(24.dp)
internal val ParkTileShape = RoundedCornerShape(18.dp)

/** Applies the game's own colours in light and dark. */
@Composable
internal fun ParkTheme(content: @Composable () -> Unit) {
    val dark = LocalOliveDark.current
    fun pick(light: Long, night: Long) = Color(if (dark) night else light)
    val ink = pick(0xFF10293A, 0xFFEAF6FB)
    val page = pick(0xFFEAF4F7, 0xFF0A2331)
    val card = pick(0xFFFFFFFF, 0xFF123546)
    val primary = pick(0xFF0A6E86, 0xFF63B7CB)
    val onPrimary = pick(0xFFFFFFFF, 0xFF06242F)
    val soft = pick(0xFFD3EBF1, 0xFF1D4C62)
    val colors = MaterialTheme.colorScheme.copy(
        primary = primary, onPrimary = onPrimary, primaryContainer = soft, onPrimaryContainer = ink,
        secondary = primary, onSecondary = onPrimary, secondaryContainer = soft, onSecondaryContainer = ink,
        tertiary = primary, onTertiary = onPrimary, tertiaryContainer = soft, onTertiaryContainer = ink,
        background = page, onBackground = ink, surface = page, onSurface = ink,
        surfaceVariant = soft, onSurfaceVariant = pick(0xFF4A6473, 0xFFB2CEDA),
        surfaceContainerLowest = card, surfaceContainerLow = card, surfaceContainer = card,
        surfaceContainerHigh = soft, surfaceContainerHighest = soft, surfaceTint = primary,
        outline = pick(0xFF64808F, 0xFF8DB1C0), outlineVariant = pick(0xFFCCDFE6, 0xFF255267),
    )
    MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalContentColor provides ink, content = content)
    }
}

/** A plain card, tappable when [onClick] is given. */
@Composable
internal fun ParkCard(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val edge = BorderStroke(1.dp, colors.outlineVariant)
    val inside: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
    if (onClick == null) Surface(modifier, ParkCardShape, colors.surfaceContainer, colors.onSurface, border = edge, content = inside)
    else Surface(onClick, modifier, enabled, ParkCardShape, colors.surfaceContainer, colors.onSurface, border = edge, content = inside)
}

/** Three stars, filled up to [count]. */
@Composable
internal fun ParkStars(count: Int, size: Dp, modifier: Modifier = Modifier) {
    val spoken = stringResource(R.string.park_stars_spoken, count)
    Row(modifier.clearAndSetSemantics { contentDescription = spoken }) {
        repeat(3) { index ->
            val on = index < count
            Icon(
                if (on) Icons.Rounded.Star else Icons.Outlined.StarOutline, null, Modifier.size(size),
                tint = if (on) ParkColor.star else MaterialTheme.colorScheme.outline,
            )
        }
    }
}
