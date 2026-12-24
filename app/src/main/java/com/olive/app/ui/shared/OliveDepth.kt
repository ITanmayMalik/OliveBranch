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

internal enum class OliveLevel(val elevation: Int) {
    Page(0), Group(4), Card(10), Hero(16), Floating(22)
}

internal object OliveDepth {
    val petrol = Color(0xFF2F5229)
    val pine = Color(0xFF1B3318)
    val teal = Color(0xFF275E49)
    val mist = Color(0xFFEFF4E9)
    val pearl = Color(0xFFFAFDF7)
    val mint = Color(0xFFA8D68C)
    val charcoal = Color(0xFF121412)
    val slate = Color(0xFF1D201D)
    val mulberry = Color(0xFF47632A)
    val segmentTrackLight = Color(0xFFDDE7D6)
    val segmentTrackDark = Color(0xFF161916)
    val segmentActiveDark = Color(0xFF283626)
    val chatSentDark = Color(0xFF2D4D27)
    val emergencyStart = Color(0xFF9E1F28)
    val emergencyEnd = Color(0xFF6B111A)
    val callTop = Color(0xFF1A2B19)
    val callBottom = Color(0xFF0C130C)
}

@Composable
internal fun Modifier.oliveLayer(level: OliveLevel, shape: Shape, pressed: Boolean = false): Modifier {
    if (LocalOliveCover.current) return this
    val dark = LocalOliveDark.current
    val height = if (dark || pressed) 0 else level.elevation
    val hasRim = level == OliveLevel.Group || level == OliveLevel.Card || level == OliveLevel.Floating
    return shadow(
        height.dp, shape, clip = false,
        ambientColor = OliveDepth.pine.copy(alpha = .34f),
        spotColor = OliveDepth.pine.copy(alpha = .24f),
    ).then(
        when {
            dark -> Modifier.clip(shape).drawWithContent {
                drawContent()
                val rimAlpha = if (level == OliveLevel.Group) .09f else .15f
                drawLine(Color(0xFFDCEFD2).copy(alpha = rimAlpha), Offset.Zero, Offset(size.width, 0f), 1.5.dp.toPx())
            }.then(if (hasRim) Modifier.border(1.dp, OliveDepth.mint.copy(alpha = .16f), shape) else Modifier)
            hasRim -> Modifier.clip(shape).drawWithContent {
                drawContent()
                drawLine(Color.White.copy(alpha = .72f), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
            }.border(1.dp, OliveDepth.petrol.copy(alpha = .18f), shape)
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
