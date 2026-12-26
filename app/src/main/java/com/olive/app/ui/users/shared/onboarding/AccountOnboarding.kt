// All safe app roles, guides new safe app users through account setup.
package com.olive.app.ui.users.shared.onboarding

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.*
import androidx.compose.animation.*
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.shared.LocalizedIcon as Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.olive.app.ui.shared.Muted

/**
 * Requirement bullets begin neutral, then turn green or red as the user types.
 *
 * @param text Requirement description shown in the bullet.
 */
@Composable
internal fun RequirementBullet(text: String, met: Boolean, active: Boolean) {
    val color = when {
        !active -> MaterialTheme.colorScheme.onSurface
        met -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.error
    }
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val status = stringResource(if (met) R.string.requirement_met_status else R.string.requirement_not_met_status)
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = text
            role = Role.Checkbox
            toggleableState = if (active && met) ToggleableState.On else ToggleableState.Off
            if (active) {
                stateDescription = status
                liveRegion = LiveRegionMode.Polite
            }
        },
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("•", color = color, fontSize = 14.sp, lineHeight = 14.sp)
        Text(text, color = color, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        AnimatedVisibility(
            visible = active && met,
            enter = if (motion) fadeIn(tween(150)) else fadeIn(snap()),
            exit = if (motion) fadeOut(tween(100)) else fadeOut(snap()),
        ) {
            Icon(
                Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/**
 * Every onboarding page ends with the same Back and Next arrow controls.
 *
 * @param back Action or callback executed for back.
 * @param next Action or callback executed for next.
 * @param enabled Whether this feature or control is currently enabled.
 */
@Composable
internal fun OnboardingNavigation(
    back: () -> Unit, next: () -> Unit, last: Boolean = false, nextTag: String = "onboarding_next",
    enabled: Boolean = true, nextLabel: String? = null
) {
    val uiText = rememberResourceText()
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(
            onClick = back,
            enabled = enabled,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("onboarding_back")
        ) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, null)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.back)
            )
        }
        Button(onClick = next, enabled = enabled, modifier = Modifier.weight(1.5f).heightIn(min = 56.dp).testTag(nextTag)) {
            Text(
                nextLabel ?: if (last) uiText(R.string.ui_finish) else uiText(R.string.next)
            )
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null)
        }
    }
}
