// Colours and shapes of the Zen cover. Each section has its own colour, led by the violet of the app icon.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.LocalOliveDark

/** Fixed colours used by the drawn scenes, which look the same in light and dark mode. */
internal object ZenColor {
    val night = Color(0xFF150D26)
    val plum = Color(0xFF2B1750)
    val grape = Color(0xFF4A2A86)
    val violet = Color(0xFF6A3FB5)
    val lilac = Color(0xFFCBB0FF)
    val petal = Color(0xFFF1E6FF)
    val coral = Color(0xFFF08A6C)
    val marigold = Color(0xFFF6C874)
    val rose = Color(0xFFE77FAE)
}

/**
 * Colour of one section.
 *
 * @property light Accent on a light page. White text on it is readable.
 * @property dark Accent on a dark page. Dark text on it is readable.
 * @property lightSoft Large quiet fill on a light page.
 * @property darkSoft Large quiet fill on a dark page.
 */
internal enum class ZenHue(val light: Color, val dark: Color, val lightSoft: Color, val darkSoft: Color) {
    VIOLET(ZenColor.violet, ZenColor.lilac, Color(0xFFE9DDFB), Color(0xFF3A2767)),
    BLUE(Color(0xFF3F5FC4), Color(0xFFA9BEFF), Color(0xFFDCE5FF), Color(0xFF26356B)),
    CORAL(Color(0xFFA94123), Color(0xFFFFB49C), Color(0xFFFFE1D6), Color(0xFF5A2A1C)),
    ROSE(Color(0xFFA23067), Color(0xFFFFAFD0), Color(0xFFFFDDEB), Color(0xFF56203B)),
    PLUM(Color(0xFF8A2FA0), Color(0xFFF0A8FF), Color(0xFFF7DDFB), Color(0xFF4B1F58)),
    GOLD(Color(0xFF85590A), Color(0xFFF6C874), Color(0xFFFFECC6), Color(0xFF4D3609));

    /** Accent for the current appearance. */
    fun accent(isDark: Boolean): Color = if (isDark) dark else light
}

/** Two round and two tight corners, like a petal of the lotus. */
internal val ZenPetal = RoundedCornerShape(topStart = 36.dp, topEnd = 12.dp, bottomEnd = 36.dp, bottomStart = 12.dp)

/** Small petal for controls and posters. */
internal val ZenPetalSmall = RoundedCornerShape(topStart = 22.dp, topEnd = 8.dp, bottomEnd = 22.dp, bottomStart = 8.dp)

/** Applies the lilac paper or aubergine night of the app, with [hue] as the accent. */
@Composable
internal fun ZenTheme(hue: ZenHue = ZenHue.VIOLET, content: @Composable () -> Unit) {
    val dark = LocalOliveDark.current
    val ink = if (dark) Color(0xFFF3ECFF) else Color(0xFF24143F)
    val quiet = if (dark) Color(0xFFCBBEDF) else Color(0xFF574A6E)
    val page = if (dark) ZenColor.night else Color(0xFFF9F5FE)
    val raised = if (dark) Color(0xFF221738) else Color.White
    val soft = if (dark) hue.darkSoft else hue.lightSoft
    val colors = MaterialTheme.colorScheme.copy(
        primary = hue.accent(dark), onPrimary = if (dark) Color(0xFF24143F) else Color.White,
        primaryContainer = soft, onPrimaryContainer = ink,
        secondary = hue.accent(dark), onSecondary = if (dark) Color(0xFF24143F) else Color.White,
        secondaryContainer = soft, onSecondaryContainer = ink,
        tertiary = ZenHue.CORAL.accent(dark), onTertiary = if (dark) Color(0xFF24143F) else Color.White,
        tertiaryContainer = if (dark) ZenHue.CORAL.darkSoft else ZenHue.CORAL.lightSoft, onTertiaryContainer = ink,
        background = page, onBackground = ink, surface = page, onSurface = ink,
        surfaceVariant = if (dark) Color(0xFF2E2149) else Color(0xFFECE4F8), onSurfaceVariant = quiet,
        surfaceContainerLowest = raised, surfaceContainerLow = raised, surfaceContainer = raised,
        surfaceContainerHigh = if (dark) Color(0xFF2E2149) else Color(0xFFF1EAFB),
        surfaceContainerHighest = if (dark) Color(0xFF392A58) else Color(0xFFE6DCF5),
        surfaceTint = hue.accent(dark),
        outline = if (dark) Color(0xFF9A8BB3) else Color(0xFF7C6D95),
        outlineVariant = if (dark) Color(0xFF6D5C8A) else Color(0xFFA596BD),
        inversePrimary = hue.accent(!dark),
    )
    ZenMaterial(colors, content)
}

/** White text and lilac controls for the night scenes, in both appearances. */
@Composable
internal fun ZenNightTheme(content: @Composable () -> Unit) {
    val night = MaterialTheme.colorScheme.copy(
        primary = ZenColor.lilac, onPrimary = Color(0xFF24143F),
        primaryContainer = ZenColor.grape, onPrimaryContainer = Color.White,
        secondaryContainer = ZenColor.grape, onSecondaryContainer = Color.White,
        background = ZenColor.night, onBackground = Color.White,
        surface = ZenColor.night, onSurface = Color.White,
        surfaceVariant = ZenColor.plum, onSurfaceVariant = Color.White.copy(alpha = .88f),
        surfaceContainerLowest = ZenColor.plum, surfaceContainerLow = ZenColor.plum, surfaceContainer = ZenColor.plum,
        surfaceContainerHigh = ZenColor.grape, surfaceContainerHighest = ZenColor.grape,
        outline = Color.White.copy(alpha = .7f), outlineVariant = Color.White.copy(alpha = .5f),
    )
    CompositionLocalProvider(LocalOliveDark provides true) { ZenMaterial(night, content) }
}

@Composable
private fun ZenMaterial(colors: ColorScheme, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
    }
}

/** Text field colours that follow the section accent. */
@Composable
internal fun zenFieldColors() = MaterialTheme.colorScheme.let { colors ->
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.surfaceContainer,
        unfocusedContainerColor = colors.surfaceContainer,
        disabledContainerColor = colors.surfaceContainer,
        focusedBorderColor = colors.primary,
        unfocusedBorderColor = colors.outlineVariant,
        disabledTextColor = colors.onSurfaceVariant,
        disabledPlaceholderColor = colors.onSurfaceVariant,
        disabledLeadingIconColor = colors.onSurfaceVariant,
    )
}
