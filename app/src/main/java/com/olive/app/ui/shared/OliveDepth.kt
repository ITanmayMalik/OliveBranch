package com.olive.app.ui.shared

import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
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
    Page(0), Group(1), Card(3), Hero(6), Floating(14)
}

internal object OliveDepth {
    val petrol = Color(0xFF175438)
    val pine = Color(0xFF0F3D28)
    val teal = Color(0xFF0E5C63)
    val mist = Color(0xFFF6F4FB)
    val pearl = Color(0xFFFFFFFF)
    val mint = Color(0xFF7FD6A4)
    val charcoal = Color(0xFF111315)
    val slate = Color(0xFF1B1E21)
    val mulberry = Color(0xFF35506B)
    val segmentTrackLight = Color(0xFFE6E1F1)
    val segmentTrackDark = Color(0xFF171A1C)
    val segmentActiveDark = Color(0xFF26332C)
    val chatSentDark = Color(0xFF1F5A3D)
    val emergencyStart = Color(0xFF9E1F28)
    val emergencyEnd = Color(0xFF6B111A)
    val callTop = Color(0xFF16241D)
    val callBottom = Color(0xFF0B100D)
}

@Composable
internal fun Modifier.oliveLayer(level: OliveLevel, shape: Shape, pressed: Boolean = false): Modifier {
    if (LocalOliveCover.current) return this
    val dark = LocalOliveDark.current
    // Cards are flat blocks of colour. Only controls that float above the page cast a shadow.
    val height = if (dark || pressed || level != OliveLevel.Floating) 0 else level.elevation
    val hasRim = level == OliveLevel.Floating || dark && (level == OliveLevel.Group || level == OliveLevel.Card)
    return shadow(
        height.dp, shape, clip = false,
        ambientColor = Color.Black.copy(alpha = .16f),
        spotColor = Color.Black.copy(alpha = .14f),
    ).then(
        when {
            dark -> Modifier.clip(shape).drawWithContent {
                drawContent()
                val rimAlpha = if (level == OliveLevel.Group) .09f else .15f
                drawLine(Color.White.copy(alpha = rimAlpha), Offset.Zero, Offset(size.width, 0f), 1.5.dp.toPx())
            }.then(if (hasRim) Modifier.border(1.dp, Color.White.copy(alpha = .10f), shape) else Modifier)
            hasRim -> Modifier.clip(shape).drawWithContent {
                drawContent()
                drawLine(Color.White.copy(alpha = .72f), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
            }.border(1.dp, Color(0xFF1C2430).copy(alpha = .10f), shape)
            else -> Modifier
        },
    )
}

/** Persistent, local feedback. The owning section clears it on retry or explicit dismissal. */
@Composable
internal fun OliveFailure(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier, fullPage: Boolean = false) {
    Column(modifier.then(if (fullPage) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
        .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.Center) {
        OliveNotice(message, icon = androidx.compose.material.icons.Icons.Outlined.ErrorOutline,
            actions = { OliveTextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) } })
    }
}
