// What a new chat shows: the leaf avatar, one friendly line and a few questions to start with.
package com.olive.app.ui.users.user.helper

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton

private const val SUGGESTION_LIMIT = 4
private const val SWAY_DEGREES = 12f
private const val SWAY_MS = 700

/** The helper's leaf. It sways only while [swaying], and stays still when motion is turned off. */
@Composable
internal fun HelperLeafAvatar(size: Dp, modifier: Modifier = Modifier, swaying: Boolean = false) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val sway = if (swaying && motion) modifier.then(swayModifier()) else modifier
    OliveIconBadge(Icons.Outlined.Eco, OliveTileColor.Leaf, size, sway)
}

@Composable
private fun swayModifier(): Modifier {
    val angle by rememberInfiniteTransition(label = "Helper leaf").animateFloat(
        initialValue = -SWAY_DEGREES,
        targetValue = SWAY_DEGREES,
        animationSpec = infiniteRepeatable(tween(SWAY_MS, easing = LinearEasing), RepeatMode.Reverse),
        label = "Helper leaf sway",
    )
    // Read inside the layer so each frame only redraws.
    return Modifier.graphicsLayer { rotationZ = angle }
}

/** At most four questions: the ones that fit the app right now first, then the general ones. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HelperStart(
    starters: List<Int>,
    suggestions: List<Int>,
    enabled: Boolean,
    onAsk: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        HelperLeafAvatar(56.dp)
        Text(
            stringResource(R.string.helper_v4_hello),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            (starters + suggestions).distinct().take(SUGGESTION_LIMIT).forEach { id ->
                val question = stringResource(id)
                OutlinedButton(
                    onClick = { onAsk(question) },
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag(if (id in starters) "helper_starter" else "helper_suggestion"),
                ) { Text(question) }
            }
        }
    }
}
