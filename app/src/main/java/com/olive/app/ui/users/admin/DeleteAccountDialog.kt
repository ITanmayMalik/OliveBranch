// Asks an admin to type the username before an account is locked and later erased.
package com.olive.app.ui.users.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.ui.session.confirmsUsername
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.users.shared.navigation.Field

/**
 * Confirms one deletion.
 *
 * @param account Account that will be deleted.
 * @param inWindow Whether the dialog is hosted in the current window. Tests need this for the text field.
 * @param onDelete Receives the typed username. The server compares it again.
 */
@Composable
internal fun DeleteAccountDialog(
    account: AdminAccountSummary,
    onDismiss: () -> Unit,
    inWindow: Boolean = false,
    onDelete: (String) -> Unit,
) {
    val uiText = rememberResourceText()
    var typed by rememberSaveable(account.uid) { mutableStateOf("") }
    val title: @Composable () -> Unit = { Text(uiText(R.string.ui_delete_value, account.username)) }
    val body: @Composable () -> Unit = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            Text(stringResource(R.string.delete_schedule_warning))
            Text(
                // A User's records may be evidence, so each kind that is destroyed is named.
                if (account.role == AccountRole.USER) stringResource(R.string.delete_user_data_warning)
                else uiText(R.string.delete_other_data_warning, account.role.localizedTitle(uiText))
            )
            // What stays running or assigned while the account is locked.
            if (account.role == AccountRole.USER) Text(stringResource(R.string.delete_checkin_warning))
            if (account.role == AccountRole.STAFF) Text(stringResource(R.string.delete_staff_work_warning))
            if (account.role == AccountRole.ADMIN) Text(stringResource(R.string.delete_admin_work_warning))
            Text(stringResource(R.string.account_delete_note))
            Field(stringResource(R.string.account_delete_type, account.username), typed, "admin_delete_username") {
                typed = it.take(40)
            }
        }
    }
    val confirm: @Composable () -> Unit = {
        Button(
            onClick = { onDelete(typed.trim()) },
            enabled = confirmsUsername(typed, account.username),
            modifier = Modifier.testTag("admin_delete_confirm"),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) { Text(stringResource(R.string.delete_account)) }
    }
    val dismiss: @Composable () -> Unit = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    if (inWindow) WalkthroughInWindowDialog(
        dialogTargetId = "admin_delete_dialog", title = title, onDismiss = onDismiss,
        confirmButton = confirm, dismissButton = dismiss, text = body,
    ) else AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RaisedPaper,
        shape = oliveBlockShape(),
        icon = { OliveShapeIcon(Icons.Outlined.DeleteForever, OliveTint.Clay) },
        title = title,
        text = body,
        confirmButton = confirm,
        dismissButton = dismiss,
    )
}
