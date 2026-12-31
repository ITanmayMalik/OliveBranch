// Tells the person, inside the private area only, what really happened to their emergency alert.
package com.olive.app.ui.users.user.dashboard

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.emergency.EMERGENCY_RETRY_LIMIT_MINUTES
import com.olive.app.data.emergency.EmergencyLocationState
import com.olive.app.location.StaffLocationFeed
import com.olive.app.ui.session.EmergencyReportState
import com.olive.app.ui.session.EmergencyStatus
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel

/** One short line. "Not confirmed" is used whenever the alert may have arrived without an answer. */
@StringRes
internal fun EmergencyStatus.titleRes(): Int = when {
    alert?.confirmed == true ->
        if (alert.adminCount == 0) R.string.emergency_status_title_nobody else R.string.emergency_status_title_sent
    waiting -> if (alert?.maybeArrived == true) R.string.emergency_status_title_unconfirmed_yet
        else R.string.emergency_status_title_waiting
    alert?.maybeArrived == true -> R.string.emergency_status_title_unconfirmed
    else -> R.string.emergency_status_title_not_sent
}

@Composable
private fun EmergencyStatus.alertText(): String = when {
    alert?.confirmed == true -> stringResource(
        when (alert.adminCount) {
            null -> R.string.emergency_status_sent_unknown
            0 -> R.string.emergency_status_nobody
            else -> R.string.emergency_status_sent_admins
        },
    )
    waiting -> pluralStringResource(
        if (alert?.maybeArrived == true) R.plurals.emergency_status_unconfirmed_yet else R.plurals.emergency_status_waiting,
        EMERGENCY_RETRY_LIMIT_MINUTES, EMERGENCY_RETRY_LIMIT_MINUTES,
    )
    alert?.maybeArrived == true -> stringResource(R.string.emergency_status_unconfirmed)
    else -> stringResource(R.string.emergency_status_not_sent)
}

@StringRes
private fun EmergencyStatus.reportText(): Int = when (report) {
    EmergencyReportState.QUEUED -> R.string.emergency_status_pdf_saved
    EmergencyReportState.FAILED -> R.string.emergency_status_pdf_failed
    EmergencyReportState.WORKING -> R.string.emergency_status_pdf_working
    EmergencyReportState.NOT_STARTED ->
        if (alert?.confirmed == true) R.string.emergency_status_pdf_working else R.string.emergency_status_pdf_after
}

/** One tappable line under the page's bar while an alert still needs the person's attention. */
@Composable
internal fun EmergencyStatusStrip(status: EmergencyStatus?, onOpen: () -> Unit) {
    if (status == null) return
    Box(Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs)) {
        Surface(
            onClick = onOpen,
            shape = OlivePill,
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, OlivePill).heightIn(min = OliveSpace.control)
                .testTag("emergency_status_strip"),
        ) {
            Row(
                Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Icon(Icons.Outlined.WarningAmber, null, Modifier.size(OliveSpace.lg))
                Text(
                    stringResource(status.titleRes()),
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                )
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(OliveSpace.lg))
            }
        }
    }
}

/**
 * Shows the alert, the position and the report as separate results, because each can work without the others.
 *
 * @param sending True while an attempt is running.
 * @param onSend Tries again now. A waiting alert keeps its id.
 */
@Composable
internal fun EmergencyStatusSheet(
    session: SessionViewModel, status: EmergencyStatus, sending: Boolean, onSend: () -> Unit, dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val confirmed = status.alert?.confirmed == true
    // Read again while the sheet is open, because location can be switched off or allowed at any time.
    val now = rememberFreshnessClock(status)
    val accepted by StaffLocationFeed.accepted.collectAsState()
    val location = remember(now, status, accepted) { EmergencyLocationState.of(context, accepted) }
    OliveSheet(onDismiss = dismiss, title = stringResource(status.titleRes()), quickExit = LocalQuickExit.current) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            Text(
                status.alertText(),
                Modifier.testTag("emergency_alert_status").semantics { liveRegion = LiveRegionMode.Polite },
            )
            status.alert?.let {
                Text(
                    stringResource(
                        R.string.emergency_status_requested,
                        localizedDateTime(context, it.requestedAt),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (status.alert != null) {
                Text(stringResource(location.text), Modifier.testTag("emergency_location_status"))
                EmergencyLocationNotice()
                Text(stringResource(status.reportText()), Modifier.testTag("emergency_pdf_status"))
            }
            Text(stringResource(R.string.walkthrough_topic_emergency_step_2))
            Text(stringResource(R.string.emergency_status_no_services), Modifier.testTag("emergency_no_services"))
            if (!confirmed) {
                OliveButton(
                    onClick = onSend, enabled = !sending,
                    modifier = Modifier.fillMaxWidth().testTag("emergency_send_now"),
                ) { Text(stringResource(if (sending) R.string.emergency_status_sending else R.string.emergency_status_send_now)) }
                if (status.alert != null) OliveOutlinedButton(
                    onClick = { session.emergencies.discard(); dismiss() }, enabled = !sending,
                    modifier = Modifier.fillMaxWidth().testTag("emergency_discard"),
                ) { Text(stringResource(R.string.emergency_status_discard)) }
            }
            if (status.report == EmergencyReportState.QUEUED && session.page != SafePage.Documents) OliveButton(
                onClick = {
                    session.emergencies.acknowledge()
                    dismiss()
                    session.navigation.openSafePage(SafePage.Documents)
                },
                modifier = Modifier.fillMaxWidth().testTag("emergency_open_documents"),
            ) { Text(stringResource(R.string.fb_open_documents)) }
            OliveOutlinedButton(
                onClick = { session.emergencies.acknowledge(); dismiss() },
                modifier = Modifier.fillMaxWidth().testTag("emergency_result_ok"),
            ) { Text(stringResource(R.string.ok)) }
        }
    }
}
