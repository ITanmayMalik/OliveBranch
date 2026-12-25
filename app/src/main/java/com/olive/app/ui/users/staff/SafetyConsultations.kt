// Lists safety plan consultations and opens the shared plan for staff and administrators.
package com.olive.app.ui.users.staff

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.safety.SafetyConsultation
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.safetyplan.SafetyPlanScreen

/**
 * Shows safety plan consultation requests to staff. Lists the plan consult tickets assigned to this staff member.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onBack Callback invoked when the user navigates back.
 * @param initialOwnerUid Opens this person's plan first when it is in the loaded list.
 * @param keepListOnExit Whether the caller owns the consultation list and clears it later.
 */
@Composable
internal fun SafetyConsultations(
    session: SessionViewModel,
    onBack: () -> Unit,
    initialOwnerUid: String? = null,
    keepListOnExit: Boolean = false,
) {
    var selected by remember {
        mutableStateOf(initialOwnerUid?.let { owner ->
            session.safetyPlans.consultations.firstOrNull { it.ownerUid == owner }
        })
    }
    var completionTarget by remember { mutableStateOf<SafetyConsultation?>(null) }
    var assignedExpanded by rememberSaveable { mutableStateOf(true) }
    var waitingExpanded by rememberSaveable { mutableStateOf(true) }
    val controller = session.safetyPlans
    DisposableEffect(session.coverAccountId) {
        onDispose {
            if (!keepListOnExit) controller.close(preserveAdminIndex = session.accountRole == AccountRole.ADMIN)
        }
    }
    val back = rememberOliveBack(enabled = selected != null) { selected = null }
    val plan = selected
    if (plan != null) {
        val ticketLabel = consultTicketLabel(plan)
        OliveRouteEntrance(plan.ownerUid, back) {
            SafetyPlanScreen(
                session = session,
                ownerUid = plan.ownerUid,
                ownerName = plan.ownerName,
                displayOwnerName = ticketLabel,
                onCompleteConsultation = if (
                    session.accountRole == AccountRole.STAFF &&
                    plan.conversationId.isNotBlank()
                ) ({ completionTarget = plan }) else null,
                onBack = { selected = null },
            )
        }
        completionTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { completionTarget = null },
                title = { Text(stringResource(R.string.safety_complete_consultation_title)) },
                text = { Text(stringResource(R.string.safety_complete_consultation_description)) },
                confirmButton = {
                    Button(
                        onClick = {
                            completionTarget = null
                            session.messages.closeSupportChat(target.conversationId, planCompleted = true) {
                                selected = null
                                controller.close()
                            }
                        },
                        enabled = session.staffSupport.saving == 0,
                    ) { Text(stringResource(R.string.safety_mark_complete)) }
                },
                dismissButton = {
                    TextButton(onClick = { completionTarget = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
        return
    }
    // Load once on entry. Account invalidations refresh the encrypted consultation index afterward.
    LaunchedEffect(Unit) {
        controller.observeAccess()
        controller.refreshConsultations(force = false)
    }
    // Moves TalkBack focus to the page title when the list opens.
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        titleFocus.requestFocusSafely()
    }
    Column(Modifier.fillMaxSize()) {
        OliveTopBar(
            title = {
                Text(
                    stringResource(R.string.olive_tree),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            },
            leading = {
                TextButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                    Text(stringResource(R.string.safety_back))
                }
            },
        )
        FormColumn {
            OliveLargeTitle(
                title = stringResource(R.string.safety_inbox),
                modifier = Modifier.focusRequester(titleFocus).focusable(),
                subtitle = stringResource(
                    if (session.accountRole == AccountRole.ADMIN) R.string.safety_admin_intro
                    else R.string.safety_staff_intro
                ),
            )
            if (controller.loadingAccess && !session.localMode) {
                LoadingSkeleton(SkeletonLayout.SharedPlans)
                return@FormColumn
            }
            // Switching availability on would end a clock-out, so it is hidden then, as on the dashboard.
            val shift by session.staffShift.uiState.collectAsState()
            val clockedOut = staffShiftPhase(shift.loaded, shift.shiftEndsAt, shift.clockedOutAt, 0L) ==
                StaffShiftPhase.ClockedOut
            if (session.accountRole == AccountRole.STAFF && !clockedOut) {
                OliveSection {
                    StaffAvailabilityRow(session, Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs))
                }
            }
            controller.error?.let {
                AccessibleMessage(stringResource(it), color = MaterialTheme.colorScheme.error)
            }
            if (controller.consultations.isEmpty() && controller.error == null) OliveNotice(
                text = stringResource(R.string.safety_inbox_empty),
                icon = Icons.Outlined.HealthAndSafety,
            )
            val assigned = controller.consultations.filter { it.staffUid.isNotBlank() }
            val waiting = controller.consultations.filter { it.staffUid.isBlank() }
            ConsultationGroup(
                title = stringResource(
                    if (session.accountRole == AccountRole.ADMIN)
                        R.string.safety_assigned_to_staff else R.string.safety_assigned_to_you
                ),
                consultations = assigned,
                expanded = assignedExpanded,
                onExpandedChange = { assignedExpanded = it },
                showStaffName = session.accountRole == AccountRole.ADMIN,
                onSelected = { selected = it },
            )
            if (session.accountRole == AccountRole.ADMIN) {
                ConsultationGroup(
                    title = stringResource(R.string.safety_waiting_for_staff),
                    consultations = waiting,
                    expanded = waitingExpanded,
                    onExpandedChange = { waitingExpanded = it },
                    showStaffName = false,
                    onSelected = { selected = it },
                )
            }
        }
    }
}

/**
 * Staff and admins use the same collapsible consultation list so shared plan work looks consistent.
 *
 * @param title Heading shown above the consultation group.
 * @param expanded Whether the expandable section is currently open.
 * @param onExpandedChange Called with the new expanded state when the group is toggled.
 * @param showStaffName Whether to show staff name.
 * @param onSelected Called when a consultation in this group is selected.
 */
@Composable
private fun ConsultationGroup(
    title: String,
    consultations: List<SafetyConsultation>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    showStaffName: Boolean,
    onSelected: (SafetyConsultation) -> Unit,
) {
    val state = stringResource(if (expanded) R.string.staff_group_open else R.string.staff_group_closed)
    OliveSection {
        OliveRow(
            title = "$title (${consultations.size})",
            icon = Icons.Outlined.HealthAndSafety,
            divider = expanded,
            trailing = {
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                )
            },
            onClick = { onExpandedChange(!expanded) },
            modifier = Modifier.semantics { stateDescription = state },
        )
        if (expanded) {
            if (consultations.isEmpty()) Text(
                stringResource(R.string.safety_no_plans_in_category),
                modifier = Modifier.padding(OliveSpace.lg),
                color = Muted,
            )
            consultations.forEachIndexed { index, consultation ->
                OliveRow(
                    title = consultTicketLabel(consultation),
                    subtitle = if (showStaffName && consultation.staffName.isNotBlank()) {
                        stringResource(R.string.safety_assigned_staff_value, consultation.staffName)
                    } else stringResource(R.string.safety_open_anonymous_plan),
                    icon = Icons.Outlined.HealthAndSafety,
                    divider = index < consultations.lastIndex,
                    onClick = { onSelected(consultation) },
                    modifier = Modifier.testTag("safety_consultation_${consultation.ownerUid}"),
                )
            }
        }
    }
}
