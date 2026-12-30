// The question asked before any private dashboard signs out.
package com.olive.app.ui.users.user.dashboard

import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.OliveShapeIcon
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.Icons
import com.olive.app.ui.shared.OliveButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.olive.app.R
import com.olive.app.data.checkin.CheckInStore
import com.olive.app.data.emergency.EmergencyAlertStore
import com.olive.app.ui.shared.OliveSheetQuickExit
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Signing out also drops messages still waiting to be sent, so it takes a second tap.
 *
 * @param onConfirm Signs out.
 * @param onDismiss Closes the dialog. Also called after [onConfirm].
 */
@Composable
internal fun SignOutConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    // The dialog covers the page's own Quick Exit, so it carries one of its own.
    val quickExit = LocalQuickExit.current
    val context = LocalContext.current
    val checkInRunning = remember { CheckInStore.saved(context) != null }
    val alertUnsent by produceState(false) {
        value = withContext(Dispatchers.IO) { runCatching { EmergencyAlertStore(context).hasUnconfirmed() }.getOrDefault(false) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { OliveShapeIcon(Icons.AutoMirrored.Outlined.Logout, OliveTint.Clay, solid = true) },
        title = { Text(stringResource(R.string.fb_home3_sign_out_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Text(stringResource(R.string.fb_home3_sign_out_body), style = MaterialTheme.typography.bodyLarge)
                if (checkInRunning) Text(
                    stringResource(R.string.fb_checkin_sign_out), Modifier.testTag("sign_out_check_in"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                if (alertUnsent) Text(
                    stringResource(R.string.emergency_status_sign_out), Modifier.testTag("sign_out_emergency"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                quickExit?.let { OliveSheetQuickExit(it) }
            }
        },
        confirmButton = {
            OliveButton(
                onClick = { onDismiss(); onConfirm() },
                modifier = Modifier.testTag("sign_out_confirm"),
            ) { Text(stringResource(R.string.sign_out)) }
        },
        dismissButton = {
            OliveTextButton(onClick = onDismiss, modifier = Modifier.testTag("sign_out_cancel")) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
