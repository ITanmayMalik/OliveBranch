// All account roles: the device list in the private settings and the dialogs about devices.
package com.olive.app.ui.users.user.account

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountDevice
import com.olive.app.data.account.AccountRole
import com.olive.app.security.InputPolicy
import com.olive.app.ui.session.SessionAccountDevices
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.users.shared.navigation.Field
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.util.Date
import kotlinx.coroutines.launch

@Composable
private fun deviceName(device: AccountDevice): String = device.name.ifBlank {
    stringResource(
        when (device.platform) {
            "APP" -> R.string.devices_phone
            "WEB" -> R.string.devices_web
            else -> R.string.devices_unknown
        }
    )
}

@Composable
private fun deviceTime(at: Long?): String {
    val context: Context = LocalContext.current
    return at?.let { "${DateFormat.getMediumDateFormat(context).format(Date(it))} ${DateFormat.getTimeFormat(context).format(Date(it))}" }
        ?: stringResource(R.string.devices_time_unknown)
}

/**
 * Lists every phone and browser on the account.
 *
 * @param session Shared session view model owning the devices.
 */
@Composable
internal fun AccountDevicesSection(session: SessionViewModel) {
    val state = session.runtime.accountDevices
    val scope = rememberCoroutineScope()
    LaunchedEffect(session.coverAccountId) { state.refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        Text(stringResource(R.string.devices_help))
        val devices = state.devices
        if (state.loadFailed) {
            Text(
                stringResource(R.string.devices_load_failed),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(
                onClick = { scope.launch { state.refresh() } },
                Modifier.heightIn(min = 48.dp).testTag("devices_retry"),
            ) { Text(stringResource(R.string.retry)) }
        } else if (devices == null) Text(stringResource(R.string.devices_loading))
        devices?.forEachIndexed { index, device ->
            if (index > 0) SettingsDivider()
            DeviceRow(device, enabled = !state.working) {
                state.error = null
                state.removing = device
            }
        }
    }
}

@Composable
private fun DeviceRow(device: AccountDevice, enabled: Boolean, onRemove: () -> Unit) {
    val name = deviceName(device)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            val mark = if (device.thisDevice) R.string.devices_this else if (device.warn) R.string.devices_new else null
            mark?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
            Text(
                if (device.keyOnly) stringResource(R.string.devices_key_only, deviceTime(device.firstSeenAt))
                else stringResource(R.string.devices_seen, deviceTime(device.firstSeenAt), deviceTime(device.lastSeenAt)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!device.thisDevice) {
            val label = stringResource(R.string.devices_remove_named, name)
            OutlinedButton(
                onClick = onRemove,
                enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label }
                    .testTag("devices_remove_${device.id}"),
            ) { Text(stringResource(R.string.devices_remove)) }
        }
    }
}

/**
 * Asks about new devices and handles a removal. It draws nothing over a cover or a locked screen.
 *
 * @param session Shared session view model owning the devices.
 */
@Composable
internal fun AccountDeviceDialogs(session: SessionViewModel) {
    val state = session.runtime.accountDevices
    val open = state.open
    LaunchedEffect(open, session.coverAccountId) { if (open) state.opened() }
    if (!open) return
    val removing = state.removing
    val question = state.question
    when {
        state.needsSignIn && !state.signInLater -> PasswordDialog(
            state, stringResource(R.string.devices_signed_out_title), stringResource(R.string.devices_sign_in),
            stringResource(R.string.devices_later), state::signInLater, state::signInAgain,
        ) { SignedOutText(state.lostWhileRemoving, session.accountRole) }
        removing != null -> PasswordDialog(
            state, stringResource(R.string.devices_remove_title, deviceName(removing)), stringResource(R.string.devices_remove),
            stringResource(R.string.cancel), { state.removing = null }, { state.remove(removing, it) },
        ) { RemoveDeviceText(session.accountRole) }
        state.changingPassword -> ChangePasswordDialog(session)
        state.removed || state.signedBackIn -> AlertDialog(
            onDismissRequest = state::closeNotice,
            title = { Text(stringResource(R.string.devices_title)) },
            text = {
                Text(stringResource(if (state.removed) R.string.devices_removed else R.string.devices_signed_back_in))
            },
            confirmButton = {
                Button(
                    onClick = { state.closeNotice(); state.changingPassword = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("devices_change_password"),
                ) { Text(stringResource(R.string.change_password)) }
            },
            dismissButton = {
                TextButton(onClick = state::closeNotice, Modifier.heightIn(min = 48.dp).testTag("devices_not_now")) {
                    Text(stringResource(R.string.devices_not_now))
                }
            },
        )
        question != null -> AlertDialog(
            onDismissRequest = { state.askLater(question) },
            title = { Text(stringResource(R.string.devices_question_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                    Text(stringResource(R.string.devices_question, deviceName(question), deviceTime(question.firstSeenAt)))
                    DeviceError(state)
                }
            },
            confirmButton = {
                Button(
                    onClick = { state.error = null; state.removing = question },
                    enabled = !state.working,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("devices_no"),
                ) { Text(stringResource(R.string.devices_no_remove)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { state.confirm(question) }, enabled = !state.working,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("devices_yes"),
                ) { Text(stringResource(R.string.devices_yes)) }
                TextButton(onClick = { state.askLater(question) }, Modifier.heightIn(min = 48.dp).testTag("devices_later")) {
                    Text(stringResource(R.string.devices_later))
                }
            },
        )
    }
}

/** Changes the password from the notice. The session reports the result as it does in Settings. */
@Composable
private fun ChangePasswordDialog(session: SessionViewModel) {
    val state = session.runtime.accountDevices
    val username = session.runtime.state.coverUsername
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val valid = InputPolicy.validAccountPassword(new, username)
    AlertDialog(
        onDismissRequest = { state.changingPassword = false },
        title = { Text(stringResource(R.string.change_password)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                Field(
                    label = stringResource(R.string.current_password), value = current, tag = "devices_current_password",
                    secret = true, showSecretToggle = true,
                ) { current = it.take(128) }
                Field(
                    label = stringResource(R.string.new_password), value = new, tag = "devices_new_password",
                    secret = true, showSecretToggle = true,
                ) { new = it.take(24) }
                if (new.isNotEmpty() && !valid) Text(
                    stringResource(
                        if (InputPolicy.passwordExcludesUsername(new, username))
                            R.string.ui_use_8_24_characters_with_a_letter_number_and_special_character
                        else R.string.password_excludes_username
                    ),
                    color = MaterialTheme.colorScheme.error,
                )
                Field(
                    label = stringResource(R.string.confirm_new_password), value = confirmation,
                    tag = "devices_confirm_password", secret = true, showSecretToggle = true,
                ) { confirmation = it.take(24) }
                if (confirmation.isNotEmpty() && confirmation != new) Text(
                    stringResource(R.string.the_new_passwords_do_not_match), color = MaterialTheme.colorScheme.error,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    state.changingPassword = false
                    session.changePassword(current, new, confirmation)
                },
                enabled = current.isNotEmpty() && valid && confirmation == new && !session.busy,
                modifier = Modifier.heightIn(min = 48.dp).testTag("devices_change_password_confirm"),
            ) { Text(stringResource(R.string.change_password)) }
        },
        dismissButton = {
            TextButton(onClick = { state.changingPassword = false }, Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

/** What a removal does and does not do, said before it happens. */
@Composable
internal fun RemoveDeviceText(role: AccountRole) {
    Text(stringResource(R.string.devices_remove_effect))
    if (role == AccountRole.USER) Text(stringResource(R.string.devices_remove_sos), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.devices_remove_limits), style = MaterialTheme.typography.bodyMedium)
}

/**
 * Says plainly that this phone is signed out.
 *
 * @param removed Whether the removal that caused it finished, or null when another device ended the session.
 */
@Composable
internal fun SignedOutText(removed: Boolean?, role: AccountRole) {
    Text(
        stringResource(
            when (removed) {
                true -> R.string.devices_signed_out_removed
                false -> R.string.devices_signed_out_unsure
                null -> R.string.devices_signed_out
            }
        ),
        Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
    )
    if (role == AccountRole.USER) Text(stringResource(R.string.devices_signed_out_effect))
}

@Composable
private fun DeviceError(state: SessionAccountDevices) {
    state.error?.let {
        Text(
            stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun PasswordDialog(
    state: SessionAccountDevices,
    title: String,
    confirm: String,
    dismiss: String,
    onDismiss: () -> Unit,
    onPassword: (String) -> Unit,
    text: @Composable ColumnScope.() -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        // While the server is working the answer decides what the person must know next.
        onDismissRequest = { if (!state.working) onDismiss() },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                text()
                Field(
                    label = stringResource(R.string.password_recovery_account_password_label),
                    value = password,
                    tag = "devices_password",
                    secret = true,
                    showSecretToggle = true,
                    enabled = !state.working,
                ) { password = it.take(128) }
                DeviceError(state)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val entered = password
                    password = ""
                    onPassword(entered)
                },
                enabled = password.isNotEmpty() && !state.working,
                modifier = Modifier.heightIn(min = 48.dp).testTag("devices_password_confirm"),
            ) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.working, modifier = Modifier.heightIn(min = 48.dp)) { Text(dismiss) }
        },
    )
}
