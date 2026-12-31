// Admins: opens the copy of the safety plan that was sent with an open emergency.
package com.olive.app.ui.users.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.safety.OpenedPlanCopy
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.safetyplan.safetySectionLabel
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
private fun planCopySectionName(key: String): String = stringResource(
    R.string.plan_access_section,
    stringResource(safetySectionLabel(key.substringAfter('_'))),
    stringResource(if (key.startsWith("backup_")) R.string.safety_backup else R.string.safety_primary),
)

/**
 * Button and dialog for the plan copy of one emergency.
 *
 * @param session Shared session view model owning application state and actions.
 * @param alertId Emergency the copy was sent with.
 */
@Composable
internal fun AdminPlanCopyButton(session: SessionViewModel, alertId: String) {
    var copy by remember(alertId) { mutableStateOf<OpenedPlanCopy?>(null) }
    var busy by remember(alertId) { mutableStateOf(false) }
    var failed by remember(alertId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    OutlinedButton(
        enabled = !busy,
        onClick = {
            busy = true
            failed = false
            scope.launch {
                try {
                    copy = session.emergencyResponses.planCopy(session.coverAccountId, alertId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                } finally {
                    busy = false
                }
            }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("emergency_plan_copy_$alertId"),
    ) { Text(stringResource(R.string.plan_copy_open)) }
    if (failed) AccessibleMessage(stringResource(R.string.plan_copy_unavailable), color = MaterialTheme.colorScheme.error)
    copy?.let { opened -> PlanCopyDialog(opened) { copy = null } }
}

@Composable
private fun PlanCopyDialog(copy: OpenedPlanCopy, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.plan_copy_close)) } },
        title = { Text(stringResource(R.string.plan_copy_open)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                val sent = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(copy.savedAt))
                Text(stringResource(R.string.plan_copy_sent, sent))
                if (copy.locked.isNotEmpty()) {
                    val names = copy.locked.map { planCopySectionName(it) }.joinToString()
                    Text(stringResource(R.string.plan_copy_missing, names), color = MaterialTheme.colorScheme.error)
                }
                copy.sections.forEach { section ->
                    val name = planCopySectionName(section.key)
                    Text(
                        if (section.otherVersion) stringResource(R.string.plan_copy_other_version, name) else name,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(section.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
    )
}
