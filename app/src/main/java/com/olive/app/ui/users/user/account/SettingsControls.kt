// Choice cards, switch rows and tabs shared by the settings pages.
package com.olive.app.ui.users.user.account

import com.olive.app.ui.shared.rememberOliveInteraction
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.OliveLevel
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.border
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.olive.app.ui.shared.OliveSwitch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.UserProfile
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveDepth
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.LocalSafeUpdateReminder
import com.olive.app.ui.users.shared.navigation.SessionViewModel

/** Raises a choice card and fades in a green edge when its choice is selected. */
@Composable
internal fun Modifier.settingsChoiceEdge(selected: Boolean, enabled: Boolean, shape: Shape): Modifier {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val green = MaterialTheme.colorScheme.primary
    val edge by animateColorAsState(
        if (selected) green else green.copy(alpha = 0f),
        if (motion) tween(180) else snap(),
        label = "settings choice edge",
    )
    return olivePress(rememberOliveInteraction(), enabled, depth = .018f)
        .border(2.dp, edge, shape).oliveLayer(OliveLevel.Group, shape)
}

/** Card colour of a choice: plain, or a light green while it is selected. */
@Composable
internal fun settingsChoiceFill(selected: Boolean): Color {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val fill by animateColorAsState(
        if (selected) lerp(ElevatedPaper, OliveTint.Olive.soft, .6f) else ElevatedPaper,
        if (motion) tween(180) else snap(),
        label = "settings choice fill",
    )
    return fill
}

/** Empty ring, or a check that pops in when its choice is selected. */
@Composable
internal fun SettingsChoiceMark(selected: Boolean) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val markSize by animateFloatAsState(
        if (selected) 1f else .84f,
        if (motion) spring(dampingRatio = .45f, stiffness = 500f) else snap(),
        label = "settings choice mark",
    )
    Icon(
        if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
        null,
        Modifier.size(28.dp).graphicsLayer { scaleX = markSize; scaleY = markSize },
        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
    )
}

/**
 * Large card for one choice in a list. The selected card has a thick green border and a filled check.
 *
 * @param modifier Applied to the selectable row, so it carries the test tag.
 * @param iconModifier Applied to the icon tile.
 * @param subtitle One short line under the title.
 */
@Composable
internal fun SettingsChoiceCard(
    title: String,
    icon: ImageVector,
    tint: Color,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    iconModifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val shape = MaterialTheme.shapes.large
    Surface(
        Modifier.fillMaxWidth().settingsChoiceEdge(selected, enabled, shape),
        shape = shape,
        color = settingsChoiceFill(selected),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp)
                .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
                .then(modifier)
                .alpha(if (enabled) 1f else .6f)
                .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OliveIconBadge(icon, tint, 48.dp, iconModifier)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            SettingsChoiceMark(selected)
        }
    }
}

/**
 * Small pill for one value in a short set, solid green with a check when selected.
 *
 * @param modifier Applied to the selectable pill, so it carries the test tag.
 */
@Composable
internal fun SettingsChoicePill(label: String, selected: Boolean, onSelect: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val fill by animateColorAsState(
        if (selected) scheme.primary else ElevatedPaper,
        if (motion) tween(180) else snap(),
        label = "settings pill fill",
    )
    Surface(
        shape = OlivePill,
        color = fill,
        contentColor = if (selected) scheme.onPrimary else scheme.onSurface,
        border = BorderStroke(1.dp, if (selected) scheme.primary else scheme.outline),
    ) {
        Row(
            Modifier.heightIn(min = 48.dp)
                .selectable(selected, role = Role.RadioButton, onClick = onSelect)
                .then(modifier)
                .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = scheme.onPrimary)
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * Settings row that is one large switch, so tapping anywhere on it changes the setting.
 *
 * @param tag Test tag of the switch.
 * @param onChange Receives the requested value.
 */
@Composable
internal fun SettingsSwitchRow(
    title: String,
    icon: ImageVector,
    tint: Color,
    checked: Boolean,
    tag: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    divider: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    OliveRow(
        title = title,
        modifier = Modifier
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .testTag(tag),
        subtitle = subtitle,
        icon = icon,
        iconTint = tint,
        enabled = enabled,
        divider = divider,
        trailing = { OliveSwitch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

/**
 * Turns optional emails on or off. It keeps showing the saved value until the server accepts the new one.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Saved profile that holds the choice.
 */
@Composable
internal fun EmailNotificationsRow(session: SessionViewModel, profile: UserProfile) {
    val settings = session.runtime.settings
    DisposableEffect(settings) { onDispose { settings.clearEmailPreferenceFailure() } }
    val hasEmail = profile.email.isNotBlank()
    Column(Modifier.fillMaxWidth()) {
        SettingsSwitchRow(
            title = stringResource(R.string.email_notifications_label),
            icon = Icons.Outlined.Email,
            tint = OliveTileColor.Sky,
            checked = profile.emailNotificationsOn,
            tag = "profile_email_notifications",
            subtitle = stringResource(
                when {
                    settings.emailPreferenceSaving -> R.string.settings_email_saving
                    !hasEmail -> R.string.settings_email_missing
                    profile.emailNotificationsOn -> R.string.settings_email_on
                    profile.emailCommunicationConsent -> R.string.settings_email_off
                    else -> R.string.settings_email_none
                }
            ),
            enabled = hasEmail && !session.busy,
            divider = false,
            onChange = settings::setEmailNotifications,
        )
        settings.emailPreferenceFailure?.let { reason -> Text(
            stringResource(R.string.error_with_reason, stringResource(R.string.err_email_choice), stringResource(reason)),
            Modifier.padding(horizontal = OliveSpace.lg).padding(bottom = OliveSpace.md)
                .testTag("profile_email_notifications_failed")
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        ) }
    }
}

/** Update card with a clear Download action shown at the top of Settings when a newer release is available. */
@Composable
internal fun UpdateAppSection() {
    val update = LocalSafeUpdateReminder.current ?: return
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val scheme = MaterialTheme.colorScheme
    val subtitle = stringResource(
        when {
            update.launchFailed -> R.string.err_update_open
            update.required -> R.string.app_update_required
            else -> R.string.settings_update_ready
        },
    )
    val downloadLabel = stringResource(R.string.list_account_download)
    OliveBlock(
        onClick = update.onDownload,
        modifier = Modifier.fillMaxWidth().testTag("settings_update_app"),
    ) {
        val downloadPill: @Composable () -> Unit = {
            Surface(
                shape = OlivePill,
                color = scheme.primary,
                contentColor = scheme.onPrimary,
            ) {
                Row(
                    Modifier.heightIn(min = 40.dp).padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    Icon(Icons.Outlined.FileDownload, null, Modifier.size(18.dp), tint = scheme.onPrimary)
                    Text(downloadLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (largeText) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    OliveShapeIcon(Icons.Outlined.FileDownload, OliveTint.Sky, size = 44.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.settings_update_app),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Ink,
                        )
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Ink)
                    }
                }
                downloadPill()
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveShapeIcon(Icons.Outlined.FileDownload, OliveTint.Sky, size = 44.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.settings_update_app),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Ink,
                    )
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Ink)
                }
                downloadPill()
            }
        }
    }
}

/**
 * Even pill tabs that look like OliveSegmented, with the test tag and tour target each settings tab needs.
 *
 * @param tabs Tabs in display order.
 * @param selected Tab currently shown.
 * @param onSelect Called with the tab the person chooses.
 */
@Composable
internal fun SettingsTabs(
    tabs: List<SettingsCategory>,
    selected: SettingsCategory,
    modifier: Modifier = Modifier,
    onSelect: (SettingsCategory) -> Unit,
) {
    val thumb = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val position by animateFloatAsState(
        tabs.indexOf(selected).coerceAtLeast(0).toFloat(),
        if (motion) tween(220) else snap(),
        label = "settings tab",
    )
    val track = if (LocalOliveDark.current) OliveDepth.segmentTrackDark else OliveDepth.segmentTrackLight
    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
        // A half-circle around a tall stack would cut into the labels, so the stack uses card corners.
        Column(
            modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(track).padding(4.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            tabs.forEach { tab ->
                val fill = if (tab == selected) Modifier.background(thumb, OlivePill) else Modifier
                SettingsTab(tab, tab == selected, Modifier.fillMaxWidth().then(fill)) { onSelect(tab) }
            }
        }
        return
    }
    Row(
        modifier.fillMaxWidth().clip(OlivePill).background(track).padding(4.dp).selectableGroup()
            .height(IntrinsicSize.Min).drawBehind {
                val width = size.width / tabs.size
                val x = if (layoutDirection == LayoutDirection.Ltr) position * width else size.width - (position + 1f) * width
                val outline = OlivePill.createOutline(Size(width, size.height), layoutDirection, this)
                translate(left = x) { drawOutline(outline, thumb) }
            },
    ) {
        tabs.forEach { tab ->
            SettingsTab(tab, tab == selected, Modifier.weight(1f).fillMaxHeight()) { onSelect(tab) }
        }
    }
}

/** One tappable tab inside [SettingsTabs]. */
@Composable
private fun SettingsTab(tab: SettingsCategory, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier.clip(OlivePill).walkthroughTarget(tab.tag)
            .selectable(active, role = Role.Tab, onClick = onClick)
            .testTag(tab.tag)
            .heightIn(min = 48.dp).padding(horizontal = 2.dp, vertical = OliveSpace.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            rememberResourceText()(tab.label),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) scheme.onPrimary else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
