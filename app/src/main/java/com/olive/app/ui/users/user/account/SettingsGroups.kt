package com.olive.app.ui.users.user.account

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.UserProfile
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.onboarding.ProfilePhotoAvatar
import com.olive.app.ui.users.shared.onboarding.rememberProfilePhoto

/** Icon and accent colour that identify a settings group. */
private fun SettingsCategory.look(): Pair<ImageVector, Color> = when (this) {
    SettingsCategory.Profile -> Icons.Outlined.PersonOutline to OliveTileColor.Sky
    SettingsCategory.Password -> Icons.Outlined.Key to OliveTileColor.Plum
    SettingsCategory.Privacy -> Icons.Outlined.LockClock to OliveTileColor.Teal
    SettingsCategory.Permissions -> Icons.Outlined.Tune to OliveTileColor.Honey
}

/**
 * Lists the private User settings groups directly under the page title.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile shown in the header card.
 * @param choose Called with the settings tab the user opens.
 */
@Composable
internal fun SettingsGroups(session: SessionViewModel, profile: UserProfile, choose: (SettingsCategory) -> Unit) {
    val text = rememberResourceText()
    val timeout = session.idleTimeoutSeconds()
    val duration = if (timeout % 60 == 0) text(R.string.idle_lock_minutes, timeout / 60)
        else text(R.string.idle_lock_minutes_seconds, timeout / 60, timeout % 60)
    val entryMethod = text(
        if (session.account.usesDeviceLock) R.string.entry_device_lock else R.string.profile_pin_title,
    )
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().oliveScrollbar(scroll).verticalScroll(scroll)
            .padding(horizontal = OliveSpace.lg)
            .padding(top = OliveSpace.xs, bottom = com.olive.app.ui.shared.LocalPrivateBottomClearance.current),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        @Composable
        fun group(tab: SettingsCategory, info: String, divider: Boolean) {
            val (icon, tint) = tab.look()
            OliveRow(
                text(tab.label),
                Modifier.testTag(tab.tag).walkthroughTarget(tab.tag),
                icon = icon,
                iconTint = tint,
                subtitle = info,
                divider = divider,
                onClick = { choose(tab) },
            )
        }
        SettingsProfileCard(session, profile)
        UpdateAppSection()
        OliveSection(title = text(R.string.nav_groups)) {
            group(SettingsCategory.Profile, session.coverType.localizedTitle(text) + " · " + entryMethod, divider = true)
            group(SettingsCategory.Password, text(R.string.settings_password_info), divider = false)
        }
        OliveSection(title = text(R.string.nav_device)) {
            group(SettingsCategory.Privacy, text(R.string.settings_lock_after, duration), divider = true)
            group(SettingsCategory.Permissions, text(R.string.settings_permissions_info), divider = true)
            OliveRow(
                text(R.string.camera_title),
                Modifier.testTag("settings_camera"),
                icon = Icons.Outlined.PhotoCamera,
                iconTint = OliveTileColor.Leaf,
                subtitle = text(R.string.list_account_camera_info),
                divider = false,
                onClick = { session.navigation.openSafePage(SafePage.Camera) },
            )
        }
        AppVersionFooter()
    }
}

/** Header card with the person's picture and name. Tapping it opens My profile. */
@Composable
private fun SettingsProfileCard(session: SessionViewModel, profile: UserProfile) {
    val photo = rememberProfilePhoto(session.coverAccountId)
    val name = profile.fullName.ifBlank { profile.username }
    // A block of colour at the top of the page. It stops short of the pull chain, which hangs at the top end.
    OliveBlock(
        onClick = { session.navigation.openSafePage(SafePage.Profile) },
        tint = OliveTint.Mint,
        modifier = Modifier.fillMaxWidth().padding(end = SettingsChainReserve).testTag("settings_profile_card"),
        curve = OliveCurve.BottomEnd,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            ProfilePhotoAvatar(photo.image, name, 72.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.my_profile), style = MaterialTheme.typography.bodyMedium, color = Muted)
            }
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.outline,
            )
        }
    }
}
