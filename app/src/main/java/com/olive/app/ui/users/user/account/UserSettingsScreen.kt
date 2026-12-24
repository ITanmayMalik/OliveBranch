package com.olive.app.ui.users.user.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.security.IdlePolicy
import com.olive.app.security.InputPolicy
import com.olive.app.security.ScreenCapturePreferences
import com.olive.app.ui.shared.AddressFields
import com.olive.app.ui.shared.AppVersionFooter
import com.olive.app.ui.shared.BirthdayPicker
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OlivePrivateLayout
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTrack
import com.olive.app.ui.shared.rememberBirthdayInput
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.Field
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.SafePermissionsSettings
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.Status
import com.olive.app.ui.users.shared.onboarding.EmailConsentSection
import com.olive.app.ui.users.shared.walkthrough.LocalWalkthroughSettingsTab
import kotlin.math.roundToInt

/**
 * Saves profile and situation edits from the user settings screen.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile whose details are edited.
 */
@Composable
internal fun SettingsEditor(session: SessionViewModel, profile: UserProfile) {
    val uiText = rememberResourceText()
    val userRole = profile.role == AccountRole.USER
    val tabs = if (userRole) SettingsCategory.entries else accountSettingsTabs
    val grouped = userRole && com.olive.app.ui.shared.LocalPrivateFrame.current
    val registerUp = com.olive.app.ui.users.user.dashboard.LocalSettingsUp.current
    var selectedTab by rememberSaveable(session.coverAccountId) {
        mutableStateOf(SettingsTabRequest.take() ?: if (grouped) null else SettingsCategory.Profile)
    }
    val requestedTourTab = LocalWalkthroughSettingsTab.current
    LaunchedEffect(Unit) { SettingsTabRequest.take()?.let { selectedTab = it } }
    LaunchedEffect(requestedTourTab) { tabs.firstOrNull { it.tag == requestedTourTab }?.let { selectedTab = it } }
    val activeTab = selectedTab.takeIf { it in tabs } ?: SettingsCategory.Profile
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val entryPinDraft = remember { SafeEntryPinDraft() }
    var fullName by remember { mutableStateOf(profile.fullName) }
    var affected by remember { mutableStateOf(profile.affectedNames) }
    var abuserName by remember { mutableStateOf(profile.abuserName) }
    var birthday by rememberBirthdayInput(profile.dob)
    var showProfileErrors by remember(profile) { mutableStateOf(false) }
    var profileShake by remember { mutableIntStateOf(0) }
    var email by remember(profile.email) { mutableStateOf(profile.email) }
    var emailConsent by remember(profile.emailCommunicationConsent) { mutableStateOf(profile.emailCommunicationConsent) }
    var situation by remember { mutableStateOf(profile.situation) }
    var address by remember { mutableStateOf(profile.address) }
    var trigger by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var triggerErrors by remember { mutableStateOf(false) }
    var triggerShake by remember { mutableIntStateOf(0) }
    var pendingTriggerCheck by remember { mutableStateOf(false) }
    var triggerPinRejected by remember { mutableStateOf(false) }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordErrors by remember { mutableStateOf(false) }
    var passwordShake by remember { mutableIntStateOf(0) }
    var pendingPasswordCheck by remember { mutableStateOf(false) }
    var currentPasswordRejected by remember { mutableStateOf(false) }
    val sessionErrorVersion = session.inputErrorVersion
    var lastSeenErrorVersion by remember { mutableIntStateOf(sessionErrorVersion) }
    LaunchedEffect(sessionErrorVersion) {
        if (sessionErrorVersion > lastSeenErrorVersion) {
            lastSeenErrorVersion = sessionErrorVersion
            if (pendingPasswordCheck) {
                currentPasswordRejected = true
                pendingPasswordCheck = false
                passwordErrors = true
            }
            if (pendingTriggerCheck) {
                triggerPinRejected = true
                pendingTriggerCheck = false
                triggerErrors = true
            }
        }
    }
    val cacheUid = session.coverAccountId
    LaunchedEffect(cacheUid, session.localMode) {
        cacheUid?.let { session.media?.loadRecentCachingPreference(it) }
        if (!session.localMode && cacheUid != null) {
            session.refreshPasswordRecovery()
        }
    }

    val up: () -> Unit = {
        keyboard?.hide()
        focus.clearFocus()
        currentPassword = ""; newPassword = ""; confirmPassword = ""; trigger = ""; pin = ""
        passwordErrors = false; triggerErrors = false; currentPasswordRejected = false; triggerPinRejected = false
        selectedTab = null
    }
    androidx.compose.runtime.DisposableEffect(registerUp, selectedTab) {
        registerUp?.invoke(if (selectedTab != null) up else null)
        onDispose { registerUp?.invoke(null) }
    }
    androidx.activity.compose.BackHandler(grouped && selectedTab != null && requestedTourTab == null) { up() }
    if (grouped && selectedTab == null) {
        Box(Modifier.fillMaxSize()) {
            SettingsGroups(session) { selectedTab = it }
            com.olive.app.ui.shared.AppearancePullChain(
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp),
            )
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (!grouped) {
            Box(Modifier.padding(horizontal = 8.dp)) { SafeBack(session) }
            // The title has its own line so it stays whole with large text and long translations.
            SettingsHeading(
                Modifier.fillMaxWidth().padding(horizontal = OlivePrivateLayout.ScreenPadding)
                    .padding(top = OliveSpace.xs, bottom = OliveSpace.sm),
            )
            SecondaryScrollableTabRow(
                selectedTabIndex = tabs.indexOf(activeTab),
                containerColor = OliveTrack,
                edgePadding = OliveSpace.sm,
                divider = { SettingsDivider() },
            ) {
                tabs.forEach { tab ->
                    Tab(
                        selected = tab == activeTab,
                        onClick = {
                            if (tab != activeTab) {
                                keyboard?.hide()
                                focus.clearFocus()
                                selectedTab = tab
                            }
                        },
                        modifier = Modifier.walkthroughTarget(tab.tag).testTag(tab.tag),
                        text = {
                            Text(
                                uiText(tab.label),
                                fontWeight = if (tab == activeTab) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (tab == activeTab) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    )
                }
            }
            } else {
                Text(uiText(activeTab.label), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag(activeTab.tag).walkthroughTarget(activeTab.tag).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
            }
            key(activeTab) {
                FormColumn {
                    when (activeTab) {
                        SettingsCategory.Profile -> {
                            if (userRole) SettingsSection(uiText(R.string.settings_category_cover_entry), targetId = "settings_card_cover_entry") {
                            // Change the visible app and launcher icon here. Add new covers to CoverType and CoverLauncher.
                            CoverPicker(
                                session.coverType,
                                !session.busy && !session.runtime.settings.coverChangeInProgress,
                            ) { type ->
                                session.recordSettingsInteraction(
                                    "Olive Branch",
                                    "Selected cover app"
                                )
                                session.changeCover(type)
                            }
                            SettingsDivider()
                            SafeEntryMethodSettings(session)
                        }
                        SettingsSection(uiText(R.string.settings_category_profile), headerTargetId = "settings_card_profile_header") {
                            Field(
                                uiText(R.string.full_name_required),
                                fullName,
                                "settings_full_name",
                                error = if (showProfileErrors && fullName.isBlank()) uiText(R.string.ui_name_required) else null,
                                shakeTrigger = profileShake,
                                onFocus = {
                                    session.recordSettingsInteraction(
                                        "Olive Branch",
                                        "Focused full name"
                                    )
                                }) {
                                    fullName = it.take(120)
                                    showProfileErrors = false
                                }
                            // User accounts can edit cover and private entry settings here.
                            if (userRole) {
                                Field(
                                    uiText(R.string.names_of_people_experiencing_abuse_optional),
                                    affected,
                                    "settings_affected",
                                    onFocus = {
                                        session.recordSettingsInteraction(
                                            "Olive Branch",
                                            "Focused affected names"
                                        )
                                    }) { affected = it.take(500) }
                                Field(
                                    uiText(R.string.abuser_s_name_optional),
                                    abuserName,
                                    "settings_abuser_name",
                                    onFocus = {
                                        session.recordSettingsInteraction(
                                            "Olive Branch",
                                            "Focused abuser name"
                                        )
                                    }) { abuserName = it.take(120) }
                            }
                            BirthdayPicker(birthday, "settings_dob", !session.busy, showProfileErrors, shakeTrigger = profileShake) { birthday = it }
                            EmailConsentSection(
                                email = email,
                                consent = emailConsent,
                                enabled = !session.busy,
                                showErrors = showProfileErrors,
                                requireConsentWhenEntered = false,
                                emailTag = "settings_email",
                                consentTag = "settings_email_consent",
                                shakeTrigger = profileShake,
                                onEmailChange = {
                                    email = it
                                    if (it.isBlank()) emailConsent = false
                                    showProfileErrors = false
                                },
                                onConsentChange = { emailConsent = it },
                                onFocusEmail = { session.recordSettingsInteraction("Olive Branch", "Focused email") },
                            )
                            if (userRole) Field(
                                uiText(R.string.brief_description_of_your_situation_optional_recommended),
                                situation,
                                "settings_situation",
                                multiline = true,
                                onFocus = {
                                    session.recordSettingsInteraction(
                                        "Olive Branch",
                                        "Focused situation"
                                    )
                                }) { situation = it.take(2000) }
                        }
                        SettingsSection(uiText(R.string.ui_location_city_required)) {
                            AddressFields(
                                address,
                                cityOnlyRequired = true,
                                cityError = if (showProfileErrors && !address.locationValid) uiText(R.string.ui_city_required) else null,
                                shakeTrigger = profileShake,
                                onFocus = {
                                    session.recordSettingsInteraction(
                                        "Olive Branch",
                                        "Focused address: $it"
                                    )
                                }) {
                                    address = it
                                    showProfileErrors = false
                                }
                            Button(onClick = save@{
                                val invalidDob = !InputPolicy.validDob(birthday)
                                val invalidEmail = email.isNotBlank() && !InputPolicy.validEmail(email)
                                val invalidProfile = fullName.isBlank() || invalidDob || invalidEmail || !address.locationValid
                                showProfileErrors = invalidProfile
                                if (invalidProfile) {
                                    profileShake += 1
                                    if (!invalidDob && !invalidEmail) {
                                        session.saveSettings(
                                            fullName,
                                            affected,
                                            abuserName,
                                            birthday,
                                            situation,
                                            address,
                                            email = email,
                                            emailCommunicationConsent = email.isNotBlank() && emailConsent,
                                        )
                                    }
                                    return@save
                                }
                                session.saveSettings(
                                    fullName,
                                    affected,
                                    abuserName,
                                    birthday,
                                    situation,
                                    address,
                                    email = email,
                                    emailCommunicationConsent = email.isNotBlank() && emailConsent,
                                )
                            }, enabled = !session.busy, modifier = Modifier.fillMaxWidth().testTag("save_settings")) {
                                Text(
                                    stringResource(R.string.save_settings)
                                )
                            }
                        }
                    }
                    SettingsCategory.Password -> {
                        SettingsSection(uiText(R.string.change_account_password), targetId = "settings_card_password") {
                            Text(stringResource(R.string.your_username_cannot_be_changed))
                            val currentPasswordError = when {
                                currentPasswordRejected -> uiText(R.string.ui_incorrect_password)
                                passwordErrors && currentPassword.isEmpty() -> uiText(R.string.enter_your_current_password)
                                else -> null
                            }
                            val newPasswordError = when {
                                !passwordErrors -> null
                                !InputPolicy.passwordExcludesUsername(newPassword, profile.username) -> uiText(R.string.password_excludes_username)
                                !InputPolicy.validAccountPassword(newPassword, profile.username) -> uiText(R.string.ui_use_8_24_characters_with_a_letter_number_and_special_character)
                                else -> null
                            }
                            val confirmPasswordError = if (passwordErrors && confirmPassword != newPassword) uiText(R.string.the_new_passwords_do_not_match) else null
                            val passwordShakeTrigger = passwordShake + sessionErrorVersion
                            Field(
                                uiText(R.string.current_password),
                                currentPassword,
                                "current_password",
                                secret = true,
                                showSecretToggle = true,
                                enabled = !session.busy,
                                error = currentPasswordError,
                                shakeTrigger = passwordShakeTrigger,
                                onFocus = {
                                    session.recordSettingsInteraction(
                                        "Olive Branch",
                                        "Focused current password"
                                    )
                                }) {
                                    currentPassword = it.take(24)
                                    currentPasswordRejected = false
                                    passwordErrors = false
                                }
                            Field(
                                uiText(R.string.new_password),
                                newPassword,
                                "new_password",
                                secret = true,
                                showSecretToggle = true,
                                enabled = !session.busy,
                                error = newPasswordError,
                                shakeTrigger = passwordShakeTrigger,
                                onFocus = {
                                    session.recordSettingsInteraction(
                                        "Olive Branch",
                                        "Focused new password"
                                    )
                                }) {
                                    newPassword = it.take(24)
                                    passwordErrors = false
                                }
                            Field(
                                uiText(R.string.confirm_new_password),
                                confirmPassword,
                                "confirm_new_password",
                                secret = true,
                                showSecretToggle = true,
                                enabled = !session.busy,
                                error = confirmPasswordError,
                                shakeTrigger = passwordShakeTrigger,
                                onFocus = {
                                    session.recordSettingsInteraction(
                                        "Olive Branch",
                                        "Focused password confirmation"
                                    )
                                }) {
                                    confirmPassword = it.take(24)
                                    passwordErrors = false
                                }
                            Button(onClick = {
                                currentPasswordRejected = false
                                val validLocal = currentPassword.isNotEmpty() &&
                                    InputPolicy.validAccountPassword(newPassword, profile.username) &&
                                    confirmPassword == newPassword
                                passwordErrors = !validLocal
                                if (!validLocal) {
                                    passwordShake += 1
                                } else {
                                    pendingPasswordCheck = true
                                }
                                session.changePassword(
                                    currentPassword,
                                    newPassword,
                                    confirmPassword
                                )
                                currentPassword = ""
                                newPassword = ""
                                confirmPassword = ""
                            }, enabled = !session.busy, modifier = Modifier.fillMaxWidth().testTag("change_password")) {
                                Text(
                                    stringResource(R.string.change_password)
                                )
                            }
                            PasswordRecoverySyncSection(session)
                        }
                        if (userRole) {
                            SettingsSection(uiText(R.string.entry_pin_setup), targetId = "settings_card_entry_pin") {
                                SafeEntryPinSettings(session, entryPinDraft)
                            }
                            SettingsSection(uiText(R.string.change_trigger_word), targetId = "settings_card_trigger") {
                                val triggerError = if (triggerErrors && !InputPolicy.validTrigger(trigger)) uiText(R.string.ui_invalid_trigger) else null
                                val triggerPinError = when {
                                    triggerPinRejected -> uiText(R.string.enter_your_4_6_digit_pin)
                                    triggerErrors && !session.account.usesDeviceLock && !InputPolicy.validPin(pin) -> uiText(R.string.ui_invalid_pin)
                                    else -> null
                                }
                                val triggerShakeTrigger = triggerShake + sessionErrorVersion
                                Text(stringResource(if (session.account.usesDeviceLock) R.string.entry_verify_trigger else R.string.enter_your_current_device_pin_to_change_the_trigger_word_incorrect_attempts_count_toward_the_five_attempt_limit))
                                Field(
                                    uiText(R.string.new_trigger_word_or_phrase),
                                    trigger,
                                    "settings_trigger",
                                    secret = true,
                                    error = triggerError,
                                    shakeTrigger = triggerShakeTrigger,
                                    onFocus = {
                                        session.recordSettingsInteraction(
                                            "Olive Branch",
                                            "Focused trigger word"
                                        )
                                    }) {
                                        trigger = it.take(64)
                                        triggerErrors = false
                                    }
                                if (!session.account.usesDeviceLock) Field(
                                    uiText(R.string.current_pin),
                                    pin,
                                    "settings_pin",
                                    secret = true,
                                    numeric = true,
                                    error = triggerPinError,
                                    shakeTrigger = triggerShakeTrigger,
                                    onFocus = {
                                        session.recordSettingsInteraction(
                                            "Olive Branch",
                                            "Focused trigger-change PIN"
                                        )
                                    }) {
                                        pin = it.filter { c -> c in '0'..'9' }.take(6)
                                        triggerPinRejected = false
                                        triggerErrors = false
                                    }
                                Button(onClick = {
                                    triggerPinRejected = false
                                    val validLocal = InputPolicy.validTrigger(trigger) &&
                                        (session.account.usesDeviceLock || InputPolicy.validPin(pin))
                                    triggerErrors = !validLocal
                                    if (!validLocal) {
                                        triggerShake += 1
                                    } else if (!session.account.usesDeviceLock) {
                                        pendingTriggerCheck = true
                                    }
                                    if (session.account.usesDeviceLock) session.account.changeDeviceLockTrigger(trigger) else session.changeTrigger(
                                        trigger,
                                        pin
                                    )
                                    pin = ""
                                    trigger = ""
                                }, enabled = !session.busy, modifier = Modifier.fillMaxWidth().testTag("change_trigger")) {
                                    Text(
                                        stringResource(R.string.change_trigger_word)
                                    )
                                }
                            }
                        }
                    }
                    SettingsCategory.Privacy ->
                        SettingsSection(uiText(R.string.settings_category_privacy)) {
                            Column(Modifier.fillMaxWidth().walkthroughTarget("settings_privacy_capture_group"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(uiText(R.string.cover_emergency_help_title), style = MaterialTheme.typography.titleMedium)
                                Text(uiText(R.string.cover_emergency_help), style = MaterialTheme.typography.bodySmall)
                                SettingsDivider()
                                ScreenCaptureSetting(session.coverAccountId)
                            }
                            SettingsDivider()
                            Column(Modifier.fillMaxWidth().walkthroughTarget("settings_privacy_idle_group")) { IdleTimeoutSetting(session) }
                            SettingsDivider()
                            Column(Modifier.fillMaxWidth().walkthroughTarget("settings_privacy_cache_group"), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                            ) {
                                OliveIconBadge(Icons.Outlined.Cached, OliveTileColor.Sky, 32.dp)
                                Text(
                                    stringResource(R.string.documents_recent_cache_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f).semantics { heading() },
                                )
                                Switch(
                                    checked = session.media?.recentCachingEnabled == true,
                                    onCheckedChange = { enabled ->
                                        cacheUid?.let { session.media?.setRecentCachingPreference(it, enabled) }
                                    },
                                    enabled = cacheUid != null,
                                    modifier = Modifier.testTag("recent_file_caching"),
                                )
                            }
                            Text(
                                stringResource(R.string.documents_recent_cache_help),
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                            )
                            }
                        }
                    SettingsCategory.Permissions -> SafePermissionsSettings()
                }
                Status(session)
                AppVersionFooter()
            }
        }
        }
        com.olive.app.ui.shared.AppearancePullChain(
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp),
        )
    }

}

/**
 * Composes the idle timeout setting UI element.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
private fun IdleTimeoutSetting(session: SessionViewModel) {
    val uiText = rememberResourceText()
    val options = IdlePolicy.timeoutOptions
    var timeout by remember(session.coverAccountId) { mutableIntStateOf(session.idleTimeoutSeconds()) }
    val title = uiText(R.string.idle_lock_setting)
    /**
     * Computes duration.
     */
    fun duration(seconds: Int): String =
        if (seconds % 60 == 0) uiText(R.string.idle_lock_minutes, seconds / 60)
        else uiText(R.string.idle_lock_minutes_seconds, seconds / 60, seconds % 60)

    val currentDuration = duration(timeout)
    val selectedLabel = if (timeout <= 120) uiText(R.string.idle_lock_recommended, currentDuration) else currentDuration
    // Preserve the value-based overload's state lifecycle and discrete timeout choices.
    val sliderState = remember(options) {
        SliderState(
            options.indexOf(timeout).coerceAtLeast(0).toFloat(),
            options.size - 2,
            0f..options.lastIndex.toFloat(),
        )
    }
    sliderState.value = options.indexOf(timeout).coerceAtLeast(0).toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveIconBadge(Icons.Outlined.LockClock, OliveTileColor.Honey, 32.dp)
            Column(Modifier.weight(1f)) {
                Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(selectedLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        Slider(
            state = sliderState,
            onValueChange = { timeout = options[it.roundToInt().coerceIn(options.indices)] },
            onValueChangeFinished = {
                if (timeout != session.idleTimeoutSeconds()) session.setIdleTimeoutSeconds(timeout)
            },
            modifier = Modifier.fillMaxWidth().testTag("idle_timeout").semantics {
                contentDescription = title
                stateDescription = selectedLabel
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(duration(options.first()), style = MaterialTheme.typography.labelMedium, color = Muted)
            Text(duration(options.last()), style = MaterialTheme.typography.labelMedium, color = Muted)
        }
        Text(uiText(R.string.idle_lock_recommended_hint), style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}

/**
 * Composes the screen capture setting UI element.
 *
 * @param uid Firebase UID whose screen capture preference is edited, or null when no account is signed in.
 */
@Composable
internal fun ScreenCaptureSetting(uid: String?) {
    val context = LocalContext.current
    val label = stringResource(R.string.privacy_block_captures)
    var enabled by remember(uid) { mutableStateOf(ScreenCapturePreferences.enabled(context, uid)) }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        OliveIconBadge(Icons.Outlined.ScreenLockPortrait, OliveTileColor.Leaf, 32.dp)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.privacy_block_captures_help), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Switch(checked = enabled, enabled = !uid.isNullOrBlank(), onCheckedChange = { value ->
            uid?.let { ScreenCapturePreferences.setEnabled(context, it, value); enabled = value }
        }, modifier = Modifier.testTag("block_screen_captures").semantics { contentDescription = label })
    }
}

/**
 * Prompts the signed in user for their backup recovery password when encrypted access
 * must be unlocked via OPAQUE on a new or cleared device.
 *
 * @param session Active session ViewModel holding any pending unlock request.
 */
@Composable
internal fun PasswordRecoveryUnlockDialog(session: SessionViewModel) {
    val request = session.passwordRecoveryUnlockRequest ?: return
    var passwordInput by remember(request) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = {
            passwordInput = ""
            request.complete(null)
        },
        title = { Text(stringResource(R.string.password_recovery_unlock_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.password_recovery_unlock_prompt),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Field(
                    label = stringResource(R.string.password_recovery_account_password_label),
                    value = passwordInput,
                    tag = "password_recovery_unlock_input",
                    secret = true,
                    showSecretToggle = true,
                    enabled = true,
                ) { passwordInput = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pwd = passwordInput
                    passwordInput = ""
                    request.complete(pwd)
                },
                enabled = passwordInput.isNotEmpty(),
                modifier = Modifier.testTag("confirm_password_recovery_unlock"),
            ) {
                Text(stringResource(R.string.password_recovery_unlock_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = {
                passwordInput = ""
                request.complete(null)
            }) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

/**
 * Lets an already unlocked device finish a staged password recovery update using the current account password.
 *
 * @param session Shared session view model owning encrypted recovery state and actions.
 */
@Composable
internal fun PasswordRecoverySyncSection(session: SessionViewModel) {
    if (session.localMode) return
    var password by remember { mutableStateOf("") }
    Text(stringResource(R.string.password_recovery_sync_help), style = MaterialTheme.typography.bodyMedium)
    Field(
        label = stringResource(R.string.password_recovery_account_password_label),
        value = password, tag = "password_recovery_sync_password", secret = true,
        showSecretToggle = true, enabled = !session.busy,
    ) { password = it }
    Button(
        onClick = {
            val entered = password
            password = ""
            session.unlockWithPasswordRecovery(entered)
        },
        enabled = !session.busy && password.isNotEmpty(),
        modifier = Modifier.testTag("password_recovery_sync"),
    ) { Text(stringResource(R.string.password_recovery_sync)) }
}
