// Switch and progress bar of the private area, with smooth value changes.
package com.olive.app.ui.shared

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Switch with a tick while it is on, so its state never depends on colour alone. */
@Composable
internal fun OliveSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Switch(
        checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled,
        thumbContent = if (checked) {
            { Icon(Icons.Outlined.Check, contentDescription = null, Modifier.size(SwitchDefaults.IconSize)) }
        } else null,
    )
}

/**
 * Rounded bar that glides to each new value.
 *
 * @param progress Share that is done, from 0 to 1.
 */
@Composable
internal fun OliveProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    tint: OliveTint = OliveTint.Olive,
    height: Dp = 10.dp,
) {
    val target = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
    val shown = animateFloatAsState(
        target, if (rememberOliveMotion()) tween(450, easing = OliveArrive) else snap(), label = "Olive progress",
    )
    val track = OliveProgressTrack
    val fill = tint.solid
    Spacer(
        modifier.fillMaxWidth().height(height)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f) }
            .drawBehind {
                val round = CornerRadius(size.height / 2f)
                drawRoundRect(track, cornerRadius = round)
                if (shown.value <= 0f) return@drawBehind
                val width = (size.width * shown.value).coerceAtLeast(size.height).coerceAtMost(size.width)
                val start = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - width
                drawRoundRect(
                    fill, Offset(start, 0f), Size(width, size.height), round,
                )
            },
    )
}
