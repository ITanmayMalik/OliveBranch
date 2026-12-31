// Lets users change PIN and device lock options.
package com.olive.app.ui.users.user.account


import com.olive.app.ui.shared.rememberOliveInteraction
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.olivePageMove
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveNoMove
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.users.shared.onboarding.OnboardingTitle
import com.olive.app.ui.users.shared.onboarding.OnboardingGroup
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedContent
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveCard as Card
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.app.KeyguardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.security.InputPolicy
import com.olive.app.security.SafeEntryMethod
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.users.shared.auth.AppPinSetup
import com.olive.app.ui.users.shared.navigation.Field
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.Status
import com.olive.app.ui.users.shared.onboarding.OnboardingNavigation
import com.olive.app.ui.users.shared.onboarding.OnboardingProgress
import com.olive.app.ui.users.shared.onboarding.RequirementBullet

/**
 * The safety answer changes the recommendation, never silently chooses an unlock method.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun SafeEntrySetup(session: SessionViewModel) {
    var knowsPin by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var method by rememberSaveable { mutableStateOf<SafeEntryMethod?>(null) }
    val title =
        stringResource(if (method == SafeEntryMethod.APP_PIN) R.string.entry_new_pin else R.string.entry_setup_title)
    Box(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        val motionContext = LocalContext.current
        val motion = remember(motionContext) { isMotionEnabled(motionContext) }
        val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
        AnimatedContent(
            targetState = method == SafeEntryMethod.APP_PIN,
            transitionSpec = { if (!motion) OliveNoMove else olivePageMove(if (targetState == ltr) 1 else -1) },
            label = "entry setup step",
        ) { choosingPin ->
            if (choosingPin) {
                BackHandler { if (!session.busy) method = null }
                AppPinSetup(session) { method = null }
                return@AnimatedContent
            }
            val context = LocalContext.current
            val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
            FormColumn {
                OnboardingTitle(
                    stringResource(R.string.entry_setup_title),
                    stringResource(R.string.entry_setup_description),
                    stringResource(R.string.olive_branch),
                    icon = Icons.Outlined.Lock,
                )
                Text(
                    stringResource(R.string.entry_safety_question),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge
                )
                // Use the same full width outlined controls as the other onboarding choices.
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val colors = MaterialTheme.colorScheme
                    listOf(true, false).forEach { answer ->
                        val chosen = knowsPin == answer
                        // The entire answer is one radio item. The painted radio has no separate spoken node.
                        Surface(
                            modifier = Modifier.olivePress(rememberOliveInteraction(), !session.busy, depth = .018f)
                                .border(1.dp, if (chosen) colors.primary else colors.outline, OlivePill)
                                .oliveLayer(OliveLevel.Card, OlivePill),
                            shape = OlivePill,
                            color = if (chosen) colors.primary else ElevatedPaper,
                            contentColor = if (chosen) colors.onPrimary else colors.onSurface,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .selectable(
                                        selected = chosen,
                                        enabled = !session.busy,
                                        role = Role.RadioButton,
                                        onClick = { knowsPin = answer })
                                    .testTag(if (answer) "entry_knows_pin_yes" else "entry_knows_pin_no")
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                RadioButton(
                                    selected = chosen,
                                    onClick = null,
                                    enabled = !session.busy,
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = colors.onPrimary,
                                        unselectedColor = colors.outline,
                                    ),
                                    modifier = Modifier.clearAndSetSemantics {})
                                Text(
                                    stringResource(if (answer) R.string.entry_yes else R.string.entry_no),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f),
                                )
                                if (chosen) {
                                    Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.onPrimary)
                                }
                            }
                        }
                    }
                }
                knowsPin?.let { answer ->
                    val recommended = SafeEntryMethod.recommended(answer)
                    Text(
                        stringResource(R.string.entry_choose_method),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        stringResource(if (answer) R.string.entry_recommend_pin else R.string.entry_recommend_device),
                        modifier = Modifier.testTag("entry_recommendation")
                            .semantics { liveRegion = LiveRegionMode.Polite }, color = Muted
                    )
                    SafeEntryMethod.entries.forEach { choice ->
                        val label =
                            stringResource(if (choice == SafeEntryMethod.APP_PIN) R.string.entry_new_pin else R.string.entry_device_lock)
                        val buttonLabel = if (choice == recommended) stringResource(
                            R.string.entry_recommended,
                            label
                        ) else label
                        OutlinedButton(
                            onClick = {
                                if (choice == SafeEntryMethod.APP_PIN) method =
                                    choice else session.account.authenticateDeviceLock(enroll = true)
                            }, enabled = !session.busy && (choice == SafeEntryMethod.APP_PIN || secure),
                            modifier = Modifier.fillMaxWidth()
                                .testTag(if (choice == SafeEntryMethod.APP_PIN) "entry_choose_pin" else "entry_choose_device")
                        ) {
                            Text(buttonLabel)
                        }
                    }
                    Text(
                        stringResource(R.string.entry_device_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted
                    )
                    if (!secure) Text(
                        stringResource(R.string.entry_device_unavailable),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Status(session)
                OutlinedButton(
                    onClick = session.navigation::back,
                    enabled = !session.busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.back))
                }
            }
        }
    }
}

/**
 * Draws the device lock prompt for the user safe app.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onUseBackupPin Called when the user chooses to unlock with the backup PIN.
 */
@Composable
internal fun DeviceLockPrompt(
    session: SessionViewModel,
    onUseBackupPin: (() -> Unit)? = null,
) {
    // Rechecks Android device lock support when the security screen returns.
    LaunchedEffect(Unit) { session.account.authenticateDeviceLock() }
    FormColumn {
        OnboardingTitle(
            stringResource(R.string.entry_device_lock),
            stringResource(R.string.entry_unlock_description),
            stringResource(R.string.olive_branch),
            icon = Icons.Outlined.Fingerprint,
        )
        Text(stringResource(R.string.entry_device_description), color = Muted)
        Status(session)
        Button(
            onClick = { session.account.authenticateDeviceLock() }, enabled = !session.busy,
            modifier = Modifier.fillMaxWidth().testTag("device_lock_unlock")
        ) {
            Text(stringResource(R.string.entry_unlock))
        }
        if (onUseBackupPin != null) {
            OutlinedButton(
                onClick = onUseBackupPin,
                enabled = !session.busy,
                modifier = Modifier.fillMaxWidth().testTag("use_backup_pin"),
            ) {
                Text(stringResource(R.string.entry_use_backup_pin))
            }
        }
    }
}

/**
 * The account owner sets this private trigger personally on first login.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun TriggerSetup(session: SessionViewModel) {
    val uiText = rememberResourceText()
    var trigger by remember { mutableStateOf("") }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var shakeAttempt by rememberSaveable { mutableIntStateOf(0) }
    val valid = InputPolicy.validTrigger(trigger)
    FormColumn {
        OnboardingTitle(
            uiText(R.string.ui_set_your_private_entry),
            uiText(R.string.ui_choose_your_trigger_word),
            uiText(R.string.olive_branch),
            icon = Icons.Outlined.Lock,
        )
        OnboardingProgress(if (valid) 1 else 0, 1, 0, 1, listOf(valid))
        OnboardingGroup {
            Field(
                uiText(R.string.trigger_word_or_phrase),
                trigger,
                "trigger",
                secret = true,
                showSecretToggle = true,
                enabled = !session.busy,
                error = if (showErrors && !valid) uiText(R.string.ui_invalid_trigger) else null,
                shakeTrigger = shakeAttempt
            ) {
                trigger = it.take(64)
                showErrors = false
            }
            RequirementBullet(uiText(R.string.ui_3_64_characters), valid, trigger.isNotEmpty())
            Text(
                stringResource(R.string.trigger_word_phone_only),
                modifier = Modifier.testTag("trigger_setup_phone_only"),
                color = Muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Status(session)
        OnboardingNavigation(
            session.navigation::back,
            {
                showErrors = true
                if (valid) session.account.saveProvisionedTrigger(trigger)
                else shakeAttempt += 1
            },
            last = true,
            nextTag = "trigger_setup_submit",
            enabled = !session.busy
        )
    }
}

// Kept in memory for the lifetime of Settings, including when the Password tab is hidden.
internal class SafeEntryPinDraft {
    var currentPin by mutableStateOf("")
    var newPin by mutableStateOf("")
    var confirmation by mutableStateOf("")
}

/**
 * Both methods may be configured. Only the preferred method appears on a normal trigger.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onAddPin Opens PIN setup when no app PIN is saved yet.
 */
@Composable
internal fun SafeEntryMethodSettings(session: SessionViewModel, onAddPin: () -> Unit = {}) {
    var pendingMethod by remember { mutableStateOf<SafeEntryMethod?>(null) }
    /**
     * Selects the target.
     */
    fun select(method: SafeEntryMethod) {
        if (session.account.hasAppPin &&
            (session.account.preferredEntryMethod == SafeEntryMethod.APP_PIN || !session.account.phoneHasLock)
        ) pendingMethod = method
        else session.account.setSafeEntryMethod(method, "")
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
        Text(
            stringResource(R.string.entry_choose_method),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        Text(
            stringResource(R.string.settings_entry_hint),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
    }
    val current = session.account.preferredEntryMethod
    val phoneHasLock = session.account.phoneHasLock
    Column(
        Modifier.fillMaxWidth().selectableGroup().testTag("entry_current_method"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        SettingsChoiceCard(
            title = stringResource(R.string.entry_device_lock),
            icon = Icons.Outlined.Fingerprint,
            tint = OliveTileColor.Plum,
            selected = current == SafeEntryMethod.DEVICE_LOCK,
            enabled = !session.busy && phoneHasLock,
            onSelect = { if (current != SafeEntryMethod.DEVICE_LOCK) select(SafeEntryMethod.DEVICE_LOCK) },
            modifier = Modifier.testTag("entry_use_device"),
            subtitle = stringResource(
                if (phoneHasLock) R.string.settings_entry_device_info else R.string.entry_device_unavailable
            ),
        )
        // Without a saved PIN there is nothing to switch to; the Password page is where one is made.
        if (session.account.hasAppPin || current == SafeEntryMethod.APP_PIN) SettingsChoiceCard(
            title = stringResource(R.string.profile_pin_title),
            icon = Icons.Outlined.Pin,
            tint = OliveTileColor.Honey,
            selected = current == SafeEntryMethod.APP_PIN,
            enabled = !session.busy,
            onSelect = { if (current != SafeEntryMethod.APP_PIN) select(SafeEntryMethod.APP_PIN) },
            modifier = Modifier.testTag("entry_use_pin"),
        )
    }
    if (!session.account.hasAppPin && current != SafeEntryMethod.APP_PIN) OliveSection {
        OliveRow(
            stringResource(R.string.fb_home3_add_pin),
            Modifier.testTag("entry_add_pin"),
            subtitle = stringResource(R.string.fb_home3_add_pin_info),
            icon = Icons.Outlined.Pin,
            iconTint = OliveTileColor.Honey,
            divider = false,
            enabled = !session.busy,
            onClick = onAddPin,
        )
    }
    pendingMethod?.let { method ->
        var pin by remember { mutableStateOf("") }
        var showPinError by remember { mutableStateOf(false) }
        var localShake by remember { mutableIntStateOf(0) }
        val errorText = if (showPinError && !InputPolicy.validPin(pin)) stringResource(R.string.ui_invalid_pin) else null
        AlertDialog(
            onDismissRequest = { pendingMethod = null },
            title = { Text(stringResource(R.string.entry_choose_method)) },
            text = {
                Field(
                    stringResource(R.string.current_device_pin),
                    pin,
                    "current_device_pin",
                    secret = true,
                    numeric = true,
                    showSecretToggle = true,
                    error = errorText,
                    shakeTrigger = localShake + session.inputErrorVersion,
                ) {
                    pin = it.filter(Char::isDigit).take(6)
                    showPinError = false
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!InputPolicy.validPin(pin)) {
                            showPinError = true
                            localShake += 1
                            return@TextButton
                        }
                        session.account.setSafeEntryMethod(method, pin)
                        pendingMethod = null
                    },
                    enabled = !session.busy,
                    modifier = Modifier.testTag("confirm_entry_method"),
                ) { Text(stringResource(R.string.next)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingMethod = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/**
 * Composes the safe entry PIN settings UI element.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun SafeEntryPinSettings(session: SessionViewModel, draft: SafeEntryPinDraft) = with(draft) {
    val text = rememberResourceText()
    var showErrors by remember { mutableStateOf(false) }
    var shakeAttempt by remember { mutableIntStateOf(0) }
    var pendingPinCheck by remember { mutableStateOf(false) }
    var currentPinRejected by remember { mutableStateOf(false) }
    val sessionErrorVersion = session.inputErrorVersion
    var lastSeenErrorVersion by remember { mutableIntStateOf(sessionErrorVersion) }
    LaunchedEffect(sessionErrorVersion) {
        if (sessionErrorVersion > lastSeenErrorVersion) {
            lastSeenErrorVersion = sessionErrorVersion
            if (pendingPinCheck) {
                currentPinRejected = true
                pendingPinCheck = false
                showErrors = true
            }
        }
    }
    val currentRequired = session.account.canUseAppPin
    val currentPinError = when {
        currentPinRejected -> text(R.string.enter_your_4_6_digit_pin)
        showErrors && currentRequired && !InputPolicy.validPin(currentPin) -> text(R.string.ui_invalid_pin)
        else -> null
    }
    val newPinError = if (showErrors && !InputPolicy.validPin(newPin)) text(R.string.ui_invalid_pin) else null
    val confirmPinError = if (showErrors && confirmation != newPin) text(R.string.ui_pins_differ) else null
    val pinShakeTrigger = shakeAttempt + sessionErrorVersion
    if (currentRequired) Field(
        text(R.string.current_device_pin), currentPin, "current_device_pin",
        secret = true, numeric = true, showSecretToggle = true, enabled = !session.busy,
        error = currentPinError, shakeTrigger = pinShakeTrigger,
    ) {
        currentPin = it.filter(Char::isDigit).take(6)
        currentPinRejected = false
        showErrors = false
    }
    Field(
        text(R.string.new_device_pin),
        newPin,
        "new_device_pin",
        secret = true,
        numeric = true,
        showSecretToggle = true,
        enabled = !session.busy,
        error = newPinError,
        shakeTrigger = pinShakeTrigger,
    ) {
        newPin = it.filter(Char::isDigit).take(6)
        showErrors = false
    }
    Field(
        text(R.string.confirm_new_device_pin),
        confirmation,
        "confirm_new_device_pin",
        secret = true,
        numeric = true,
        showSecretToggle = true,
        enabled = !session.busy,
        error = confirmPinError,
        shakeTrigger = pinShakeTrigger,
    ) {
        confirmation = it.filter(Char::isDigit).take(6)
        showErrors = false
    }
    /**
     * Validates the form before saving a new backup PIN or entry method.
     *
     * @param usePin Whether to use PIN.
     */
    fun save(usePin: Boolean) {
        currentPinRejected = false
        val validLocal = (!currentRequired || InputPolicy.validPin(currentPin)) &&
            InputPolicy.validPin(newPin) &&
            confirmation == newPin
        showErrors = !validLocal
        if (!validLocal) {
            shakeAttempt += 1
        } else {
            pendingPinCheck = true
        }
        session.account.saveSafeEntryPin(currentPin, newPin, confirmation, usePin)
        currentPin = ""
        newPin = ""
        confirmation = ""
    }
    // A current PIN is optional only when Android device lock is the main entry method.
    if (session.account.preferredEntryMethod == SafeEntryMethod.DEVICE_LOCK) {
        OutlinedButton(
            onClick = { save(false) },
            enabled = !session.busy,
            modifier = Modifier.fillMaxWidth().testTag("entry_save_backup")
        ) {
            Text(stringResource(R.string.entry_save_backup))
        }
    }
    Button(
        onClick = { save(true) },
        enabled = !session.busy,
        modifier = Modifier.fillMaxWidth()
            .testTag(if (session.account.preferredEntryMethod == SafeEntryMethod.APP_PIN) "change_device_pin" else "entry_save_use_pin")
    ) {
        Text(stringResource(R.string.entry_save_use_pin))
    }
}

/**
 * UI sizing/text, this back action keeps Material button sizing and localized text rather than a custom fixed size.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun SafeBack(session: SessionViewModel) {
    TextButton(
        onClick = session.navigation::back,
        modifier = Modifier.testTag("safe_home")
    ) {
        Icon(Icons.AutoMirrored.Outlined.ArrowBack, null)
        Text(stringResource(R.string.back))
    }
}
