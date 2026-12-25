// Lists the safety settings this phone can report, without guessing at anything it has not checked.
package com.olive.app.ui.users.user.account

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.security.ScreenCapturePreferences
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveCurve
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.ResourceText
import com.olive.app.ui.shared.localizedTitle
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.users.shared.navigation.SessionViewModel

internal enum class CheckStatus(val label: Int) {
    Good(R.string.profile_status_good),
    Attention(R.string.profile_status_attention),
    Info(R.string.profile_status_info),
    Unknown(R.string.profile_status_unknown),
}

internal enum class BiometricState { Ready, NotSetUp, Unavailable, Unknown }

/** One line of the check-up, with the settings tab that changes it. */
internal data class SecurityCheck(
    val id: String,
    val title: Int,
    val detail: String,
    val status: CheckStatus,
    val icon: ImageVector,
    val tab: SettingsCategory,
)

/** Settings read from Android. They are read again each time the page returns to the front. */
internal data class PhoneSafetyState(
    val biometrics: BiometricState,
    val notifications: Boolean,
    val allowedPermissions: Int,
    val capturesBlocked: Boolean,
)

private const val CHECKED_PERMISSIONS = 3

/**
 * Asks Android whether a fingerprint or face is ready to use with the app's device lock prompt.
 *
 * @param context Context used to reach the biometric service.
 */
private fun biometricState(context: Context): BiometricState = runCatching {
    // Matches the strength requested by the unlock prompt for each Android version.
    val strength = if (Build.VERSION.SDK_INT >= 30) BiometricManager.Authenticators.BIOMETRIC_STRONG
    else BiometricManager.Authenticators.BIOMETRIC_WEAK
    when (BiometricManager.from(context).canAuthenticate(strength)) {
        BiometricManager.BIOMETRIC_SUCCESS -> BiometricState.Ready
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricState.NotSetUp
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricState.Unavailable
        else -> BiometricState.Unknown
    }
}.getOrDefault(BiometricState.Unknown)

/**
 * Reads the phone settings used by the check-up.
 *
 * @param context Context used to read permissions and preferences.
 * @param uid Account whose screenshot choice is read.
 */
private fun readPhoneSafetyState(context: Context, uid: String?): PhoneSafetyState {
    /** Returns whether Android has granted one permission. */
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    return PhoneSafetyState(
        biometrics = biometricState(context),
        notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
        allowedPermissions = listOf(
            granted(Manifest.permission.CAMERA),
            granted(Manifest.permission.RECORD_AUDIO),
            granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION),
        ).count { it },
        capturesBlocked = ScreenCapturePreferences.enabled(context, uid),
    )
}

/**
 * Describes the PIN line. A phone lock alone works, but leaves no other way in if it is removed.
 *
 * @param hasPin Whether an app PIN is saved.
 * @param usesDeviceLock Whether the phone lock opens the private area.
 */
private fun pinCheck(hasPin: Boolean, usesDeviceLock: Boolean, text: ResourceText): SecurityCheck {
    val detail = when {
        hasPin -> R.string.profile_pin_set
        usesDeviceLock -> R.string.profile_pin_backup_missing
        else -> R.string.profile_pin_missing
    }
    return SecurityCheck(
        "pin", R.string.profile_pin_title, text(detail),
        if (hasPin) CheckStatus.Good else CheckStatus.Attention, Icons.Outlined.Pin, SettingsCategory.Password,
    )
}

/**
 * Describes the fingerprint line. It stays optional because someone else may be able to use a person's finger or face.
 *
 * @param state What Android reported.
 * @param usesDeviceLock Whether the phone lock opens the private area.
 */
private fun biometricCheck(state: BiometricState, usesDeviceLock: Boolean, text: ResourceText): SecurityCheck {
    val detail = when (state) {
        BiometricState.Ready ->
            if (usesDeviceLock) R.string.profile_biometric_used else R.string.profile_biometric_unused
        BiometricState.NotSetUp -> R.string.profile_biometric_missing
        BiometricState.Unavailable -> R.string.profile_biometric_unavailable
        BiometricState.Unknown -> R.string.profile_biometric_unknown
    }
    val status = when {
        state == BiometricState.Unknown -> CheckStatus.Unknown
        state == BiometricState.Ready && usesDeviceLock -> CheckStatus.Good
        else -> CheckStatus.Info
    }
    return SecurityCheck(
        "biometrics", R.string.profile_biometric_title, text(detail), status,
        Icons.Outlined.Fingerprint, SettingsCategory.Profile,
    )
}

/**
 * Describes account recovery. Null means the server has not answered, so nothing is claimed.
 *
 * @param enrolled Last known recovery state, or null when it was never checked.
 */
private fun recoveryCheck(enrolled: Boolean?, text: ResourceText): SecurityCheck {
    val (detail, status) = when (enrolled) {
        true -> R.string.profile_recovery_on to CheckStatus.Good
        false -> R.string.profile_recovery_off to CheckStatus.Attention
        null -> R.string.profile_recovery_unknown to CheckStatus.Unknown
    }
    return SecurityCheck(
        "recovery", R.string.profile_recovery_title, text(detail), status,
        Icons.Outlined.Key, SettingsCategory.Password,
    )
}

/**
 * Builds the lines that come from Android settings and the screenshot choice.
 *
 * @param phone Settings read from the phone.
 * @param userRole Whether the account has the Privacy settings tab.
 */
private fun phoneChecks(phone: PhoneSafetyState, userRole: Boolean, text: ResourceText): List<SecurityCheck> = buildList {
    if (userRole) add(
        SecurityCheck(
            "captures", R.string.profile_capture_title,
            text(if (phone.capturesBlocked) R.string.profile_capture_on else R.string.profile_capture_off),
            if (phone.capturesBlocked) CheckStatus.Good else CheckStatus.Attention,
            Icons.Outlined.ScreenLockPortrait, SettingsCategory.Privacy,
        )
    )
    add(
        SecurityCheck(
            "notifications", R.string.profile_notifications_title,
            text(if (phone.notifications) R.string.profile_notifications_on else R.string.profile_notifications_off),
            if (phone.notifications) CheckStatus.Good else CheckStatus.Attention,
            Icons.Outlined.Notifications, SettingsCategory.Permissions,
        )
    )
    add(
        SecurityCheck(
            "permissions", R.string.profile_permissions_title,
            text(R.string.profile_permissions_count, phone.allowedPermissions, CHECKED_PERMISSIONS),
            if (phone.allowedPermissions == CHECKED_PERMISSIONS) CheckStatus.Good else CheckStatus.Info,
            Icons.Outlined.Tune, SettingsCategory.Permissions,
        )
    )
}

/**
 * Shows the real state of each safety setting and opens the matching settings tab when a line is tapped.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile whose role decides which checks apply.
 * @param onFix Opens the settings tab that changes the chosen item.
 */
@Composable
internal fun ProfileSecurityCheckup(
    session: SessionViewModel,
    profile: UserProfile,
    onFix: (SettingsCategory) -> Unit,
) {
    val context = LocalContext.current
    val text = rememberResourceText()
    val uid = session.coverAccountId
    val userRole = profile.role == AccountRole.USER
    var returns by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(uid) {
        session.account.refreshDeviceSecurity()
        returns++
        onPauseOrDispose {}
    }
    LaunchedEffect(uid, session.localMode) {
        if (uid != null && !session.localMode) session.refreshPasswordRecovery()
    }
    val phone = remember(context, uid, returns) { readPhoneSafetyState(context, uid) }
    val checks = buildList {
        // Only users have a cover and private entry. Other roles sign in with their account.
        if (userRole) {
            add(pinCheck(session.account.hasAppPin, session.account.usesDeviceLock, text))
            add(biometricCheck(phone.biometrics, session.account.usesDeviceLock, text))
        }
        add(recoveryCheck(session.runtime.state.passwordRecoveryEnrolled, text))
        if (userRole) add(
            SecurityCheck(
                "cover", R.string.cover_app,
                text(R.string.profile_cover_showing, session.coverType.localizedTitle(text)),
                CheckStatus.Good, Icons.Outlined.Apps, SettingsCategory.Profile,
            )
        )
        addAll(phoneChecks(phone, userRole, text))
    }
    val colors = MaterialTheme.colorScheme
    val attention = checks.count { it.status == CheckStatus.Attention }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
    // The one thing that needs attention gets the block of colour. Everything else stays in the white card.
    if (attention > 0) OliveBlock(
        tint = OliveTint.Sun,
        curve = OliveCurve.TopEnd,
        modifier = Modifier.fillMaxWidth().testTag("profile_check_attention"),
    ) {
        Text(
            stringResource(R.string.profile_check_attention_count, attention),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
    OliveSection(
        modifier = Modifier.testTag("profile_security_checkup"),
        title = stringResource(R.string.profile_check_title),
        footer = stringResource(R.string.profile_check_footer),
    ) {
        if (checks.none { it.status == CheckStatus.Attention }) {
            Text(
                stringResource(R.string.profile_check_clear),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        checks.forEachIndexed { index, check ->
            OliveRow(
                title = stringResource(check.title),
                modifier = Modifier.testTag("profile_check_${check.id}"),
                // The status is part of the sentence, so it never depends on colour alone.
                subtitle = "${stringResource(check.status.label)} · ${check.detail}",
                icon = check.icon,
                iconTint = when (check.status) {
                    CheckStatus.Good -> OliveTileColor.Leaf
                    CheckStatus.Attention -> colors.error
                    CheckStatus.Info -> OliveTileColor.Sky
                    CheckStatus.Unknown -> colors.onSurfaceVariant
                },
                divider = index < checks.lastIndex,
                onClick = { onFix(check.tab) },
            )
        }
    }
    }
}
