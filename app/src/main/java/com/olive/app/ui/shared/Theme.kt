package com.olive.app.ui.shared

import androidx.compose.ui.platform.LocalLocale
import android.content.res.Resources
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.lerp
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

/** Even half-circle ends for every tab, pill, chip and segmented control in the app. */
internal val OlivePill: CornerBasedShape = androidx.compose.foundation.shape.RoundedCornerShape(50)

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
 * Builds the app type scale: 14, 16, 18, 20, 24, 28, 32, 40 and 48, each on a 4-point line height. Large titles are tight and bold, and nothing is smaller than 14sp.
 *
 * @param joinedScript Whether to drop letter spacing, which would pull joined Arabic letters apart.
 */
private fun oliveTypography(joinedScript: Boolean): Typography {
    val tight = if (joinedScript) 0f else 1f
    return materialType.copy(
        displayLarge = materialType.displayLarge.step(48, 56, FontWeight.ExtraBold, -0.02f * tight, title = true),
        displayMedium = materialType.displayMedium.step(40, 48, FontWeight.ExtraBold, -0.02f * tight, title = true),
        displaySmall = materialType.displaySmall.step(32, 40, FontWeight.ExtraBold, -0.018f * tight, title = true),
        headlineLarge = materialType.headlineLarge.step(28, 36, FontWeight.ExtraBold, -0.015f * tight, title = true),
        headlineMedium = materialType.headlineMedium.step(24, 32, FontWeight.ExtraBold, -0.012f * tight, title = true),
        headlineSmall = materialType.headlineSmall.step(20, 28, FontWeight.ExtraBold, -0.01f * tight, title = true),
        titleLarge = materialType.titleLarge.step(20, 28, FontWeight.Bold, -0.008f * tight, title = true),
        titleMedium = materialType.titleMedium.step(18, 24, FontWeight.Bold, -0.004f * tight, title = true),
        titleSmall = materialType.titleSmall.step(16, 24, FontWeight.Bold, 0f, title = true),
        bodyLarge = materialType.bodyLarge.step(16, 24, FontWeight.Normal, 0f, title = false),
        bodyMedium = materialType.bodyMedium.step(14, 20, FontWeight.Normal, 0f, title = false),
        bodySmall = materialType.bodySmall.step(14, 20, FontWeight.Normal, 0f, title = false),
        labelLarge = materialType.labelLarge.step(16, 24, FontWeight.SemiBold, 0f, title = false),
        labelMedium = materialType.labelMedium.step(14, 20, FontWeight.Medium, 0f, title = false),
        labelSmall = materialType.labelSmall.step(14, 20, FontWeight.Medium, 0f, title = false),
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
    extraSmall = oliveCorners(10.dp),
    small = oliveCorners(14.dp),
    medium = oliveCorners(18.dp),
    large = oliveCorners(22.dp),
    extraLarge = oliveCorners(26.dp),
)

private val coverShapes = Shapes(
    small = oliveCorners(12.dp),
    medium = oliveCorners(16.dp),
    large = oliveCorners(22.dp),
    extraLarge = oliveCorners(32.dp),
)

internal object OliveLight {
// Fixed palette of the cover apps. The private area has its own colours, set in the getters below.
    val OliveGreen = Color(0xFF175438)
    val Ink = Color(0xFF16201B)
    val Cream = Color(0xFFF8F9FA)
    val Muted = Color(0xFF3B4650)
    val Paper = Color.White
    val PaleOlive = Color(0xFFEDF2EF)
    val WarmWhite = Color(0xFFF3F4F6)
    val LightSage = Color(0xFFE9ECEF)
    val SageGreen = Color(0xFFDCE8E1)
    val SoftGray = Color(0xFFD5D9DE)
    val OliveOutline = Color(0xFF5F6B75)
    val OliveDivider = Color(0xFF6A7681)
    val OliveDarkDivider = Color(0xFF8795A0)
    val OliveError = Color(0xFF8A1C1C)
    val OliveErrorContainer = Color(0xFFFFE8E5)
    val DarkOlive = Color(0xFF174D34)
    val DarkSageSurface = Color(0xFF2A4A3A)
    val MossGreen = Color(0xFF4A5A1C)
    val OliveBrown = Color(0xFF6B4A12)

// Scrollbar track and thumb colors for scrollable lists and grids.
    val ScrollTrack = Color(0x1F1C2430)
    val ScrollThumb = Color(0x8A4A5560)

// Olive Fitness cover and nutrition/activity chart palette.
    val FitnessBackground = Color(0xFFF6F7F8)
    val FitnessSurface = Paper
    val FitnessAccent = OliveGreen
    val FitnessText = Ink
    val FitnessSubtle = Muted
    val FitnessHeroEnd = Color(0xFF15573A)
    val FitnessWarmCard = Color(0xFFF3F4F6)
    val FitnessDarkCard = Color(0xFF17231D)
    val FitnessStopRed = Color(0xFF8A453E)
    val DistanceGreen = Color(0xFF1F5A99)
    val BurnedOrange = Color(0xFF8F3E0A)
    val EatenBrown = Color(0xFF6B3E8F)
    val ProteinGreen = Color(0xFF1F5A99)
    val ProteinLime = Color(0xFF6FB1F2)
    val CarbohydrateGold = Color(0xFF7A4B00)
    val CarbohydrateBlue = Color(0xFFF2B84B)
    val FatPlum = Color(0xFF93285C)
    val FatPlumLight = Color(0xFFF08DB8)

// Messaging, friend list, and voice call screen palette.
    val ChatPageBackground = Color(0xFFF6F7F8)
    val ChatIncomingBubble = Color(0xFFECEEF1)
    val ChatSentBubble = OliveLight.OliveGreen
    val ChatBorder = OliveDivider
    val ChatDangerRed = Color(0xFF92362F)
    val OnlineIndicatorGreen = Color(0xFF5FD68E)
    val SoftCardSurface = Color(0xFFF5F6F8)
    val WarmBannerYellow = Color(0xFFFFF4DB)
    val CallBackground = Color(0xFF131A17)
    val CallControlBackground = Color(0xFF27302C)
    val CallGreen = Color(0xFF2C7A4B)
    val CallRed = Color(0xFFA6322E)
    val CameraControlScrim = CallBackground.copy(alpha = .88f)

// Dashboard cards, badges, and private note surfaces.
    val CardTintEnabled = Color(0xFFEDF2EF)
    val CardSoftMint = Color(0xFFF5F6F8)
    val IconBadgeEnabled = Color(0xFFE3ECE7)
    val NotePaperCream = Color(0xFFF3FAF6)
    val IncidentPaper = Color(0xFFFFEEDC)
    val IncidentAccent = Color(0xFF7A3406)
    val NoteTagMint = Color(0xFFE3F0E9)
    val NoteMutedSurface = Color(0xFFF3F4F6)

}

internal val LocalOliveDark = staticCompositionLocalOf { false }

/** True while a cover app is drawn, so covers keep the look they had before the private redesign. */
internal val LocalOliveCover = staticCompositionLocalOf { false }


/** True inside a topic card, where a nested card takes the quieter page colour so its edge still shows. */
internal val LocalOliveInset = staticCompositionLocalOf { false }

/** One colour role: the private olive look, or the unchanged look of a cover app. */
@Composable
private fun tone(light: Color, dark: Color, coverLight: Color, coverDark: Color): Color = when {
    LocalOliveCover.current -> if (LocalOliveDark.current) coverDark else coverLight
    LocalOliveDark.current -> dark
    else -> light
}

internal val OliveGreen = OliveLight.OliveGreen
internal val Ink: Color
    @Composable get() = tone(Color(0xFF1F241C), Color(0xFFF1F4EE), coverLight = OliveLight.Ink, coverDark = Color(0xFFEDF3ED))
internal val Cream: Color
    @Composable get() = when {
        LocalOliveCover.current -> if (LocalOliveDark.current) coverDarkColors.background else coverLightColors.background
        LocalOliveDark.current -> OliveDepth.charcoal
        else -> OliveDepth.mist
    }
internal val Muted: Color
    @Composable get() = tone(Color(0xFF51584B), Color(0xFFC2D2C5), coverLight = OliveLight.Muted, coverDark = Color(0xFFC7D1C9))
internal val Paper = OliveLight.Paper
internal val ElevatedPaper: Color
    @Composable get() = when {
        LocalOliveCover.current -> if (LocalOliveDark.current) Color(0xFF1C211C) else OliveLight.Paper
        LocalOliveInset.current -> if (LocalOliveDark.current) Color(0xFF142319) else OliveDepth.mist
        LocalOliveDark.current -> OliveDepth.slate
        else -> OliveDepth.pearl
    }
internal val RaisedPaper: Color
    @Composable get() = tone(Color(0xFFFFFFFF), Color(0xFF223A2A), coverLight = OliveLight.Paper, coverDark = Color(0xFF232723))
internal val PaleOlive: Color
    @Composable get() = tone(Color(0xFFEBF1E5), Color(0xFF21382A), coverLight = Color(0xFFEAF1ED), coverDark = Color(0xFF20262A))
internal val WarmWhite: Color
    @Composable get() = tone(Color(0xFFFFFFFF), Color(0xFF1A2C20), coverLight = Color(0xFFF8F9FA), coverDark = Color(0xFF1B1E21))
internal val LightSage: Color
    @Composable get() = tone(Color(0xFFECEFE9), Color(0xFF223A2A), coverLight = Color(0xFFEEF0F2), coverDark = Color(0xFF23282B))
internal val SageGreen: Color
    @Composable get() = tone(Color(0xFFE0EBD6), Color(0xFF364F1D), coverLight = Color(0xFFDCE8E1), coverDark = Color(0xFF25302A))
internal val SoftGray: Color
    @Composable get() = tone(Color(0xFFD5DAD0), Color(0xFF3C5646), coverLight = Color(0xFFD0D5DA), coverDark = Color(0xFF3D4246))
internal val OliveOutline: Color
    @Composable get() = tone(Color(0xFF6C7466), Color(0xFF9DB3A2), coverLight = OliveLight.OliveOutline, coverDark = Color(0xFFA5B4A1))
internal val OliveDivider: Color
    @Composable get() = tone(Color(0xFF6C7466), Color(0xFF8CA392), coverLight = OliveLight.OliveDivider, coverDark = Color(0xFF8E9D8A))
internal val OliveDarkDivider = OliveLight.OliveDarkDivider
// Decorative separators only. Control outlines need the stronger OliveOutline.
internal val OliveHairline: Color
    @Composable get() = tone(Color(0xFFDDE2D9), Color(0xFF304838), coverLight = Color(0xFFDDE1E6), coverDark = Color(0xFF2E3337))
internal val OliveTrack: Color
    @Composable get() = tone(Color(0xFFECEFE9), Color(0xFF142319), coverLight = Color(0xFFE9ECEF), coverDark = Color(0xFF181B1D))
/** Unfilled part of rings and progress bars. */
internal val OliveProgressTrack: Color
    @Composable get() = tone(Color(0xFFDBE0D6), Color(0xFF3C5646), coverLight = Color(0xFFDFE4E8), coverDark = Color(0xFF383F44))
internal val OliveSegmentThumb: Color
    @Composable get() = tone(Color(0xFFFFFFFF), Color(0xFF364F1D), coverLight = OliveLight.Paper, coverDark = Color(0xFF26332C))
internal val OliveHeroStart: Color
    @Composable get() = tone(Color(0xFFFFFFFF), Color(0xFF1A2C20), coverLight = Color(0xFFEFF2F4), coverDark = Color(0xFF1E2427))
internal val OliveHeroEnd: Color
    @Composable get() = tone(Color(0xFFFFFFFF), Color(0xFF1A2C20), coverLight = Color(0xFFEFF2F4), coverDark = Color(0xFF1E2427))
internal val OliveError: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFFFB4AB) else OliveLight.OliveError
// Used as foreground on camera/call/sent-message dark surfaces. Material errorContainer has its own dark role.
internal val OliveErrorContainer = OliveLight.OliveErrorContainer
internal val DarkOlive: Color
    @Composable get() = tone(Color(0xFF3D4D29), Color(0xFFC4DE88), coverLight = OliveLight.DarkOlive, coverDark = OliveDepth.mint)
internal val DarkSageSurface = OliveLight.DarkSageSurface
internal val MossGreen: Color
    @Composable get() = tone(Color(0xFF4A5A1C), Color(0xFFC4DE88), coverLight = OliveLight.MossGreen, coverDark = Color(0xFFB0C876))
internal val OliveBrown: Color
    @Composable get() = tone(Color(0xFF6B4B2C), Color(0xFFD9BB97), coverLight = OliveLight.OliveBrown, coverDark = Color(0xFFCBD58F))
internal val ScrollTrack: Color
    @Composable get() = if (LocalOliveDark.current) Color(0x28EDF1EB) else OliveLight.ScrollTrack
internal val ScrollThumb: Color
    @Composable get() = when {
        !LocalOliveDark.current -> OliveLight.ScrollThumb
        LocalOliveCover.current -> MaterialTheme.colorScheme.primary.copy(alpha = .6f)
        else -> Color(0x99ADD499)
    }
internal val FitnessBackground: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF121416) else OliveLight.FitnessBackground
internal val FitnessSurface: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF1C1F22) else OliveLight.FitnessSurface
internal val FitnessAccent: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF7FD6A4) else OliveLight.FitnessAccent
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
    @Composable get() = if (LocalOliveDark.current) Color(0xFF93C5F5) else OliveLight.DistanceGreen
internal val BurnedOrange: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFFFB585) else OliveLight.BurnedOrange
internal val EatenBrown: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFD5B8F0) else OliveLight.EatenBrown
internal val ProteinGreen: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFF93C5F5) else OliveLight.ProteinGreen
internal val ProteinLime = OliveLight.ProteinLime
internal val CarbohydrateGold: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFF5CC78) else OliveLight.CarbohydrateGold
internal val CarbohydrateBlue = OliveLight.CarbohydrateBlue
internal val FatPlum: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFF5B0CF) else OliveLight.FatPlum
internal val FatPlumLight = OliveLight.FatPlumLight
internal val ChatPageBackground: Color
    @Composable get() = if (LocalOliveDark.current) OliveDepth.charcoal else OliveDepth.mist
internal val ChatIncomingBubble: Color
    @Composable get() = if (LocalOliveDark.current) OliveDepth.slate else Color(0xFFE9ECE6)
internal val ChatSentBubble = OliveDepth.petrol
internal val ChatBorder: Color
    @Composable get() = OliveDivider
internal val ChatDangerRed: Color
    @Composable get() = if (LocalOliveDark.current) Color(0xFFFFB4AB) else OliveLight.ChatDangerRed
internal val OnlineIndicatorGreen = OliveLight.OnlineIndicatorGreen
internal val SoftCardSurface: Color
    @Composable get() = tone(Color(0xFFFFFFFF), Color(0xFF223A2A), coverLight = OliveLight.SoftCardSurface, coverDark = Color(0xFF1C211C))
internal val WarmBannerYellow: Color
    @Composable get() = tone(Color(0xFFF6E8C4), Color(0xFF6B4A0C), coverLight = OliveLight.WarmBannerYellow, coverDark = Color(0xFF302A1C))
internal val CallBackground = Color(0xFF161A10)
internal val CallControlBackground = Color(0xFF2A2E22)
internal val CallGreen = OliveLight.CallGreen
internal val CallRed = OliveLight.CallRed
internal val CameraControlScrim = OliveLight.CameraControlScrim
internal val CardTintEnabled: Color
    @Composable get() = tone(Color(0xFFEBF1E5), Color(0xFF21382A), coverLight = OliveLight.CardTintEnabled, coverDark = Color(0xFF232A23))
internal val CardSoftMint: Color
    @Composable get() = tone(Color(0xFFFFFFFF), Color(0xFF223A2A), coverLight = OliveLight.CardSoftMint, coverDark = Color(0xFF1C211C))
internal val IconBadgeEnabled: Color
    @Composable get() = tone(Color(0xFFE0EBD6), Color(0xFF364F1D), coverLight = OliveLight.IconBadgeEnabled, coverDark = Color(0xFF2F3A2E))
internal val NotePaperCream: Color
    @Composable get() = tone(Color(0xFFFFFFFF), Color(0xFF1A2C20), coverLight = OliveLight.NotePaperCream, coverDark = Color(0xFF1A2520))
internal val IncidentPaper: Color
    @Composable get() = tone(Color(0xFFFBEBE1), Color(0xFF5A2F1C), coverLight = OliveLight.IncidentPaper, coverDark = Color(0xFF33261A))
internal val IncidentAccent: Color
    @Composable get() = tone(Color(0xFF7E3B1E), Color(0xFFFFC2A3), coverLight = OliveLight.IncidentAccent, coverDark = Color(0xFFFFC08A))
internal val NoteTagMint: Color
    @Composable get() = tone(Color(0xFFEBF1E5), Color(0xFF21382A), coverLight = OliveLight.NoteTagMint, coverDark = Color(0xFF222622))
internal val NoteMutedSurface: Color
    @Composable get() = tone(Color(0xFFF0F2EE), Color(0xFF1F3426), coverLight = OliveLight.NoteMutedSurface, coverDark = Color(0xFF222622))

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
            translate(top = 1.5.dp.toPx() * amount) {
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
    val context = androidx.compose.ui.platform.LocalContext.current
    val side = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Ltr) 1f else -1f
    val arrival = remember(route) { Animatable(if (isMotionEnabled(context)) 0f else 1f) }
    LaunchedEffect(arrival) { arrival.animateTo(1f, tween(340, easing = OliveArrive)) }
    Box(Modifier.fillMaxSize().oliveBackPreview(back).graphicsLayer {
        alpha = (arrival.value * 1.6f).coerceAtMost(1f)
        translationX = side * (1f - arrival.value) * size.width / 5f
    }) {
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

/** Quick Exit is this red, with white content, everywhere in both themes, so it is found at a glance. */
internal val QuickExitRed = Color(0xFFC62828)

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
    ExtendedFloatingActionButton(
        onClick = onClick,
        modifier = modifier.olivePress(source)
            .walkthroughTarget("quick_exit")
            .testTag("quick_exit").semantics { contentDescription = label },
        expanded = !compact,
        shape = shape,
        interactionSource = source,
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 10.dp, pressedElevation = 4.dp),
        containerColor = QuickExitRed,
        contentColor = Color.White,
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
internal fun systemLocale(): Locale {
    val fallback = LocalLocale.current.platformLocale
    return remember(LocalConfiguration.current, fallback) {
        Resources.getSystem().configuration.locales[0] ?: fallback
    }
}

/** Card colour with a trace of [accent]. Covers keep the plain card colour. */
@Composable
private fun oliveFieldFill(accent: Color): Color =
    if (LocalOliveCover.current) ElevatedPaper else lerp(ElevatedPaper, accent, .05f)

/** Disabled fields remain readable. The disabled state is conveyed by their surface and semantics. */
@Composable
internal fun oliveTextFieldColors() = OutlinedTextFieldDefaults.colors(
    cursorColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedContainerColor = if (LocalOliveCover.current) MaterialTheme.colorScheme.surfaceContainerLow else ElevatedPaper,
    // The field fills very faintly with green while typing and with red on an error. Material fades between them.
    focusedContainerColor = oliveFieldFill(MaterialTheme.colorScheme.primary),
    errorContainerColor = oliveFieldFill(MaterialTheme.colorScheme.error),
    disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    disabledBorderColor = MaterialTheme.colorScheme.outline,
    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
)
