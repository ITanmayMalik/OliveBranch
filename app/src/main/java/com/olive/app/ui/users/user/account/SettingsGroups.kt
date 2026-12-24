package com.olive.app.ui.users.user.account

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.SessionViewModel

/**
 * Lists the private User settings groups directly under the page title.
 *
 * @param session Shared session view model owning application state and actions.
 * @param choose Called with the settings tab the user opens.
 */
@Composable
internal fun SettingsGroups(session: SessionViewModel, choose: (SettingsCategory) -> Unit) {
    val text = rememberResourceText()
    val timeout = session.idleTimeoutSeconds()
    val duration = if (timeout % 60 == 0) text(R.string.idle_lock_minutes, timeout / 60)
        else text(R.string.idle_lock_minutes_seconds, timeout / 60, timeout % 60)
    val entryMethod = text(
        if (session.account.usesDeviceLock) R.string.entry_device_lock else R.string.entry_new_pin,
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = OliveSpace.lg)
            .padding(top = OliveSpace.xs, bottom = OlivePrivateLayout.FloatingActionClearance + OliveSpace.md),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xl),
    ) {
        @Composable
        fun group(tab: SettingsCategory, info: String, divider: Boolean) {
            val (icon, tint) = when (tab) {
                SettingsCategory.Profile -> Icons.Outlined.PersonOutline to OliveTileColor.Sky
                SettingsCategory.Password -> Icons.Outlined.Key to OliveTileColor.Plum
                SettingsCategory.Privacy -> Icons.Outlined.LockClock to OliveTileColor.Teal
                SettingsCategory.Permissions -> Icons.Outlined.Tune to OliveTileColor.Rose
            }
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
        OliveSection(title = text(R.string.nav_groups)) {
            group(SettingsCategory.Profile, session.coverType.localizedTitle(text) + " · " + entryMethod, divider = true)
            group(SettingsCategory.Password, text(R.string.password_recovery_title), divider = false)
        }
        OliveSection(title = text(R.string.nav_device)) {
            group(SettingsCategory.Privacy, text(R.string.idle_lock_setting) + " · " + duration, divider = true)
            group(SettingsCategory.Permissions, text(R.string.camera_title) + " · " + text(R.string.location_map), divider = false)
        }
        AppVersionFooter()
    }
}
