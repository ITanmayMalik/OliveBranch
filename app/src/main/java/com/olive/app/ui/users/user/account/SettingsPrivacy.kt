// Privacy page of the settings: screen capture, idle lock and offline files.
package com.olive.app.ui.users.user.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.olive.app.R
import com.olive.app.security.IdlePolicy
import com.olive.app.security.ScreenCapturePreferences
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.SessionViewModel

/**
 * Lists every privacy choice for this phone, with the reminder about the emergency gesture.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun PrivacySettings(session: SessionViewModel) {
    val uid = session.coverAccountId
    Column(
        Modifier.fillMaxWidth().walkthroughTarget("settings_privacy_capture_group"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
    ) {
        OliveSection { ScreenCaptureSetting(uid) }
        OliveNotice(
            stringResource(R.string.cover_emergency_help),
            icon = Icons.Outlined.TouchApp,
            tint = OliveTileColor.Rose,
            title = stringResource(R.string.cover_emergency_help_title),
        )
    }
    Column(Modifier.fillMaxWidth().walkthroughTarget("settings_privacy_idle_group")) { IdleTimeoutSetting(session) }
    Column(Modifier.fillMaxWidth().walkthroughTarget("settings_privacy_cache_group")) {
        OliveSection {
            SettingsSwitchRow(
                title = stringResource(R.string.documents_recent_cache_title),
                icon = Icons.Outlined.Cached,
                tint = OliveTileColor.Sky,
                checked = session.media?.recentCachingEnabled == true,
                tag = "recent_file_caching",
                subtitle = stringResource(R.string.settings_cache_hint),
                enabled = uid != null,
                divider = false,
            ) { enabled -> uid?.let { session.media?.setRecentCachingPreference(it, enabled) } }
        }
    }
}

/**
 * Lets the person pick how long the private area stays open without being touched.
 *
 * @param session Shared session view model owning application state and actions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IdleTimeoutSetting(session: SessionViewModel) {
    val uiText = rememberResourceText()
    var timeout by remember(session.coverAccountId) { mutableIntStateOf(session.idleTimeoutSeconds()) }
    val title = uiText(R.string.idle_lock_setting)

    /** Formats a delay for its pill and for the current value. */
    fun duration(seconds: Int): String =
        if (seconds % 60 == 0) uiText(R.string.idle_lock_minutes, seconds / 60)
        else uiText(R.string.idle_lock_minutes_seconds, seconds / 60, seconds % 60)

    val currentLabel = if (timeout <= 120) uiText(R.string.idle_lock_recommended, duration(timeout)) else duration(timeout)
    OliveSection(footer = uiText(R.string.idle_lock_recommended_hint)) {
        OliveRow(
            title,
            subtitle = currentLabel,
            icon = Icons.Outlined.LockClock,
            iconTint = OliveTileColor.Honey,
            divider = false,
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg).padding(bottom = OliveSpace.lg)
                .testTag("idle_timeout").selectableGroup().semantics {
                    contentDescription = title
                    stateDescription = currentLabel
                },
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            IdlePolicy.timeoutOptions.forEach { seconds ->
                SettingsChoicePill(
                    duration(seconds),
                    selected = seconds == timeout,
                    onSelect = {
                        timeout = seconds
                        if (seconds != session.idleTimeoutSeconds()) session.setIdleTimeoutSeconds(seconds)
                    },
                    modifier = Modifier.testTag("idle_timeout_$seconds"),
                )
            }
        }
    }
}

/**
 * Switch that blocks screenshots and recordings of this account's screens.
 *
 * @param uid Firebase UID whose screen capture preference is edited, or null when no account is signed in.
 */
@Composable
private fun ScreenCaptureSetting(uid: String?) {
    val context = LocalContext.current
    var enabled by remember(uid) { mutableStateOf(ScreenCapturePreferences.enabled(context, uid)) }
    SettingsSwitchRow(
        title = stringResource(R.string.privacy_block_captures),
        icon = Icons.Outlined.ScreenLockPortrait,
        tint = OliveTileColor.Leaf,
        checked = enabled,
        tag = "block_screen_captures",
        subtitle = stringResource(R.string.privacy_block_captures_help),
        enabled = !uid.isNullOrBlank(),
        divider = false,
    ) { value -> uid?.let { ScreenCapturePreferences.setEnabled(context, it, value); enabled = value } }
}
