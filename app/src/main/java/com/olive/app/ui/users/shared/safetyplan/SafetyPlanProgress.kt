// The plan's progress strip and the raised look of its bars.
package com.olive.app.ui.users.shared.safetyplan

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.OliveProgressBar
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.rememberOliveMotion

/** Progress bar that glides to its new length using the shared [OliveProgressBar]. */
@Composable
internal fun SafetyProgressBar(fraction: Float, height: Dp, tint: OliveTint = if (fraction >= 1f) OliveTint.Gold else OliveTint.Olive) {
    OliveProgressBar(
        progress = fraction,
        modifier = Modifier.clearAndSetSemantics {},
        tint = tint,
        height = height,
    )
}

/** Shaped badge that turns into a gold trophy, with a small bounce, once everything is ready. */
@Composable
internal fun SafetyProgressBadge(complete: Boolean) {
    val motion = rememberOliveMotion()
    val scale = remember { Animatable(1f) }
    LaunchedEffect(complete) {
        if (complete && motion) {
            scale.snapTo(.6f)
            scale.animateTo(1f, spring(dampingRatio = .4f, stiffness = 400f))
        } else scale.snapTo(1f)
    }
    OliveShapeIcon(
        if (complete) Icons.Outlined.EmojiEvents else Icons.Outlined.Checklist,
        if (complete) OliveTint.Gold else OliveTint.Olive,
        modifier = Modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
        size = 42.dp,
    )
}
