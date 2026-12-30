// The lock page of accounts without a cover, and the settings button that changes the lock.
package com.olive.app.ui.users.shared.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.security.InputPolicy
import com.olive.app.ui.session.AppLockStage
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.users.shared.navigation.Field
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.onboarding.OnboardingTitle
import com.olive.app.ui.users.user.dashboard.SignOutConfirmDialog

/**
 * SAFE CONTACTS, STAFF AND ADMINS, the only page composed while their app is locked. It names no person,
 * message or alert.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun AppLockScreen(session: SessionViewModel) {
    val lock = session.appLock
    if (lock.signingOut) {
        val signingOut = stringResource(R.string.app_lock_signing_out)
        FormColumn {
            LockTitle(session, signingOut, "")
            CircularProgressIndicator(
                Modifier.align(Alignment.CenterHorizontally).semantics { contentDescription = signingOut },
            )
        }
        return
    }
    when (lock.stage) {
        AppLockStage.Unlock -> if (session.account.hasAppPin) PinEntryForm(
            challenge = 0,
            expectedLength = session.account.appPinLength,
            busy = lock.busy,
            isOpen = { session.screen == SessionScreen.Locked && lock.stage == AppLockStage.Unlock },
            errorVersion = lock.errorVersion,
            onError = lock::fail,
            onSubmit = lock::submitPin,
            below = { LockHelp(session, R.string.app_lock_forgot) },
        ) { LockStatus(session) } else PhoneUnlock(session)
        AppLockStage.Confirm -> ConfirmOwner(session)
        AppLockStage.Setup -> ChooseLock(session)
    }
}

/** Opens the phone's own lock at once, and again from the button. */
@Composable
private fun PhoneUnlock(session: SessionViewModel) {
    val lock = session.appLock
    LaunchedEffect(Unit) { lock.usePhoneLock() }
    FormColumn {
        LockTitle(session, stringResource(R.string.app_lock_title), stringResource(R.string.app_lock_phone_help), phone = true)
        LockStatus(session)
        Button(
            onClick = lock::usePhoneLock,
            enabled = !lock.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("app_lock_phone_unlock"),
        ) { Text(stringResource(R.string.a11y_unlock)) }
        LockHelp(session, R.string.app_lock_cannot_unlock)
    }
}

/** An account that was signed in before app locks existed proves who is holding the phone. */
@Composable
private fun ConfirmOwner(session: SessionViewModel) {
    val lock = session.appLock
    var password by remember { mutableStateOf("") }
    FormColumn {
        LockTitle(
            session, stringResource(R.string.app_lock_confirm_title), stringResource(R.string.app_lock_confirm_body),
        )
        if (session.account.phoneHasLock) PhoneLockChoice(session)
        OliveSection {
            Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                Text(
                    stringResource(R.string.app_lock_password_help),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Field(
                    stringResource(R.string.password), password, "app_lock_password",
                    secret = true, showSecretToggle = true, enabled = !lock.busy, shakeTrigger = lock.errorVersion,
                ) {
                    password = it.take(128)
                    lock.clearMessage()
                }
                Button(
                    onClick = {
                        lock.confirmPassword(password)
                        password = ""
                    },
                    enabled = !lock.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("app_lock_confirm"),
                ) { Text(stringResource(R.string.app_lock_confirm)) }
            }
        }
        LockStatus(session)
        LockHelp(session, R.string.app_lock_cannot_unlock)
    }
}

/** Chooses a PIN or the phone's own lock. */
@Composable
private fun ChooseLock(session: SessionViewModel) {
    val lock = session.appLock
    var pin by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var showErrors by remember { mutableStateOf(false) }
    FormColumn {
        LockTitle(session, stringResource(R.string.app_lock_setup_title), stringResource(R.string.app_lock_setup_body))
        OliveSection {
            Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                Field(
                    stringResource(R.string.str_4_6_digit_pin), pin, "app_lock_new_pin",
                    secret = true, numeric = true, showSecretToggle = true, enabled = !lock.busy,
                    error = if (showErrors && !InputPolicy.validPin(pin)) stringResource(R.string.ui_invalid_pin) else null,
                    shakeTrigger = lock.errorVersion,
                ) {
                    pin = it.filter(Char::isDigit).take(6)
                    showErrors = false
                }
                Field(
                    stringResource(R.string.confirm_pin), confirmation, "app_lock_confirm_pin",
                    secret = true, numeric = true, showSecretToggle = true, enabled = !lock.busy,
                    error = if (showErrors && confirmation != pin) stringResource(R.string.ui_pins_differ) else null,
                    shakeTrigger = lock.errorVersion,
                ) {
                    confirmation = it.filter(Char::isDigit).take(6)
                    showErrors = false
                }
                Button(
                    onClick = {
                        showErrors = true
                        lock.savePin(pin, confirmation)
                    },
                    enabled = !lock.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("app_lock_save_pin"),
                ) { Text(stringResource(R.string.app_lock_save_pin)) }
            }
        }
        if (session.account.phoneHasLock) PhoneLockChoice(session)
        LockStatus(session)
        if (lock.changing) OutlinedButton(
            onClick = lock::cancelChange,
            enabled = !lock.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("app_lock_keep"),
        ) { Text(stringResource(R.string.cancel)) } else LockHelp(session, null)
    }
}

/** Offers the phone's own lock, and says who could then open the app. */
@Composable
private fun PhoneLockChoice(session: SessionViewModel) = OliveSection {
    Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        Text(stringResource(R.string.app_lock_phone_choice), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(
            onClick = session.appLock::usePhoneLock,
            enabled = !session.appLock.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("app_lock_use_phone"),
        ) { Text(stringResource(R.string.app_lock_use_phone)) }
    }
}

@Composable
private fun LockTitle(
    session: SessionViewModel, title: String, body: String, phone: Boolean = false,
) = OnboardingTitle(
    title, body,
    stringResource(if (session.accountRole == AccountRole.SAFE_CONTACT) R.string.olive_branch else R.string.olive_tree),
    icon = if (phone) Icons.Outlined.Fingerprint else Icons.Outlined.Lock,
)

/** Says what went wrong. It never shows a message left by a private page. */
@Composable
private fun LockStatus(session: SessionViewModel) {
    session.appLock.message?.let {
        Text(
            it,
            Modifier.fillMaxWidth().testTag("app_lock_message").semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

/** A forgotten lock is replaced by signing out and in again, which also deletes what was not sent. */
@Composable
private fun LockHelp(session: SessionViewModel, title: Int?) {
    var confirmSignOut by remember { mutableStateOf(false) }
    if (confirmSignOut) SignOutConfirmDialog(session::signOut) { confirmSignOut = false }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        if (title != null) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.app_lock_sign_out_help), style = MaterialTheme.typography.bodyMedium)
            if (session.accountRole == AccountRole.ADMIN) Text(
                stringResource(R.string.app_lock_sign_out_admin),
                Modifier.testTag("app_lock_admin_warning"),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        OutlinedButton(
            onClick = { confirmSignOut = true },
            enabled = !session.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("app_lock_sign_out"),
        ) { Text(stringResource(R.string.sign_out)) }
    }
}

/** Settings row that asks for the current lock and then offers a new one. */
@Composable
internal fun ChangeAppLockButton(session: SessionViewModel) {
    if (session.accountRole == AccountRole.USER) return
    OliveSection(title = stringResource(R.string.app_lock_settings)) {
        Column(Modifier.fillMaxWidth().padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            Text(stringResource(R.string.app_lock_change_help), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(
                onClick = session.appLock::startChange,
                enabled = !session.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("app_lock_change"),
            ) { Text(stringResource(R.string.app_lock_change)) }
        }
    }
}
