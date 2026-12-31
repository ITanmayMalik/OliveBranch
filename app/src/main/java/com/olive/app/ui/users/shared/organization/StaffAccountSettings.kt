// All safe app roles, shows staff and admin account settings and the live organization map.
package com.olive.app.ui.users.shared.organization

import androidx.compose.ui.platform.LocalContext
import com.olive.app.data.errors.errorWithReason
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.security.InputPolicy
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.onboarding.*
import com.olive.app.ui.users.user.location.InteractiveLocationMap
import com.olive.app.ui.users.user.account.SettingsCategory
import com.olive.app.ui.users.user.account.SettingsHeading
import com.olive.app.ui.users.user.account.SettingsTabs
import com.olive.app.ui.users.user.account.UpdateAppSection
import com.olive.app.ui.users.user.account.AccountDevicesSection
import com.olive.app.ui.users.user.account.accountSettingsTabs


/**
 * Shows profile and password settings for staff and admin accounts.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onBack Callback invoked when the user navigates back.
 * @param initialTab Tab shown when the page opens.
 */
@Composable
internal fun StaffAccountSettings(
    session: SessionViewModel,
    onBack: () -> Unit,
    initialTab: SettingsCategory = SettingsCategory.Profile,
) {
    val uiText = rememberResourceText()
    val profile = session.profile ?: return
    var fullName by remember(profile) { mutableStateOf(profile.fullName) }
    var birthday by rememberBirthdayInput(profile.dob)
    var profileErrors by remember(profile) { mutableStateOf(false) }
    var profileShake by remember { mutableIntStateOf(0) }
    var email by remember(profile) { mutableStateOf(profile.email) }
    var phone by remember(profile) { mutableStateOf(profile.phone) }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var passwordErrors by remember { mutableStateOf(false) }
    var passwordShake by remember { mutableIntStateOf(0) }
    var pendingPasswordCheck by remember { mutableStateOf(false) }
    var currentPasswordRejected by remember { mutableStateOf(false) }
    val wrongPassword = stringResource(R.string.err_current_password)
    val sessionErrorVersion = session.inputErrorVersion
    var lastSeenErrorVersion by remember { mutableIntStateOf(sessionErrorVersion) }
    LaunchedEffect(sessionErrorVersion) {
        if (sessionErrorVersion > lastSeenErrorVersion) {
            lastSeenErrorVersion = sessionErrorVersion
            if (pendingPasswordCheck) {
                // An offline phone or a full one must not read as a wrong password.
                currentPasswordRejected = session.message == wrongPassword
                pendingPasswordCheck = false
                passwordErrors = true
            }
        }
    }
    var selectedTab by rememberSaveable(session.coverAccountId) { mutableStateOf(initialTab) }
    val emailValid = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    LaunchedEffect(session.coverAccountId, session.localMode) {
        if (!session.localMode && session.coverAccountId != null) {
            session.refreshPasswordRecovery()
        }
    }
    OlivePrivateDesign {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                OliveTopBar(
                    // The appearance cord hangs from the end of this bar; touches pass through the upper cord.
                    title = { SettingsHeading() },
                    leading = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiText(R.string.ui_back))
                        }
                    },
                )
                SettingsTabs(
                    accountSettingsTabs,
                    selectedTab,
                    // The appearance cord hangs over the end of this row, so no tab may sit under it.
                    Modifier.padding(start = OliveSpace.lg, end = 64.dp, bottom = OliveSpace.sm),
                ) { selectedTab = it }
                FormColumn(scrollResetKey = selectedTab) {
                    // Each tab rises into place when chosen.
                    key(selectedTab) {
                    Column(Modifier.fillMaxWidth().oliveAppear(0), verticalArrangement = Arrangement.spacedBy(OliveSpace.xl)) {
                    when (selectedTab) {
                        SettingsCategory.Permissions -> SafePermissionsSettings()
                        SettingsCategory.Profile -> {
                            SettingsGroup(uiText(R.string.settings_category_profile)) {
                                Field(
                                    uiText(R.string.full_name),
                                    fullName,
                                    "staff_account_settings_name",
                                    enabled = !session.account.busy,
                                    error = if (profileErrors && fullName.isBlank()) uiText(R.string.ui_name_required) else null,
                                    shakeTrigger = profileShake,
                                ) {
                                    fullName = it.take(120)
                                    profileErrors = false
                                }
                                BirthdayPicker(
                                    birthday,
                                    "staff_account_settings_dob",
                                    !session.account.busy,
                                    profileErrors,
                                    shakeTrigger = profileShake,
                                ) { birthday = it }
                            }
                            SettingsGroup(uiText(R.string.ui_contact_details)) {
                                Field(
                                    uiText(R.string.ui_email),
                                    email,
                                    "staff_account_settings_email",
                                    enabled = !session.account.busy,
                                    error = if (profileErrors && !emailValid) uiText(R.string.ui_invalid_email) else null,
                                    shakeTrigger = profileShake,
                                ) {
                                    email = it.take(254)
                                    profileErrors = false
                                }
                                Field(
                                    uiText(R.string.ui_phone_optional),
                                    phone,
                                    "staff_account_settings_phone",
                                    enabled = !session.account.busy,
                                ) { phone = it.take(40) }
                            }
                            Button(
                                onClick = {
                                    val validProfile = fullName.isNotBlank() && InputPolicy.validDob(birthday) && emailValid
                                    profileErrors = !validProfile
                                    if (!validProfile) profileShake += 1
                                    session.updateOrganizationProfile(fullName, birthday, email, phone)
                                },
                                enabled = !session.account.busy,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.save_profile)) }
                        }
                    else -> {
                    com.olive.app.ui.users.shared.auth.ChangeAppLockButton(session)
                    SettingsGroup(uiText(R.string.change_password)) {
                        val currentError = when {
                            currentPasswordRejected -> wrongPassword
                            passwordErrors && currentPassword.isEmpty() -> uiText(R.string.enter_your_current_password)
                            else -> null
                        }
                        val newPasswordError = when {
                            !passwordErrors -> null
                            !InputPolicy.passwordExcludesUsername(newPassword, profile.username) -> uiText(R.string.password_excludes_username)
                            !InputPolicy.validAccountPassword(newPassword, profile.username) -> uiText(R.string.ui_use_8_24_characters_with_a_letter_number_and_special_character)
                            else -> null
                        }
                        val confirmError = if (passwordErrors && confirmation != newPassword) uiText(R.string.the_new_passwords_do_not_match) else null
                        val passwordShakeTrigger = passwordShake + sessionErrorVersion
                        Field(
                            uiText(R.string.current_password),
                            currentPassword,
                            "organization_current_password",
                            secret = true,
                            showSecretToggle = true,
                            enabled = !session.account.busy,
                            error = currentError,
                            shakeTrigger = passwordShakeTrigger,
                        ) {
                            currentPassword = it.take(128)
                            currentPasswordRejected = false
                            passwordErrors = false
                        }
                        Field(
                            uiText(R.string.new_password),
                            newPassword,
                            "organization_new_password",
                            secret = true,
                            showSecretToggle = true,
                            enabled = !session.account.busy,
                            error = newPasswordError,
                            shakeTrigger = passwordShakeTrigger,
                        ) {
                            newPassword = it.take(24)
                            passwordErrors = false
                        }
                        Field(
                            uiText(R.string.confirm_new_password),
                            confirmation,
                            "organization_confirm_password",
                            secret = true,
                            showSecretToggle = true,
                            enabled = !session.account.busy,
                            error = confirmError,
                            shakeTrigger = passwordShakeTrigger,
                        ) {
                            confirmation = it.take(24)
                            passwordErrors = false
                        }
                        Button(
                            onClick = {
                                currentPasswordRejected = false
                                val validLocal = currentPassword.isNotEmpty() &&
                                    InputPolicy.validAccountPassword(newPassword, profile.username) &&
                                    confirmation == newPassword
                                passwordErrors = !validLocal
                                if (!validLocal) {
                                    passwordShake += 1
                                } else {
                                    pendingPasswordCheck = true
                                }
                                session.changePassword(currentPassword, newPassword, confirmation)
                            },
                            enabled = !session.account.busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.change_password)) }
                    }.also {
                        if (!session.localMode) SettingsGroup(uiText(R.string.devices_title)) { AccountDevicesSection(session) }
                    }
                    }
                }
                    }
                    }
                Status(session)
                UpdateAppSection()
                AppVersionFooter()
                }
            }
            com.olive.app.ui.shared.AppearancePullChain(
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp),
            )
        }
    }
}

/** One raised card of related settings. */
@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    OliveSection(title = title) {
        Column(Modifier.fillMaxWidth().padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg), content = content)
    }
}

// All safe app roles, collects staff and admin setup details.

/**
 * Staff and administrators complete organization contact details on first login.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun OrganizationProfileSetup(session: SessionViewModel) {
    val uiText = rememberResourceText()
    val existing = session.account.setupProfile
    var fullName by remember(existing) { mutableStateOf(existing?.fullName.orEmpty()) }
    var birthday by rememberBirthdayInput(existing?.dob.orEmpty())
    val dob = birthday
    var email by remember(existing) { mutableStateOf(existing?.email.orEmpty()) }
    var phone by remember(existing) { mutableStateOf(existing?.phone.orEmpty()) }
    var page by rememberSaveable(existing?.username) { mutableIntStateOf(0) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var shakeAttempt by rememberSaveable { mutableIntStateOf(0) }
    val pages = listOf(uiText(R.string.ui_personal_details), uiText(R.string.ui_contact_details))
    val emailValid = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val required = listOf(fullName.isNotBlank(), InputPolicy.validDob(dob), emailValid)
    /**
     * Enables the next button only when every field on the current setup page is valid.
     */
    fun pageValid() =
        if (page == 0) fullName.isNotBlank() && InputPolicy.validDob(dob) else emailValid
    FormColumn {
        Heading(
            uiText(
                R.string.ui_complete_your_value_profile,
                session.account.role.localizedTitle(uiText)
            ), pages[page], uiText(R.string.olive_tree)
        )
        OnboardingProgress(
            required.count { it }, required.size, page, pages.size,
            listOf(fullName.isNotBlank() && InputPolicy.validDob(dob), emailValid)
        )
        // Only continue when page is 0.
        if (page == 0) {
            Field(
                uiText(R.string.full_name_required),
                fullName,
                "organization_full_name",
                enabled = !session.account.busy,
                error = if (showErrors && fullName.isBlank()) uiText(R.string.ui_name_required) else null,
                shakeTrigger = shakeAttempt
            ) {
                fullName = it.take(120)
                showErrors = false
            }
            BirthdayPicker(
                birthday, "organization_dob", !session.account.busy, showErrors, shakeTrigger = shakeAttempt,
            ) { birthday = it }
        } else {
            Field(
                uiText(R.string.ui_email_required),
                email,
                "organization_email",
                enabled = !session.account.busy,
                error = if (showErrors && !emailValid) uiText(R.string.ui_invalid_email) else null,
                shakeTrigger = shakeAttempt
            ) {
                email = it.take(254)
                showErrors = false
            }
            Field(
                uiText(R.string.ui_phone_optional),
                phone,
                "organization_phone",
                enabled = !session.account.busy
            ) { phone = it.take(40) }
        }
        Status(session)
        OnboardingNavigation(
            back = {
                showErrors = false
                if (page > 0) page-- else session.navigation.back()
            },
            next = {
                showErrors = true
                if (pageValid()) {
                    showErrors = false
                    if (page == pages.lastIndex) session.saveOrganizationProfile(
                        fullName,
                        dob,
                        email,
                        phone
                    ) else page++
                } else {
                    shakeAttempt += 1
                }
            },
            last = page == pages.lastIndex,
            nextTag = if (page == pages.lastIndex) "organization_profile_submit" else "onboarding_next",
            enabled = !session.account.busy
        )
    }
}

// Shows every available user location on the protected organization map.

/**
 * Opens the organization feed and draws each user as a red live or last known marker.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onBack Callback invoked when the user navigates back.
 */
@Composable
internal fun OrganizationMap(session: SessionViewModel, onBack: () -> Unit, initialFollowUid: String? = null) {
    BackHandler(onBack = onBack)
    DisposableEffect(session.coverAccountId, session.accountRole) {
        session.adminLocationMap.open(session.accountRole)
        onDispose(session.adminLocationMap::close)
    }
    val state = session.adminLocationMap.state
    val now = rememberFreshnessClock(state.points)
    val points = rememberFreshPoints(state.points, now)
    Box(Modifier.fillMaxSize().testTag("organization_location_map")) {
        InteractiveLocationMap(
            points = points,
            ownPointUid = null,
            detailsOnlyForSelectedPoint = true,
            userSearchEnabled = true,
            initialFollowUid = initialFollowUid,
            modifier = Modifier.fillMaxSize(),
        )
        val topBarShape = MaterialTheme.shapes.large
        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(OliveSpace.lg)
                .widthIn(max = 280.dp)
                .oliveLayer(OliveLevel.Floating, topBarShape),
            shape = topBarShape,
            color = RaisedPaper,
            contentColor = Ink,
        ) {
            Row(
                Modifier.padding(end = OliveSpace.lg).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("organization_map_back")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                }
                Text(
                    stringResource(R.string.organization_live_map),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
            }
        }
        val context = LocalContext.current
        // The person this map was opened for, named because the map can follow someone else later.
        points.firstOrNull { it.uid == initialFollowUid && !it.live }?.let { point ->
            Surface(
                modifier = Modifier.align(Alignment.TopStart)
                    .padding(start = OliveSpace.lg, end = OliveSpace.lg, top = OliveSpace.lg + 48.dp + OliveSpace.sm)
                    .oliveLayer(OliveLevel.Card, OlivePill)
                    .testTag("organization_map_last_known"),
                shape = OlivePill,
                color = RaisedPaper,
                contentColor = Ink,
            ) {
                Text(
                    "${point.name} · ${lastKnownText(context, point.updatedAt, now)}",
                    Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        val status = state.error?.let { context.errorWithReason(R.string.err_map_load, it) } ?: if (!state.loading && state.points.isEmpty())
            stringResource(R.string.organization_location_feed_empty) else null
        status?.let {
            val statusShape = MaterialTheme.shapes.large
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(OliveSpace.lg)
                    .fillMaxWidth()
                    .oliveEaseIn()
                    .oliveLayer(OliveLevel.Floating, statusShape),
                shape = statusShape,
                color = RaisedPaper,
                contentColor = Ink,
            ) {
                AccessibleMessage(
                    it,
                    modifier = Modifier.padding(OliveSpace.lg),
                    color = if (state.error != null) MaterialTheme.colorScheme.error else Muted,
                )
            }
        }
    }
}
