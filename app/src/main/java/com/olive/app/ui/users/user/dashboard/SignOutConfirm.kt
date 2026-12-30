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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.olive.app.R
import com.olive.app.data.checkin.CheckInStore
import com.olive.app.data.emergency.EmergencyAlertStore
import com.olive.app.location.AlwaysLocationSharing
import com.olive.app.location.LiveLocationCleanup
import com.olive.app.ui.shared.OliveSheetQuickExit
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How far the removal of a shared location is. */
private enum class PlaceRemoval { NOT_STARTED, RUNNING, UNCONFIRMED }

/**
 * Signing out also drops messages still waiting to be sent, so it takes a second tap. A shared location is removed
 * first, because only a signed-in account can remove it. Without a confirmation the person decides.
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
    val scope = rememberCoroutineScope()
    var removal by remember { mutableStateOf(PlaceRemoval.NOT_STARTED) }
    fun confirm() {
        val uid = AlwaysLocationSharing.owner()
        if (removal == PlaceRemoval.UNCONFIRMED || uid == null || !LiveLocationCleanup.anythingShared(context, uid)) {
            onDismiss()
            onConfirm()
            return
        }
        removal = PlaceRemoval.RUNNING
        scope.launch {
            if (LiveLocationCleanup.removeEverything(context.applicationContext, uid)) {
                onDismiss()
                onConfirm()
            } else removal = PlaceRemoval.UNCONFIRMED
        }
    }
    AlertDialog(
        onDismissRequest = { if (removal != PlaceRemoval.RUNNING) onDismiss() },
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
                if (removal != PlaceRemoval.NOT_STARTED) Text(
                    stringResource(
                        if (removal == PlaceRemoval.RUNNING) R.string.sign_out_location_removing
                        else R.string.sign_out_location_unconfirmed,
                    ),
                    Modifier.testTag("sign_out_location").semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (removal == PlaceRemoval.RUNNING) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                )
                quickExit?.let { OliveSheetQuickExit(it) }
            }
        },
        confirmButton = {
            OliveButton(
                onClick = ::confirm,
                enabled = removal != PlaceRemoval.RUNNING,
                modifier = Modifier.testTag("sign_out_confirm"),
            ) { Text(stringResource(if (removal == PlaceRemoval.UNCONFIRMED) R.string.sign_out_anyway else R.string.sign_out)) }
        },
        dismissButton = {
            OliveTextButton(
                onClick = onDismiss, enabled = removal != PlaceRemoval.RUNNING, modifier = Modifier.testTag("sign_out_cancel"),
            ) {
                Text(stringResource(if (removal == PlaceRemoval.UNCONFIRMED) R.string.sign_out_stay else R.string.cancel))
            }
        },
    )
}
