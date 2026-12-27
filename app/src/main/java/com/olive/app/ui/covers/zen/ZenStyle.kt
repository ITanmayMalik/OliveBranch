// Colours, type and shapes of the Zen cover: still water by day, a warmer dusk in the evening, deep blue at night.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.ui.shared.LocalOliveDark
import java.time.LocalTime

/** Fixed colours used by the drawn scenes, which look the same in light and dark mode. */
internal object ZenColor {
    val night = Color(0xFF10132B)
    val plum = Color(0xFF1F2350)
    val grape = Color(0xFF3B3E86)
    val violet = Color(0xFF5552B5)
    val lilac = Color(0xFFC0C2FF)
    val petal = Color(0xFFEFF0FF)
    val coral = Color(0xFFF2A07B)
    val marigold = Color(0xFFF5CE86)
    val rose = Color(0xFFE79AB0)
    val sea = Color(0xFF6FBDB4)
    val mist = Color(0xFFDCE8F4)

    /** Dark text on light fills. */
    val ink = Color(0xFF171B3D)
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
    VIOLET(ZenColor.violet, ZenColor.lilac, Color(0xFFE4E5FB), Color(0xFF3B3E92)),
    BLUE(Color(0xFF1F6485), Color(0xFF9BD2EE), Color(0xFFD8EBF5), Color(0xFF155272)),
    CORAL(Color(0xFF97471C), Color(0xFFFFC09A), Color(0xFFFBE4D5), Color(0xFF7A3C18)),
    ROSE(Color(0xFF943D5D), Color(0xFFF6B6C9), Color(0xFFF9E0E8), Color(0xFF743455)),
    PLUM(Color(0xFF72458D), Color(0xFFDDBAF2), Color(0xFFEFE2F6), Color(0xFF5A3180)),
    GOLD(Color(0xFF72570C), Color(0xFFEBCC7E), Color(0xFFF5E9CA), Color(0xFF5F4710)),
    SEA(Color(0xFF1D6863), Color(0xFF92D8CF), Color(0xFFD6EDE9), Color(0xFF125A54));

    /** Accent for the current appearance. */
    fun accent(isDark: Boolean): Color = if (isDark) dark else light

    /** Large quiet fill for the current appearance. */
    fun soft(isDark: Boolean): Color = if (isDark) darkSoft else lightSoft
}

/** Shape of large cards and scenes. */
internal val ZenPetal = RoundedCornerShape(32.dp)

/** Shape of rows, fields and small pictures. */
internal val ZenPetalSmall = RoundedCornerShape(20.dp)

/** Shape of buttons and chips. */
internal val ZenPill = RoundedCornerShape(50)

/** Whether the page wears its evening colours. */
internal val LocalZenEvening = staticCompositionLocalOf { false }

/** Whether [hour] belongs to the evening, when the colours grow warmer. */
internal fun isZenEvening(hour: Int = LocalTime.now().hour): Boolean = hour >= 19 || hour < 5

/**
 * Applies the colours and type of the app, with [hue] as the accent.
 *
 * @param evening Uses the warmer evening page. It stays light in light mode and dark in dark mode.
 */
@Composable
internal fun ZenTheme(
    hue: ZenHue = ZenHue.VIOLET,
    evening: Boolean = remember { isZenEvening() },
    content: @Composable () -> Unit,
) {
    val dark = LocalOliveDark.current
    val ink = if (dark) Color(0xFFEEF0FF) else ZenColor.ink
    val quiet = if (dark) Color(0xFFBFC4E2) else Color(0xFF505778)
    val page = when {
        dark && evening -> Color(0xFF1C1238)
        dark -> Color(0xFF12153A)
        evening -> Color(0xFFF4F0F8)
        else -> Color(0xFFF3F5FC)
    }
    val raised = when {
        dark && evening -> Color(0xFF2F2156)
        dark -> Color(0xFF20265A)
        else -> Color.White
    }
    val onAccent = if (dark) ZenColor.ink else Color.White
    val soft = hue.soft(dark)
    val colors = MaterialTheme.colorScheme.copy(
        primary = hue.accent(dark), onPrimary = onAccent,
        primaryContainer = soft, onPrimaryContainer = ink,
        secondary = hue.accent(dark), onSecondary = onAccent,
        secondaryContainer = soft, onSecondaryContainer = ink,
        tertiary = ZenHue.CORAL.accent(dark), onTertiary = onAccent,
        tertiaryContainer = ZenHue.CORAL.soft(dark), onTertiaryContainer = ink,
        background = page, onBackground = ink, surface = page, onSurface = ink,
        surfaceVariant = if (dark) Color(0xFF2A3068) else Color(0xFFE3E7F4), onSurfaceVariant = quiet,
        surfaceContainerLowest = raised, surfaceContainerLow = raised, surfaceContainer = raised,
        surfaceContainerHigh = if (dark) Color(0xFF2A3068) else Color(0xFFE9ECF7),
        surfaceContainerHighest = if (dark) Color(0xFF363D7C) else Color(0xFFDBE0EF),
        surfaceTint = hue.accent(dark),
        outline = if (dark) Color(0xFF99A0CB) else Color(0xFF6F7698),
        outlineVariant = if (dark) Color(0xFF7F87B5) else Color(0xFF838AAB),
        inversePrimary = hue.accent(!dark),
    )
    CompositionLocalProvider(LocalZenEvening provides evening) { ZenMaterial(colors, content) }
}

/** White text and pale controls for the night scenes, in both appearances. */
@Composable
internal fun ZenNightTheme(content: @Composable () -> Unit) {
    val night = MaterialTheme.colorScheme.copy(
        primary = ZenColor.lilac, onPrimary = ZenColor.ink,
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
    val type = MaterialTheme.typography
    val zenType = remember(type) { zenTypography(type) }
    MaterialTheme(colorScheme = colors, typography = zenType, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
    }
}

/**
 * Type scale of the app. Titles are set in the phone's serif, which reads like a printed page.
 * Large numbers are light and thin, and everything small keeps the plain face for clear reading.
 */
private fun zenTypography(base: Typography): Typography = base.copy(
    // Numbers: the timer, the breath count and the minutes.
    displayLarge = base.displayLarge.copy(fontSize = 48.sp, lineHeight = 56.sp, fontWeight = FontWeight.Light),
    displayMedium = base.displayMedium.copy(fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.Light),
    // Words: page titles, session names and the thought of the day.
    displaySmall = base.displaySmall.copy(fontFamily = FontFamily.Serif, fontSize = 32.sp, lineHeight = 40.sp),
    headlineLarge = base.headlineLarge.copy(fontFamily = FontFamily.Serif, fontSize = 32.sp, lineHeight = 40.sp),
    headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.Serif, fontSize = 28.sp, lineHeight = 36.sp),
    headlineSmall = base.headlineSmall.copy(fontFamily = FontFamily.Serif, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = base.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
)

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
