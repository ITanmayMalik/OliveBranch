// Shows administrators who is working on an emergency, and lets them take it, confirm it or hand it back.
package com.olive.app.ui.users.admin

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.session.EmergencyAction
import com.olive.app.ui.session.EmergencyAssignment
import com.olive.app.ui.session.assignmentError
import com.olive.app.ui.session.observeAssignments
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Who is working on each open emergency.
 *
 * @property byAlert Null until the server answered. An alert that is missing from it has nobody.
 * @property failed True when it could not be loaded or refreshed.
 */
internal data class EmergencyAssignments(
    val byAlert: Map<String, EmergencyAssignment>? = null,
    val failed: Boolean = false,
)

@Composable
internal fun observeEmergencyAssignments(session: SessionViewModel): EmergencyAssignments {
    var value by remember(session.coverAccountId, session.localMode) { mutableStateOf(EmergencyAssignments()) }
    DisposableEffect(session.coverAccountId, session.localMode) {
        val listener = if (session.localMode) null else session.emergencyResponses.observeAssignments(
            onUpdate = { rows -> value = EmergencyAssignments(rows.associateBy { it.id }) },
            onError = { value = value.copy(failed = true) },
            // Cached rows are normal before the first answer. Afterwards they mean that this may be out of date.
            onStale = { if (value.byAlert != null) value = value.copy(failed = true) },
        )
        onDispose { listener?.close() }
    }
    return value
}

/**
 * Decides whether an alert interrupts this administrator, and under which key closing it is remembered.
 * Closing it only hides this one round on this phone. A new round, or the question whether they are still working on
 * it, appears again.
 *
 * @return Null when nothing should pop up.
 */
internal fun emergencyPopupKey(
    alertId: String, assignment: EmergencyAssignment?, accountId: String?, acknowledged: Set<String>,
): String? {
    if (assignment != null && assignment.uid.isNotBlank() && assignment.uid == accountId) {
        return "$alertId?${assignment.askedAt}".takeIf { assignment.askedAt > 0L && it !in acknowledged }
    }
    val round = assignment?.round ?: 1L
    val key = if (round <= 1L) alertId else "$alertId#$round"
    // Everybody sees each alert once. Later rounds interrupt only while nobody is known to be working on it.
    val covered = assignment != null && assignment.uid.isNotBlank() && !assignment.unanswered
    return key.takeIf { it !in acknowledged && !(covered && alertId in acknowledged) }
}

internal fun assignmentTime(millis: Long): String =
    DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis))

/**
 * Says who is working on the emergency and since when, with the actions this administrator has now.
 *
 * @param assignments Loaded assignments. Every action stays possible without them, because the server decides.
 * @param onTaken Called after the server gave the emergency to this administrator.
 * @param onResolve Adds "Mark as resolved" to the question. Null where that button is already beside it.
 */
@Composable
internal fun EmergencyAssignmentPanel(
    session: SessionViewModel,
    alertId: String,
    assignments: EmergencyAssignments,
    onTaken: () -> Unit = {},
    onResolve: (suspend () -> Unit)? = null,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var busy by remember(alertId) { mutableStateOf(false) }
    var error by remember(alertId) { mutableStateOf<String?>(null) }
    var warned by remember(alertId) { mutableStateOf(false) }
    val assignment = assignments.byAlert?.get(alertId)
    val taken = assignment != null && assignment.uid.isNotBlank()
    val mine = taken && assignment.uid == session.coverAccountId
    val readers = assignment?.readers
    val cannotOpen = readers != null && session.coverAccountId !in readers
    val asked = mine && assignment.askedAt > 0L

    fun run(work: suspend () -> Unit, after: () -> Unit = {}) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                work()
                after()
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                error = assignmentError(context, failure)
            } finally {
                busy = false
            }
        }
    }
    fun send(action: EmergencyAction, after: () -> Unit = {}) =
        run({ session.emergencyResponses.respond(session.coverAccountId, alertId, action) }, after)

    Column(
        Modifier.fillMaxWidth().testTag("emergency_assignment"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        val status = when {
            assignments.byAlert == null -> stringResource(
                if (assignments.failed) R.string.emergency_assign_load_failed else R.string.emergency_assign_checking,
            )
            !taken -> stringResource(R.string.emergency_assign_nobody)
            mine -> stringResource(R.string.emergency_assign_mine, assignmentTime(assignment.since))
            assignment.unanswered -> stringResource(R.string.emergency_assign_unanswered_other, assignment.name)
            else -> stringResource(R.string.emergency_assign_other, assignment.name, assignmentTime(assignment.since))
        }
        Text(
            status,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        if (assignments.byAlert != null && assignments.failed) {
            Text(stringResource(R.string.emergency_assign_load_failed), style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
        if (taken && !mine && assignment.askedAt > 0L && !assignment.unanswered) {
            Text(
                stringResource(R.string.emergency_assign_asked_other, assignmentTime(assignment.askedAt)),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
        }
        if (!taken && !assignment?.suggestedName.isNullOrBlank()) {
            Text(
                if (assignment.suggestedUid == session.coverAccountId) stringResource(R.string.emergency_assign_suggested_you)
                else stringResource(R.string.emergency_assign_suggested, assignment.suggestedName),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (cannotOpen) {
            Text(
                if (readers.isEmpty()) stringResource(R.string.emergency_assign_nobody_opens)
                else stringResource(R.string.emergency_assign_cannot_open, readers.values.joinToString(", ")),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (asked) {
            OliveNotice(
                text = if (assignment.unanswered) stringResource(R.string.emergency_assign_question_late)
                    else stringResource(R.string.emergency_assign_question_until, assignmentTime(assignment.answerBy)),
                title = stringResource(R.string.emergency_assign_question),
                icon = Icons.Outlined.Schedule,
                tint = OliveTileColor.Honey,
            )
            Button(
                onClick = { send(EmergencyAction.STILL_WORKING) }, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { ButtonLabel(Icons.Outlined.Check, stringResource(R.string.emergency_assign_still)) }
        }
        if (!mine && (!taken || assignment.unanswered)) {
            // Asked in place and not in a dialog, because this is also shown inside the alert popup.
            val confirming = cannotOpen && warned
            if (confirming) Text(
                stringResource(R.string.emergency_assign_warning),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            )
            Button(
                onClick = {
                    if (cannotOpen && !warned) warned = true
                    else { warned = false; send(EmergencyAction.TAKE, onTaken) }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                ButtonLabel(
                    Icons.Outlined.PersonAdd,
                    stringResource(if (confirming) R.string.emergency_assign_take_anyway else R.string.emergency_assign_take),
                )
            }
            if (confirming) OutlinedButton(
                onClick = { warned = false },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.cancel)) }
        }
        if (mine) {
            OutlinedButton(
                onClick = { send(EmergencyAction.HAND_BACK) }, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { ButtonLabel(Icons.Outlined.Replay, stringResource(R.string.emergency_assign_back)) }
        }
        if (asked && onResolve != null) {
            OutlinedButton(
                onClick = { run(onResolve) }, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { ButtonLabel(Icons.Outlined.CheckCircle, stringResource(R.string.emergency_response_resolve)) }
        }
        error?.let { AccessibleMessage(it, color = colors.error) }
    }
}

@Composable
private fun ButtonLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Icon(icon, null, Modifier.size(24.dp))
    Spacer(Modifier.width(OliveSpace.sm))
    Text(text)
}
