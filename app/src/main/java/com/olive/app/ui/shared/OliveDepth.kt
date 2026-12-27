package com.olive.app.ui.shared

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.olive.app.R

internal val LocalPrivateFrame = staticCompositionLocalOf { false }

/** Width that a page's own top bar keeps free at its top end for a control that floats there. */
internal val LocalTopEndReserve = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** Width that a bar docked at the bottom edge keeps free at its end, so the frame's Quick Exit never covers it. */
internal val LocalBottomEndReserve = androidx.compose.runtime.compositionLocalOf { 0.dp }

/**
 * Space a scrolling page adds after its last item. Pages draw to the bottom edge of the screen, under Quick Exit and
 * the menu button, so this lets the last item scroll clear of them. It shrinks while typing, when Quick Exit moves up.
 */
internal val LocalPrivateBottomClearance = androidx.compose.runtime.compositionLocalOf { 84.dp }

internal enum class OliveLevel(val elevation: Int) {
    Page(0), Group(4), Card(5), Hero(8), Floating(14)
}

internal object OliveDepth {
    val petrol = Color(0xFF435629)
    val pine = Color(0xFF303D20)
    val teal = Color(0xFF30606F)
    val mist = Color(0xFFF5F7F4)
    val pearl = Color(0xFFFFFFFF)
    val mint = Color(0xFFC4DE88)
    val charcoal = Color(0xFF0E1B13)
    val slate = Color(0xFF1A2C20)
    val mulberry = Color(0xFF30606F)
    val segmentTrackLight = Color(0xFFE4E8E0)
    val segmentTrackDark = Color(0xFF142319)
    val segmentActiveDark = Color(0xFF364F1D)
    val chatSentDark = Color(0xFF4E7026)
    val emergencyStart = Color(0xFF9E1F28)
    val emergencyEnd = Color(0xFF6B111A)
    val callTop = Color(0xFF252C1A)
    val callBottom = Color(0xFF0E100A)
}

/** Soft green-black shadow, the same under every card and button. */
internal val CardShadow = Color(0xFF1C2A18)

/**
 * Raises a surface off the page. The shadow sinks smoothly while [pressed]. Dark pages use a light upper edge instead.
 *
 * @param rim Whether to draw the fine edge. Pass false when the surface already has its own outline.
 */
@Composable
internal fun Modifier.oliveLayer(level: OliveLevel, shape: Shape, pressed: Boolean = false, rim: Boolean = true): Modifier {
    if (LocalOliveCover.current) return this
    val dark = LocalOliveDark.current
    // Cards rest just above the page: a soft shadow and a fine edge, stronger only for floating controls.
    val height = if (dark || pressed || level == OliveLevel.Page) 0 else level.elevation
    val hasRim = level != OliveLevel.Page && (!dark || level != OliveLevel.Hero)
    val motion = rememberOliveMotion()
    val lift = animateFloatAsState(
        height.toFloat(), if (motion) spring(dampingRatio = .8f, stiffness = 900f) else snap(), label = "Olive lift",
    )
    val outline = shape
    val raised = if (dark || level == OliveLevel.Page) this else graphicsLayer {
        shadowElevation = lift.value.coerceAtLeast(0f).dp.toPx()
        this.shape = outline
        clip = false
        ambientShadowColor = CardShadow.copy(alpha = .26f)
        spotShadowColor = CardShadow.copy(alpha = .32f)
    }
    val lightEdge = OliveHairline
    return raised.then(
        when {
            !rim -> Modifier
            dark -> Modifier.clip(shape).drawWithContent {
                drawContent()
                val rimAlpha = if (level == OliveLevel.Group) .09f else .15f
                drawLine(Color.White.copy(alpha = rimAlpha), Offset.Zero, Offset(size.width, 0f), 1.5.dp.toPx())
            }.then(if (hasRim) Modifier.border(
                1.dp, Color.White.copy(alpha = .10f), shape,
            ) else Modifier)
            hasRim -> Modifier.clip(shape).drawWithContent {
                drawContent()
                drawLine(Color.White.copy(alpha = .72f), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
            }.border(1.dp, lightEdge, shape)
            else -> Modifier
        },
    )
}

/** Persistent, local feedback. The owning section clears it on retry or explicit dismissal. */
@Composable
internal fun OliveFailure(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier, fullPage: Boolean = false) {
    Column(modifier.oliveEaseIn().then(if (fullPage) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
        .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.Center) {
        OliveNotice(message, icon = androidx.compose.material.icons.Icons.Outlined.ErrorOutline,
            actions = { OliveTextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) } })
    }
}
