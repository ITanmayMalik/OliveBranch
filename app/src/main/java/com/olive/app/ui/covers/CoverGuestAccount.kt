// The local-only sign in, sign up and sign out a cover shows. It is for appearance only.
package com.olive.app.ui.covers

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveTextFieldColors

private const val GUEST_PREFS = "cover_guest"
private const val GUEST_NAME = "name"
private const val GUEST_EMAIL = "email"
private const val GUEST_SIGNED_OUT = "signed_out"

/** Set while a phone with a cover account is showing as signed out. */
private const val ACCOUNT_AWAY = "away_"
private const val PASSWORD_LENGTH = 8
private val EMAIL_SHAPE = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

/**
 * Sign in, sign up and sign out for a cover. Only a name, an email and the signed-out state are kept, on
 * this phone, so the app looks ordinary. The password is never stored and nothing is sent anywhere.
 *
 * Signing out here never touches a real account: it only hides [account], and signing in shows it again.
 *
 * @param accountId The cover account on this phone, or null when there is none.
 * @param account The details shown while [accountId] is signed in.
 */
@Composable
internal fun CoverGuestPanel(accountId: String? = null, account: @Composable ColumnScope.() -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(GUEST_PREFS, Context.MODE_PRIVATE) }
    var savedName by remember { mutableStateOf(prefs.getString(GUEST_NAME, "").orEmpty()) }
    var savedEmail by remember { mutableStateOf(prefs.getString(GUEST_EMAIL, "").orEmpty()) }
    var signedOut by remember { mutableStateOf(prefs.getBoolean(GUEST_SIGNED_OUT, false)) }
    var away by remember(accountId) { mutableStateOf(prefs.getBoolean(ACCOUNT_AWAY + accountId, false)) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val showingAccount = accountId != null && !away

    Column(
        Modifier.fillMaxWidth().testTag("cover_guest_panel"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
    ) {
        when {
            showingAccount -> {
                account()
                SignOutButton { confirming = true }
            }
            savedEmail.isNotBlank() && !signedOut -> {
                GuestProfile(savedName, savedEmail)
                SignOutButton { confirming = true }
            }
            else -> GuestForm { creating, name, email ->
                if (!creating && accountId != null) {
                    // Signing back in brings the cover account's own details back.
                    prefs.edit().remove(ACCOUNT_AWAY + accountId).apply()
                    away = false
                } else {
                    // A returning email gets its name back, as it would in any app.
                    val kept = if (email.equals(savedEmail, ignoreCase = true)) savedName else ""
                    savedName = if (creating) name else kept
                    savedEmail = email
                    signedOut = false
                    prefs.edit().putString(GUEST_NAME, savedName).putString(GUEST_EMAIL, savedEmail)
                        .remove(GUEST_SIGNED_OUT).apply()
                }
            }
        }
    }

    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(R.string.cover_acct_sign_out_question)) },
        confirmButton = {
            TextButton(
                onClick = {
                    val edit = prefs.edit().putBoolean(GUEST_SIGNED_OUT, true)
                    if (showingAccount) {
                        edit.putBoolean(ACCOUNT_AWAY + accountId, true)
                        away = true
                    }
                    edit.apply()
                    signedOut = true
                    confirming = false
                },
                modifier = Modifier.testTag("cover_guest_sign_out_confirm"),
            ) { Text(stringResource(R.string.cover_guest_sign_out)) }
        },
        dismissButton = {
            TextButton(
                onClick = { confirming = false },
                modifier = Modifier.testTag("cover_guest_sign_out_cancel"),
            ) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun SignOutButton(onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth().testTag("cover_guest_sign_out")) {
        Text(stringResource(R.string.cover_guest_sign_out))
    }
}

/** The signed-in card for an account made on this page. */
@Composable
private fun GuestProfile(name: String, email: String) {
    Surface(
        Modifier.fillMaxWidth().testTag("cover_guest_profile"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            OliveAvatar(name.ifBlank { email }, size = 72.dp)
            if (name.isNotBlank()) {
                Text(name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            }
            Text(email, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.cover_acct_signed_in),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * The signed-out page. The password lives only as long as this form.
 *
 * @param onDone Called with a valid form: whether it creates an account, the name and the email.
 */
@Composable
private fun GuestForm(onDone: (creating: Boolean, name: String, email: String) -> Unit) {
    val focus = LocalFocusManager.current
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }
    val nameError = if (creating && name.isBlank()) R.string.cover_acct_name_error else null
    val emailError = if (!EMAIL_SHAPE.matches(email.trim())) R.string.cover_acct_email_error else null
    val passwordError = when {
        creating && password.length < PASSWORD_LENGTH -> R.string.cover_acct_password_short
        password.isBlank() -> R.string.cover_acct_password_missing
        else -> null
    }
    val submit = {
        checked = true
        if (nameError == null && emailError == null && passwordError == null) {
            focus.clearFocus()
            onDone(creating, name.trim(), email.trim())
        }
    }

    // Tall enough that the appearance cord ends beside this header and never over a field.
    Column(
        Modifier.fillMaxWidth().heightIn(min = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        OliveAvatar("", size = 56.dp)
        Text(
            stringResource(if (creating) R.string.cover_acct_new_account else R.string.cover_acct_welcome_back),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.cover_acct_signed_out), style = MaterialTheme.typography.bodySmall)
    }
    CoverSegmented(
        options = listOf(stringResource(R.string.sign_in), stringResource(R.string.create_account)),
        tags = listOf("cover_guest_mode_sign_in", "cover_guest_mode_create"),
        selectedIndex = if (creating) 1 else 0,
        onSelect = {
            creating = it == 1
            checked = false
            password = ""
        },
        modifier = Modifier.fillMaxWidth(),
    )
    if (creating) GuestField(name, R.string.full_name, "cover_guest_name", nameError.takeIf { checked }) {
        name = it
    }
    GuestField(email, R.string.cover_guest_email, "cover_guest_email", emailError.takeIf { checked },
        KeyboardType.Email) { email = it }
    GuestField(
        password,
        R.string.password,
        "cover_guest_password",
        passwordError.takeIf { checked },
        KeyboardType.Password,
        revealed = revealed,
        hint = R.string.cover_acct_password_hint.takeIf { creating },
        onDone = submit,
        trailing = {
            IconButton({ revealed = !revealed }, Modifier.testTag("cover_guest_show_password")) {
                Icon(
                    if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    stringResource(
                        if (revealed) R.string.cover_acct_hide_password else R.string.cover_acct_show_password,
                    ),
                )
            }
        },
    ) { password = it }
    Button(submit, Modifier.fillMaxWidth().testTag("cover_guest_submit")) {
        Text(stringResource(if (creating) R.string.create_account else R.string.sign_in))
    }
}

/**
 * One single-line box of the guest form. Passing [onDone] makes it the last box.
 *
 * @param error Message shown under the box, or null when it is fine.
 * @param hint Help shown under the box while there is no error.
 */
@Composable
private fun GuestField(
    value: String,
    label: Int,
    tag: String,
    error: Int?,
    keyboard: KeyboardType = KeyboardType.Text,
    revealed: Boolean = false,
    hint: Int? = null,
    onDone: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onChange: (String) -> Unit,
) {
    val below = error ?: hint
    OutlinedTextField(
        value,
        { onChange(it.take(120)) },
        label = { Text(stringResource(label)) },
        singleLine = true,
        isError = error != null,
        supportingText = below?.let { message -> { AccessibleMessage(stringResource(message)) } },
        trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboard,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        visualTransformation = if (keyboard == KeyboardType.Password && !revealed) PasswordVisualTransformation()
        else VisualTransformation.None,
        colors = oliveTextFieldColors(),
        modifier = Modifier.fillMaxWidth().testTag(tag).keepVisibleWhileTyping(),
    )
}
