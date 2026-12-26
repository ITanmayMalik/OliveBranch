// Material colour schemes: warm olive, gold and cream for the private area, and the unchanged cover schemes.
package com.olive.app.ui.shared

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

private val PrivateInk = Color(0xFF1F241C)
private val PrivateCream = Color(0xFFF1F4EE)

internal val oliveLightColors = lightColorScheme(
    primary = OliveDepth.petrol, onPrimary = Color.White,
    primaryContainer = OliveTint.Olive.lightSoft, onPrimaryContainer = PrivateInk,
    secondary = OliveDepth.mulberry, onSecondary = Color.White,
    secondaryContainer = OliveTint.Sky.lightSoft, onSecondaryContainer = PrivateInk,
    tertiary = OliveTint.Gold.lightSolid, onTertiary = Color.White,
    tertiaryContainer = OliveTint.Gold.lightSoft, onTertiaryContainer = PrivateInk,
    background = OliveDepth.mist, onBackground = PrivateInk,
    surface = OliveDepth.mist, onSurface = PrivateInk,
    surfaceVariant = Color(0xFFECEFE9), onSurfaceVariant = Color(0xFF51584B),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = OliveDepth.pearl, surfaceContainerHigh = Color(0xFFEEF1EB),
    surfaceContainerHighest = Color(0xFFE4E8E0), surfaceTint = OliveDepth.petrol,
    outline = Color(0xFF6C7466), outlineVariant = Color(0xFF717969),
    inverseSurface = Color(0xFF2B3020), inverseOnSurface = OliveDepth.mist, inversePrimary = OliveDepth.mint,
    error = OliveLight.OliveError, onError = Color.White,
    errorContainer = OliveLight.OliveErrorContainer, onErrorContainer = OliveLight.OliveError,
)

internal val oliveDarkColors = darkColorScheme(
    primary = OliveDepth.mint, onPrimary = Color(0xFF232D13),
    primaryContainer = OliveTint.Olive.darkSoft, onPrimaryContainer = PrivateCream,
    secondary = OliveTint.Sky.darkSolid, onSecondary = OliveDepth.charcoal,
    secondaryContainer = OliveTint.Sky.darkSoft, onSecondaryContainer = PrivateCream,
    tertiary = OliveTint.Gold.darkSolid, onTertiary = OliveDepth.charcoal,
    tertiaryContainer = Color(0xFF5A400C), onTertiaryContainer = PrivateCream,
    background = OliveDepth.charcoal, onBackground = PrivateCream,
    surface = OliveDepth.charcoal, onSurface = PrivateCream,
    surfaceVariant = Color(0xFF223A2A), onSurfaceVariant = Color(0xFFC2D2C5),
    surfaceContainerLowest = Color(0xFF0A140E), surfaceContainerLow = Color(0xFF142319),
    surfaceContainer = OliveDepth.slate, surfaceContainerHigh = Color(0xFF1F3426),
    surfaceContainerHighest = Color(0xFF284231), surfaceTint = OliveDepth.mint,
    outline = Color(0xFF9DB3A2), outlineVariant = Color(0xFF8FA695),
    inverseSurface = PrivateCream, inverseOnSurface = OliveDepth.charcoal, inversePrimary = OliveDepth.petrol,
    error = Color(0xFFFFB4AB), onError = Color(0xFF3B0B07),
    errorContainer = Color(0xFFA62A26), onErrorContainer = Color(0xFFFFDAD5),
)

// Covers never change with the private design, so every value here is fixed.
internal val coverLightColors = lightColorScheme(
    primary = OliveLight.OliveGreen, onPrimary = Color.White,
    primaryContainer = Color(0xFFDFF0E6), onPrimaryContainer = OliveLight.Ink,
    secondary = OliveLight.OliveGreen, onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6ECF3), onSecondaryContainer = OliveLight.Ink,
    tertiary = Color(0xFF8A4512), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEAD6), onTertiaryContainer = OliveLight.Ink,
    background = Color(0xFFF6F7F8), onBackground = OliveLight.Ink,
    surface = Color(0xFFF6F7F8), onSurface = OliveLight.Ink,
    surfaceVariant = Color(0xFFECEEF1), onSurfaceVariant = OliveLight.Muted,
    surfaceContainerLowest = Color.White, surfaceContainerLow = OliveLight.CardTintEnabled,
    surfaceContainer = OliveLight.WarmWhite, surfaceContainerHigh = OliveLight.LightSage,
    surfaceContainerHighest = OliveLight.PaleOlive, surfaceTint = OliveLight.OliveGreen,
    outline = OliveLight.OliveOutline, outlineVariant = Color(0xFF66727D),
    inverseSurface = Color(0xFF1D2226), inverseOnSurface = Color(0xFFF6F7F8), inversePrimary = Color(0xFF7FD6A4),
    error = OliveLight.OliveError, onError = Color.White,
    errorContainer = OliveLight.OliveErrorContainer, onErrorContainer = OliveLight.OliveError,
)

internal val coverDarkColors = darkColorScheme(
    primary = Color(0xFF7FD6A4), onPrimary = Color(0xFF111315),
    primaryContainer = Color(0xFF1D2B24), onPrimaryContainer = Color(0xFFEDF3ED),
    secondary = Color(0xFFB3C7DC), onSecondary = Color(0xFF111315),
    secondaryContainer = Color(0xFF232C35), onSecondaryContainer = Color(0xFFEDF3ED),
    tertiary = Color(0xFFFFB98A), onTertiary = Color(0xFF111315),
    tertiaryContainer = Color(0xFF33261A), onTertiaryContainer = Color(0xFFEDF3ED),
    background = Color(0xFF121416), onBackground = Color(0xFFEDF3ED),
    surface = Color(0xFF121416), onSurface = Color(0xFFEDF3ED),
    surfaceVariant = Color(0xFF22262A), onSurfaceVariant = Color(0xFFC7D1C9),
    surfaceContainerLowest = Color(0xFF121315), surfaceContainerLow = Color(0xFF191E19),
    surfaceContainer = Color(0xFF1C211C), surfaceContainerHigh = Color(0xFF232A23),
    surfaceContainerHighest = Color(0xFF2B332B), surfaceTint = Color(0xFF7FD6A4),
    outline = Color(0xFFA5B0B9), outlineVariant = Color(0xFF8D99A3),
    inverseSurface = Color(0xFFEDF3ED), inverseOnSurface = Color(0xFF111315), inversePrimary = OliveLight.OliveGreen,
    error = Color(0xFFFFB4AB), onError = Color(0xFF3B0B07),
    errorContainer = Color(0xFF4C1F1C), onErrorContainer = Color(0xFFFFDAD5),
)
