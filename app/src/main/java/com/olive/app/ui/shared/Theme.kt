package com.olive.app.ui.shared

import android.content.res.Resources
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.olive.app.BuildConfig
import com.olive.app.R
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance

/**
 * Rounds card corners with a smooth join between the curve and each straight edge.
 *
 * @param radius The corner radius in density-independent pixels.
 * @return A shape that uses the supplied corner radius with smooth joins.
 */
internal fun oliveCorners(radius: Dp): CornerBasedShape {
    val corner = CornerSize(radius)
    return OliveCorners(corner, corner, corner, corner)
}

internal val OlivePill: CornerBasedShape = CornerSize(50).let { OliveCorners(it, it, it, it) }

private class OliveCorners(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
) : CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {
    /**
     * Creates a copy of this shape with the specified corner sizes.
     *
     * @param topStart The corner size at the logical start of the top edge.
     * @param topEnd The corner size at the logical end of the top edge.
     * @param bottomEnd The corner size at the logical end of the bottom edge.
     * @param bottomStart The corner size at the logical start of the bottom edge.
     * @return A new shape with the specified corner sizes.
     */
    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize,
    ): CornerBasedShape = OliveCorners(topStart, topEnd, bottomEnd, bottomStart)

    /**
     * Creates an [Outline] of this shape for the given size and corner radii.
     *
     * @param size The size of the available drawing area in pixels.
     * @param topStart The corner size at the logical start of the top edge.
     * @param topEnd The corner size at the logical end of the top edge.
     * @param bottomEnd The corner size at the logical end of the bottom edge.
     * @param bottomStart The corner size at the logical start of the bottom edge.
     * @param layoutDirection The direction used to resolve logical start and end corners.
     * @return The outline for the resolved size and layout direction.
     */
    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        if (topStart + topEnd + bottomEnd + bottomStart == 0f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        }
        val limit = minOf(size.width, size.height) / 2f
        val ltr = layoutDirection == LayoutDirection.Ltr
        val tl = (if (ltr) topStart else topEnd).coerceAtMost(limit)
        val tr = (if (ltr) topEnd else topStart).coerceAtMost(limit)
        val br = (if (ltr) bottomEnd else bottomStart).coerceAtMost(limit)
        val bl = (if (ltr) bottomStart else bottomEnd).coerceAtMost(limit)
        val w = size.width
        val h = size.height
        return Outline.Generic(Path().apply {
            moveTo(tl, 0f)
            lineTo(w - tr, 0f)
            cubicTo(w - .64f * tr, 0f, w - .32f * tr, 0f, w - .16f * tr, .16f * tr)
            cubicTo(w, .32f * tr, w, .64f * tr, w, tr)
            lineTo(w, h - br)
            cubicTo(w, h - .64f * br, w, h - .32f * br, w - .16f * br, h - .16f * br)
            cubicTo(w - .32f * br, h, w - .64f * br, h, w - br, h)
            lineTo(bl, h)
            cubicTo(.64f * bl, h, .32f * bl, h, .16f * bl, h - .16f * bl)
            cubicTo(0f, h - .32f * bl, 0f, h - .64f * bl, 0f, h - bl)
            lineTo(0f, tl)
            cubicTo(0f, .64f * tl, 0f, .32f * tl, .16f * tl, .16f * tl)
            cubicTo(.32f * tl, 0f, .64f * tl, 0f, tl, 0f)
            close()
        })
    }
}

// Olive branch splash and unlock canvas illustration palette.
internal val BranchBarkDark = Color(0xFF5D4037)
internal val BranchBarkMid = Color(0xFF6B583E)
internal val BranchBarkLight = Color(0xFF7A6B48)
internal val LeafRippleOlive = Color(0xFF6B8E23)
internal val LeafBodyDark = Color(0xFF556B2F)
internal val LeafBodyMid = Color(0xFF6E8B3D)
internal val LeafBodyLight = Color(0xFF8F9E6D)
internal val LeafShadowTint = Color(0x66334411)
internal val FruitHighlight = Color(0xFF7A933B)
internal val FruitMid = Color(0xFF4A6223)
internal val FruitShadow = Color(0xFF2C3E14)

private val materialType = Typography()

/**
 * Builds one step of the type scale.
 *
 * @param tracking Letter spacing relative to the font size, so it scales with the text.
 */
private fun TextStyle.step(size: Int, line: Int, weight: FontWeight, tracking: Float, title: Boolean): TextStyle = copy(
    fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.em,
    lineBreak = if (title) LineBreak.Heading else lineBreak, fontFeatureSettings = "tnum",
)

/**
 * Builds the app type scale. Large titles are tight and bold, and nothing is smaller than 14sp.
 *
 * @param joinedScript Whether to drop letter spacing, which would pull joined Arabic letters apart.
 */
private fun oliveTypography(joinedScript: Boolean): Typography {
    val tight = if (joinedScript) 0f else 1f
    return materialType.copy(
        displayLarge = materialType.displayLarge.step(48, 54, FontWeight.Bold, -0.02f * tight, title = true),
        displayMedium = materialType.displayMedium.step(40, 46, FontWeight.Bold, -0.02f * tight, title = true),
        displaySmall = materialType.displaySmall.step(34, 41, FontWeight.Bold, -0.018f * tight, title = true),
        headlineLarge = materialType.headlineLarge.step(30, 37, FontWeight.Bold, -0.015f * tight, title = true),
        headlineMedium = materialType.headlineMedium.step(26, 32, FontWeight.Bold, -0.012f * tight, title = true),
        headlineSmall = materialType.headlineSmall.step(22, 28, FontWeight.SemiBold, -0.01f * tight, title = true),
        titleLarge = materialType.titleLarge.step(20, 26, FontWeight.SemiBold, -0.008f * tight, title = true),
        titleMedium = materialType.titleMedium.step(17, 22, FontWeight.SemiBold, -0.004f * tight, title = true),
        titleSmall = materialType.titleSmall.step(15, 20, FontWeight.SemiBold, 0f, title = true),
        bodyLarge = materialType.bodyLarge.step(16, 23, FontWeight.Normal, 0f, title = false),
        bodyMedium = materialType.bodyMedium.step(15, 21, FontWeight.Normal, 0f, title = false),
        bodySmall = materialType.bodySmall.step(14, 20, FontWeight.Normal, 0f, title = false),
        labelLarge = materialType.labelLarge.step(15, 20, FontWeight.SemiBold, 0f, title = false),
        labelMedium = materialType.labelMedium.step(14, 19, FontWeight.Medium, 0f, title = false),
        labelSmall = materialType.labelSmall.step(14, 19, FontWeight.Medium, 0f, title = false),
    )
}

internal val OliveTypography = oliveTypography(joinedScript = false)
private val oliveJoinedTypography = oliveTypography(joinedScript = true)

// Covers keep their own type and corners so the private design never shows through them.
private val coverTypography = materialType.copy(
    displayLarge = materialType.displayLarge.copy(lineBreak = LineBreak.Heading, fontFeatureSettings = "tnum"),
    displayMedium = materialType.displayMedium.copy(lineBreak = LineBreak.Heading, fontFeatureSettings = "tnum"),
    displaySmall = materialType.displaySmall.copy(lineBreak = LineBreak.Heading, fontFeatureSettings = "tnum"),
    headlineLarge = materialType.headlineLarge.copy(lineBreak = LineBreak.Heading, fontFeatureSettings = "tnum"),
    headlineMedium = materialType.headlineMedium.copy(lineBreak = LineBreak.Heading, fontFeatureSettings = "tnum"),
    headlineSmall = materialType.headlineSmall.copy(lineBreak = LineBreak.Heading, fontFeatureSettings = "tnum"),
    titleLarge = materialType.titleLarge.copy(lineBreak = LineBreak.Heading),
    labelLarge = materialType.labelLarge.copy(fontFeatureSettings = "tnum"),
    bodySmall = materialType.bodySmall.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = materialType.labelMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum"),
    labelSmall = materialType.labelSmall.copy(
        fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum",
    ),
)

private val oliveShapes = Shapes(
    extraSmall = oliveCorners(12.dp),
    small = oliveCorners(16.dp),
    medium = oliveCorners(20.dp),
    large = oliveCorners(26.dp),
    extraLarge = oliveCorners(32.dp),
)

private val coverShapes = Shapes(
    small = oliveCorners(12.dp),
    medium = oliveCorners(16.dp),
    large = oliveCorners(22.dp),
    extraLarge = oliveCorners(32.dp),
)

internal object OliveLight {
// Core Olive brand and surface palette used across covers and the private Safe App.
    val OliveGreen = Color(0xFF385038)
    val Ink = Color(0xFF1D2820)
    val Cream = Color(0xFFF7F8F5)
    val Muted = Color(0xFF37473B)
    val Paper = Color.White
    val PaleOlive = Color(0xFFE7EFE5)
    val WarmWhite = Color(0xFFF0F3ED)
    val LightSage = Color(0xFFDDE8DA)
    val SageGreen = Color(0xFFCDE0C8)
    val SoftGray = Color(0xFFD5DBD2)
    val OliveOutline = Color(0xFF5D6B5F)
    val OliveDivider = Color(0xFF667468)
    val OliveDarkDivider = Color(0xFF869A7D)
    val OliveError = Color(0xFF7A221E)
    val OliveErrorContainer = Color(0xFFFFE8E5)
    val DarkOlive = Color(0xFF314B28)
    val DarkSageSurface = Color(0xFF40563A)
    val MossGreen = Color(0xFF55622C)
    val OliveBrown = Color(0xFF5B611F)

// Scrollbar track and thumb colors for scrollable lists and grids.
    val ScrollTrack = Color(0x24354E2C)
    val ScrollThumb = Color(0xB3354E2C)

// Olive Fitness cover and nutrition/activity chart palette.
    val FitnessBackground = Color(0xFFF6FAF1)
    val FitnessSurface = Paper
    val FitnessAccent = OliveGreen
    val FitnessText = Ink
    val FitnessSubtle = Muted
    val FitnessHeroEnd = Color(0xFF425A36)
    val FitnessWarmCard = Color(0xFFF1F3E9)
    val FitnessDarkCard = Color(0xFF263722)
    val FitnessStopRed = Color(0xFF8A453E)
    val DistanceGreen = Color(0xFF426230)
    val BurnedOrange = Color(0xFF56640F)
    val EatenBrown = Color(0xFF48633A)
    val ProteinGreen = Color(0xFF45613C)
    val ProteinLime = Color(0xFFA7CA65)
    val CarbohydrateGold = Color(0xFF5C6212)
    val CarbohydrateBlue = Color(0xFF8FD0A8)
    val FatPlum = Color(0xFF2C6650)
    val FatPlumLight = Color(0xFFA6D9BF)

// Messaging, friend list, and voice call screen palette.
    val ChatPageBackground = Color(0xFFF3F8EE)
    val ChatIncomingBubble = Color(0xFFEEF1E8)
    val ChatSentBubble = OliveLight.OliveGreen
    val ChatBorder = OliveDivider
    val ChatDangerRed = Color(0xFF92362F)
    val OnlineIndicatorGreen = Color(0xFF5FD68E)
    val SoftCardSurface = Color(0xFFF3F6F0)
    val WarmBannerYellow = Color(0xFFF2F7DA)
    val CallBackground = Color(0xFF172219)
    val CallControlBackground = Color(0xFF2B382D)
    val CallGreen = Color(0xFF4C7B40)
    val CallRed = Color(0xFFA6322E)
    val CameraControlScrim = CallBackground.copy(alpha = .88f)

// Dashboard cards, badges, and private note surfaces.
    val CardTintEnabled = Color(0xFFE7EEE0)
    val CardSoftMint = Color(0xFFF0F4EC)
    val IconBadgeEnabled = Color(0xFFDDE7D6)
    val NotePaperCream = Color(0xFFFFFDF4)
    val IncidentPaper = Color(0xFFEBF1D3)
    val IncidentAccent = Color(0xFF3F4C17)
    val NoteTagMint = Color(0xFFE7EDE2)
    val NoteMutedSurface = Color(0xFFF0F5EB)

}

internal val LocalOliveDark = staticCompositionLocalOf { false }

/** True while a cover app is drawn, so covers keep the look they had before the private redesign. */
internal val LocalOliveCover = staticCompositionLocalOf { false }

private val CoverCream = Color(0xFFF6FAF1)
private val CoverCharcoal = Color(0xFF131713)

internal val OliveGreen = OliveLight.OliveGreen
internal val Ink: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFEDF3ED) else OliveLight.Ink
internal val Cream: Color
    @Composable get() = when {
        LocalOliveCover.current -> if (LocalOliveDark.current) CoverCharcoal else CoverCream
        LocalOliveDark.current -> OliveDepth.charcoal
        else -> OliveDepth.mist
    }
internal val Muted: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFC7D1C9) else OliveLight.Muted
internal val Paper = OliveLight.Paper
internal val ElevatedPaper: Color
    @Composable get() = when {
        !LocalOliveDark.current -> OliveLight.Paper
        LocalOliveCover.current -> Color(0xFF1C211C)
        else -> OliveDepth.slate
    }
internal val RaisedPaper: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF232723) else OliveLight.Paper
internal val PaleOlive: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF222A21) else Color(0xFFE4EEDB)
internal val WarmWhite: Color
    @Composable get() = if (LocalOliveDark.current) OliveDepth.slate else Color(0xFFF6F9F2)
internal val LightSage: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF252D24) else Color(0xFFEBEFE2)
internal val SageGreen: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF283326) else Color(0xFFD9E6CF)
internal val SoftGray: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF3E443D) else Color(0xFFCBD8C4)
internal val OliveOutline: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFA5B4A1) else OliveLight.OliveOutline
internal val OliveDivider: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF8E9D8A) else OliveLight.OliveDivider
internal val OliveDarkDivider = OliveLight.OliveDarkDivider
// Decorative separators only. Control outlines need the stronger OliveOutline.
internal val OliveHairline: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF2C312B) else Color(0xFFD6E1CF)
internal val OliveTrack: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF191D19) else Color(0xFFDDE7D6)
/** Unfilled part of rings and progress bars. */
internal val OliveProgressTrack: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF394238) else Color(0xFFD3E2C8)
internal val OliveSegmentThumb: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF283626) else OliveLight.Paper
internal val OliveHeroStart: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF1F271E) else Color(0xFFEAF0E2)
internal val OliveHeroEnd: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF1F271E) else Color(0xFFEAF0E2)
internal val OliveError: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFFFB4AB) else OliveLight.OliveError
// Used as foreground on camera/call/sent-message dark surfaces. Material errorContainer has its own dark role.
internal val OliveErrorContainer = OliveLight.OliveErrorContainer
internal val DarkOlive: Color
    @Composable get() = if (LocalOliveDark.current) OliveDepth.mint else OliveLight.DarkOlive
internal val DarkSageSurface = OliveLight.DarkSageSurface
internal val MossGreen: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFB0C876) else OliveLight.MossGreen
internal val OliveBrown: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFCBD58F) else OliveLight.OliveBrown
internal val ScrollTrack: Color
    @Composable get() = if (LocalOliveDark.current) Color(0x28EDF1EB) else OliveLight.ScrollTrack
internal val ScrollThumb: Color
    @Composable get() = if (LocalOliveDark.current) Color(0x99ADD499) else OliveLight.ScrollThumb
internal val FitnessBackground: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF131713) else OliveLight.FitnessBackground
internal val FitnessSurface: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF1C211C) else OliveLight.FitnessSurface
internal val FitnessAccent: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFB4D5A1) else OliveLight.FitnessAccent
internal val FitnessText: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFECEDEE) else OliveLight.FitnessText
internal val FitnessSubtle: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFCDD0D4) else OliveLight.FitnessSubtle
internal val FitnessHeroEnd = OliveLight.FitnessHeroEnd
internal val FitnessWarmCard: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF232A23) else OliveLight.FitnessWarmCard
internal val FitnessDarkCard = OliveLight.FitnessDarkCard
internal val FitnessStopRed = OliveLight.FitnessStopRed
internal val DistanceGreen: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFB4D5A1) else OliveLight.DistanceGreen
internal val BurnedOrange: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFD3DC8C) else OliveLight.BurnedOrange
internal val EatenBrown: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFA5DCB8) else OliveLight.EatenBrown
internal val ProteinGreen: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFB4D5A1) else OliveLight.ProteinGreen
internal val ProteinLime = OliveLight.ProteinLime
internal val CarbohydrateGold: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFDDE59A) else OliveLight.CarbohydrateGold
internal val CarbohydrateBlue = OliveLight.CarbohydrateBlue
internal val FatPlum: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF9FD8BE) else OliveLight.FatPlum
internal val FatPlumLight = OliveLight.FatPlumLight
internal val ChatPageBackground: Color
    @Composable get() = if (LocalOliveDark.current) OliveDepth.charcoal else OliveLight.ChatPageBackground
internal val ChatIncomingBubble: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF232A23) else OliveLight.ChatIncomingBubble
internal val ChatSentBubble = OliveLight.ChatSentBubble
internal val ChatBorder: Color
    @Composable get() = OliveDivider
internal val ChatDangerRed: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFFFB4AB) else OliveLight.ChatDangerRed
internal val OnlineIndicatorGreen = OliveLight.OnlineIndicatorGreen
internal val SoftCardSurface: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF1C211C) else OliveLight.SoftCardSurface
internal val WarmBannerYellow: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF272E26) else OliveLight.WarmBannerYellow
internal val CallBackground = OliveLight.CallBackground
internal val CallControlBackground = OliveLight.CallControlBackground
internal val CallGreen = OliveLight.CallGreen
internal val CallRed = OliveLight.CallRed
internal val CameraControlScrim = OliveLight.CameraControlScrim
internal val CardTintEnabled: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF232A23) else OliveLight.CardTintEnabled
internal val CardSoftMint: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF1C211C) else OliveLight.CardSoftMint
internal val IconBadgeEnabled: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF2F3A2E) else OliveLight.IconBadgeEnabled
internal val NotePaperCream: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF1A2219) else OliveLight.NotePaperCream
internal val IncidentPaper: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF272E26) else OliveLight.IncidentPaper
internal val IncidentAccent: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFD6DF9E) else OliveLight.IncidentAccent
internal val NoteTagMint: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF222622) else OliveLight.NoteTagMint
internal val NoteMutedSurface: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF222622) else OliveLight.NoteMutedSurface

internal val oliveLightColors = lightColorScheme(
    primary = OliveDepth.petrol, onPrimary = Paper,
    primaryContainer = Color(0xFFE4EEDB), onPrimaryContainer = OliveLight.Ink,
    secondary = OliveDepth.mulberry, onSecondary = Paper,
    secondaryContainer = Color(0xFFE3EDC8), onSecondaryContainer = OliveLight.Ink,
    tertiary = Color(0xFF2A6B50), onTertiary = Paper,
    tertiaryContainer = Color(0xFFDCEFE3), onTertiaryContainer = OliveLight.Ink,
    background = OliveDepth.mist, onBackground = OliveLight.Ink,
    surface = OliveDepth.mist, onSurface = OliveLight.Ink,
    surfaceVariant = Color(0xFFE3EBDC), onSurfaceVariant = OliveLight.Muted,
    surfaceContainerLowest = Paper, surfaceContainerLow = Color(0xFFF6F9F2),
    surfaceContainer = Paper, surfaceContainerHigh = Color(0xFFE6EEDF),
    surfaceContainerHighest = Color(0xFFDDE7D6), surfaceTint = OliveDepth.petrol,
    outline = OliveLight.OliveOutline, outlineVariant = Color(0xFF5B695D),
    inverseSurface = Color(0xFF1B241A), inverseOnSurface = Color(0xFFF6F4EE), inversePrimary = Color(0xFFA8D68C),
    error = OliveLight.OliveError, onError = Paper,
    errorContainer = OliveLight.OliveErrorContainer, onErrorContainer = OliveLight.OliveError,
)

internal val oliveDarkColors = androidx.compose.material3.darkColorScheme(
    primary = OliveDepth.mint, onPrimary = OliveDepth.charcoal,
    primaryContainer = Color(0xFF202B1F), onPrimaryContainer = Color(0xFFEDF3ED),
    secondary = Color(0xFFC5D99A), onSecondary = OliveDepth.charcoal,
    secondaryContainer = Color(0xFF27321D), onSecondaryContainer = Color(0xFFEDF3ED),
    tertiary = Color(0xFF9FD8BE), onTertiary = OliveDepth.charcoal,
    tertiaryContainer = Color(0xFF1B2B24), onTertiaryContainer = Color(0xFFEDF3ED),
    background = OliveDepth.charcoal, onBackground = Color(0xFFEDF3ED),
    surface = OliveDepth.charcoal, onSurface = Color(0xFFEDF3ED),
    surfaceVariant = Color(0xFF222622), onSurfaceVariant = Color(0xFFC7D1C9),
    surfaceContainerLowest = Color(0xFF0C0E0C), surfaceContainerLow = Color(0xFF161916),
    surfaceContainer = OliveDepth.slate, surfaceContainerHigh = Color(0xFF222622),
    surfaceContainerHighest = Color(0xFF292C29), surfaceTint = OliveDepth.mint,
    outline = Color(0xFFA5B4A1), outlineVariant = Color(0xFF8E9D8A),
    inverseSurface = Color(0xFFEDF3ED), inverseOnSurface = OliveDepth.charcoal, inversePrimary = OliveDepth.petrol,
    error = Color(0xFFFFB4AB), onError = Color(0xFF3B0B07),
    errorContainer = Color(0xFF4C1F1C), onErrorContainer = Color(0xFFFFDAD5),
)

private val coverLightColors = oliveLightColors.copy(
    primary = OliveLight.OliveGreen, secondary = OliveLight.OliveGreen,
    background = CoverCream, surface = CoverCream, inverseOnSurface = CoverCream,
    surfaceContainerLow = OliveLight.CardTintEnabled, surfaceContainer = OliveLight.WarmWhite,
    surfaceContainerHigh = OliveLight.LightSage, surfaceContainerHighest = OliveLight.PaleOlive,
)

private val coverDarkColors = oliveDarkColors.copy(
    background = CoverCharcoal, surface = CoverCharcoal,
    surfaceContainerLowest = Color(0xFF121315), surfaceContainerLow = Color(0xFF191E19),
    surfaceContainer = Color(0xFF1C211C), surfaceContainerHigh = Color(0xFF232A23),
    surfaceContainerHighest = Color(0xFF2B332B),
)

/**
 * Applies the Olive Material theme and minimum touch target size to the supplied content.
 *
 * @param content Composable content lambda rendered inside this container.
 */
@Composable
internal fun OliveTheme(content: @Composable () -> Unit) {
    val mode = rememberAppearanceMode()
    val dark = mode.isDark(androidx.compose.foundation.isSystemInDarkTheme())
    val cover = LocalOliveCover.current
    val colors = when {
        cover -> if (dark) coverDarkColors else coverLightColors
        dark -> oliveDarkColors
        else -> oliveLightColors
    }
    val typography = when {
        cover -> coverTypography
        LocalLayoutDirection.current == LayoutDirection.Rtl -> oliveJoinedTypography
        else -> OliveTypography
    }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp, LocalOliveDark provides dark) {
        MaterialTheme(colorScheme = colors, typography = typography, shapes = if (cover) coverShapes else oliveShapes) {
            CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
        }
    }
}

/**
 * Draws a cover app with its own colours, type, and corners instead of the private design.
 *
 * @param content The cover to render.
 */
@Composable
internal fun OliveCoverDesign(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOliveCover provides true) { OliveTheme(content) }
}

/**
 * Moves the artwork on press while leaving the layout and touch bounds in place.
 *
 * @receiver The modifier chain to extend.
 * @param source The interaction source whose press events are observed.
 * @param enabled Whether to show press feedback.
 * @param depth The distance the component moves while pressed.
 * @return The modifier chain with press feedback added when enabled.
 */
@Composable
internal fun Modifier.olivePress(
    source: MutableInteractionSource,
    enabled: Boolean = true,
    depth: Float = .035f,
): Modifier {
    if (!enabled || !isMotionEnabled(androidx.compose.ui.platform.LocalContext.current)) return this

    val touchSource = remember { MutableInteractionSource() }
    val touchPressed = rememberOlivePressFeedback(touchSource)
    val controlPressed = rememberOlivePressFeedback(source)
    val pressed = touchPressed.value || controlPressed.value
    val movement = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        // Settles within a quarter second, with one small overshoot.
        animationSpec = if (pressed) snap() else spring(dampingRatio = .6f, stiffness = 800f),
        label = "Olive press",
    )

    // Listen on the initial pass so scrolling containers can still delay or cancel the actual click.
    return pointerInput(touchSource) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val press = PressInteraction.Press(down.position)
            touchSource.tryEmit(press)
            var released = false
            try {
                released = waitForUpOrCancellation(PointerEventPass.Initial) != null
            } finally {
                touchSource.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
            }
        }
    }.drawWithContent {
        val amount = if (touchPressed.value || controlPressed.value) 1f else movement.value
        if (amount == 0f) {
            drawContent()
        } else {
            translate(top = 1.dp.toPx() * amount) {
                val factor = 1f - depth * amount
                scale(factor, factor) { this@drawWithContent.drawContent() }
            }
        }
    }
}

/**
 * Keeps a quick tap visible for a few frames, even when down and up arrive together.
 *
 * @param source The interaction source whose press events are observed.
 * @return Observable state indicating whether the pressed visual should be shown.
 */
@Composable
private fun rememberOlivePressFeedback(source: MutableInteractionSource): State<Boolean> {
    val pressed = remember(source) { mutableStateOf(false) }
    LaunchedEffect(source) {
        source.interactions.filterIsInstance<PressInteraction>().collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> pressed.value = true
                is PressInteraction.Release -> {
                    delay(55)
                    pressed.value = false
                }
                is PressInteraction.Cancel -> pressed.value = false
            }
        }
    }
    return pressed
}

/**
 * Remembers a mutable interaction source or falls back to an existing instance.
 *
 * @param source Optional supplied interaction source.
 * @return The resolved mutable interaction source.
 */
@Composable
internal fun rememberOliveInteraction(source: MutableInteractionSource? = null): MutableInteractionSource =
    source ?: remember { MutableInteractionSource() }

/**
 * Tracks the current destination only. Canceling the gesture leaves its navigation state intact.
 *
 * @param enabled Whether this destination handles the system back gesture.
 * @param preview Whether to update the visual preview during the back gesture.
 * @param onBack Runs after the back gesture completes.
 * @return Observable progress of the predictive-back gesture.
 */
@Composable
internal fun rememberOliveBack(
    enabled: Boolean = true,
    preview: Boolean = true,
    onBack: () -> Unit,
): State<Float> {
    val progress = remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { if (preview) progress.floatValue = it.progress }
            onBack()
        } finally {
            progress.floatValue = 0f
        }
    }
    return progress
}

/**
 * Provides movement without exposing the content behind this destination.
 *
 * @receiver The modifier chain to extend.
 * @param progress The current progress of the back gesture.
 * @return The modifier chain with the back-gesture visual effect applied.
 */
internal fun Modifier.oliveBackPreview(progress: State<Float>): Modifier = graphicsLayer {
    val scale = 1f - progress.value * 0.045f
    scaleX = scale
    scaleY = scale
}

/**
 * Animates the arriving destination without retaining a second copy of outgoing content.
 *
 * @param route The route identity used to restart the entrance animation.
 * @param back The predictive-back progress used to draw the route preview.
 * @param content The composable content to render inside the component.
 */
@Composable
internal fun OliveRouteEntrance(route: Any, back: State<Float>, content: @Composable () -> Unit) {
    val opacity = remember(route) { Animatable(0f) }
    LaunchedEffect(opacity) { opacity.animateTo(1f, tween(160)) }
    Box(Modifier.fillMaxSize().oliveBackPreview(back).graphicsLayer { alpha = opacity.value }) {
        content()
    }
}

internal val LocalOliveUndo = staticCompositionLocalOf<(String, () -> Unit) -> Unit> { { _, _ -> } }

/**
 * Offers one undo action for the current account and destination.
 *
 * @param scopeKey The value used to reset state when the scope changes.
 * @param enabled Whether the undo affordance can be shown.
 * @param bottomClearance The space reserved below the content for inset or overlay controls.
 * @param content The composable content to render inside the component.
 */
@Composable
internal fun OliveUndoOverlay(
    scopeKey: Any?,
    enabled: Boolean,
    bottomClearance: Dp = 12.dp,
    content: @Composable () -> Unit,
) {
    val host = remember(scopeKey) { SnackbarHostState() }
    val actionLabel = stringResource(R.string.undo_action)
    var pending by remember(scopeKey) { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    LaunchedEffect(scopeKey, pending, enabled) {
        val action = pending ?: return@LaunchedEffect
        if (enabled && host.showSnackbar(
                action.first, actionLabel, withDismissAction = true, duration = SnackbarDuration.Long,
            ) == SnackbarResult.ActionPerformed
        ) action.second()
        pending = null
    }
    CompositionLocalProvider(LocalOliveUndo provides { message, action ->
        if (enabled) pending = message to action
    }) {
        Box(Modifier.fillMaxSize()) {
            content()
            if (enabled) SnackbarHost(
                host,
                Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 12.dp, end = 12.dp, bottom = bottomClearance),
            )
        }
    }
}

internal object OlivePrivateLayout {
    val ScreenPadding = 16.dp
    val SectionSpacing = 20.dp
    val GroupShape = oliveCorners(16.dp)
    val HeaderActionSize = 48.dp
    val FloatingActionClearance = 84.dp
}

/**
 * Inherits the active feature palette and shared type scale.
 *
 * @param content Composable content lambda rendered inside this container.
 */
@Composable
internal fun OlivePrivateDesign(content: @Composable () -> Unit) {
    content()
}

/**
 * Displays the floating control that lets the user leave the private area.
 *
 * @param onClick Callback invoked when the control is activated.
 * @param modifier Compose modifier applied to the root layout.
 * @param compact Whether the layout should render in compact phone sizing.
 */
@Composable
internal fun FloatingQuickExit(onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val label = stringResource(R.string.a11y_quick_exit)
    val shape = OlivePill
    val source = rememberOliveInteraction()
    val dark = LocalOliveDark.current
    ExtendedFloatingActionButton(
        onClick = onClick,
        modifier = modifier.olivePress(source).oliveGloss(shape).border(1.5.dp, OliveDepth.mint.copy(alpha = .6f), shape)
            .walkthroughTarget("quick_exit")
            .testTag("quick_exit").semantics { contentDescription = label },
        expanded = !compact,
        shape = shape,
        interactionSource = source,
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 10.dp, pressedElevation = 4.dp),
        containerColor = if (dark) Color(0xFF2A422B) else OliveGreen,
        contentColor = Paper,
        icon = { Icon(Icons.AutoMirrored.Outlined.ExitToApp, contentDescription = null) },
        text = { Text(stringResource(R.string.quick_exit), Modifier.clearAndSetSemantics {}) },
    )
}

/**
 * Renders the app version footer composable.
 */
@Composable
internal fun AppVersionFooter() {
    Text(
        stringResource(R.string.app_update_version, BuildConfig.VERSION_NAME),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/**
 * Reads the first Android system language, even when Olive has no matching strings.
 *
 * @return The first Android system locale, or the default locale if the list is empty.
 */
@Composable
internal fun systemLocale(): Locale = remember(LocalConfiguration.current) {
    Resources.getSystem().configuration.locales[0] ?: Locale.getDefault()
}

/** Disabled fields remain readable. The disabled state is conveyed by their surface and semantics. */
@Composable
internal fun oliveTextFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedBorderColor = if (LocalOliveCover.current) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant,
    unfocusedContainerColor = if (LocalOliveCover.current) Color.Transparent else ElevatedPaper,
    focusedContainerColor = if (LocalOliveCover.current) Color.Transparent else ElevatedPaper,
    errorContainerColor = if (LocalOliveCover.current) Color.Transparent else ElevatedPaper,
    disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    disabledBorderColor = MaterialTheme.colorScheme.outline,
    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
)
