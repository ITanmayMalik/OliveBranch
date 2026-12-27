// Sharing, consultation and the safe contact list of shared safety plans.
package com.olive.app.ui.users.shared.safetyplan

import com.olive.app.ui.users.staff.safetyErrorText
import com.olive.app.ui.users.user.dashboard.OliveHint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.SharedSafetyPlan
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveChip
import com.olive.app.ui.shared.OliveEmptyState
import com.olive.app.ui.shared.OliveFilterChip as FilterChip
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveLargeTitle
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.oliveEaseIn
import com.olive.app.ui.shared.oliveFilterChipColors
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.SessionViewModel

/**
 * Lets a trusted contact view the safety plans shared with them.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun SafeContactSafetyPlansScreen(session: SessionViewModel) {
    val controller = session.safetyPlans
    // Not saveable: the plan owner's name stays out of the saved state, and a recreated screen shows the list.
    var selected by remember { mutableStateOf<SharedSafetyPlan?>(null) }
    LaunchedEffect(session.coverAccountId) {
        controller.observeAccess()
        controller.refreshSharedPlans()
    }
    if (selected != null) SafetyPlanScreen(
        session,
        checkNotNull(selected).ownerUid,
        checkNotNull(selected).ownerName,
        onBack = {
            controller.close()
            selected = null
            // Closing also stopped the live list updates, so start them again.
            controller.observeAccess()
            controller.refreshSharedPlans()
        },
    ) else SharedSafetyPlanList(
        controller.sharedPlans, controller.loadingAccess, session.localMode, controller.error,
        onBack = session.navigation::back, errorReason = controller.errorReason, onOpen = { selected = it },
    )
}

/**
 * Composes the shared safety plan list UI element.
 *
 * @param loading Whether an asynchronous operation is currently in progress.
 * @param error Throwable or error message describing a failure, or null when not provided.
 * @param onBack Callback invoked when the user navigates back.
 * @param errorReason Cause of [error], when it is known.
 * @param onOpen Called when the user opens a shared safety plan.
 */
@Composable
internal fun SharedSafetyPlanList(
    plans: List<SharedSafetyPlan>,
    loading: Boolean,
    localMode: Boolean,
    error: Int?,
    onBack: () -> Unit,
    errorReason: Int? = null,
    onOpen: (SharedSafetyPlan) -> Unit,
) {
    FormColumn {
        SafetyBackButton(onClick = onBack, tag = "safe_contact_safety_back")
        OliveLargeTitle(
            stringResource(R.string.support_safety_plan),
            subtitle = stringResource(R.string.safe_contact_shared_plans_intro),
        )
        if (localMode) OliveNotice(stringResource(R.string.safety_account_required))
        if (loading && !localMode) LoadingSkeleton(SkeletonLayout.SharedPlans)
        error?.let {
            OliveNotice(
                text = safetyErrorText(it, errorReason),
                icon = Icons.Outlined.ErrorOutline,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.oliveEaseIn().semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        val visiblePlans = if (loading) emptyList() else plans
        if (visiblePlans.isEmpty() && (!loading || localMode) && error == null) OliveEmptyState(
            icon = Icons.Outlined.HealthAndSafety,
            title = stringResource(R.string.safe_contact_no_shared_plans),
            message = stringResource(R.string.safe_contact_no_shared_plans_help),
            modifier = Modifier.fillMaxWidth().walkthroughTarget("safety_primary"),
        )
        if (visiblePlans.isNotEmpty()) OliveSection {
            visiblePlans.forEachIndexed { index, shared ->
                OliveRow(
                    title = shared.ownerName.ifBlank { stringResource(R.string.safe_contact_shared_user) },
                    subtitle = stringResource(R.string.safe_contact_view_shared_plan),
                    icon = Icons.Outlined.HealthAndSafety,
                    divider = index < visiblePlans.lastIndex,
                    modifier = (if (index == 0) Modifier.walkthroughTarget("safety_primary") else Modifier)
                        .testTag("shared_plan_${shared.ownerUid}"),
                    onClick = { onOpen(shared) },
                )
            }
        }
    }
}

/**
 * Draws the safety contact sharing controls for the safety plan.
 *
 * @param session Shared session view model owning application state and actions.
 * @param plan Safety plan data model.
 */
@Composable
internal fun SafetyContactSharingControls(session: SessionViewModel, plan: SafetyPlan) {
    var selected by remember(plan.safeContactUids) { mutableStateOf(plan.safeContactUids.toSet()) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveIconBadge(Icons.Outlined.Share, OliveTileColor.Sky, 40.dp)
            Text(
                stringResource(R.string.safety_share_safe_contacts),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        SafetyHelpLine(
            text = stringResource(R.string.plan4_share_hint),
            detail = stringResource(R.string.safety_share_safe_contacts_help),
        )
        if (session.messages.friends.isEmpty()) OliveHint(stringResource(R.string.share_v4_needs_contact))
        session.messages.friends.forEach { friend ->
            val trusted = session.profile?.contacts?.firstOrNull { it.linkedUid == friend.uid }
            val displayName = trusted?.name ?: friend.username
            val canToggle = friend.uid in selected || selected.size < 10
            // The whole row is one control so TalkBack reads the name with the checkbox.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .testTag("safety_share_contact_${friend.uid}")
                    .toggleable(
                        value = friend.uid in selected,
                        enabled = canToggle,
                        role = Role.Checkbox,
                    ) { checked ->
                        selected = if (checked) selected + friend.uid else selected - friend.uid
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Checkbox(friend.uid in selected, null, enabled = canToggle)
                }
                OliveAvatar(displayName, size = 32.dp)
                Column(Modifier.weight(1f)) {
                    Text(displayName, style = MaterialTheme.typography.bodyLarge)
                    if (trusted != null) Text(
                        "@${friend.username}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
            }
        }
        val controller = session.safetyPlans
        val uiState by controller.uiState.collectAsState()
        val inlineError = uiState.sharingError ?: controller.error?.let { safetyErrorText(it, controller.errorReason) }
        if (inlineError != null) {
            OliveNotice(
                text = inlineError,
                icon = Icons.Outlined.ErrorOutline,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.oliveEaseIn().semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else if (uiState.sharingSaved && selected == plan.safeContactUids.toSet()) {
            OliveChip(
                text = stringResource(R.string.safety_sharing_saved),
                icon = Icons.Outlined.Check,
                tint = OliveTileColor.Leaf,
                modifier = Modifier.oliveEaseIn(),
            )
        }
        Button(
            onClick = { controller.shareWithContacts(session.messages.friends.filter { it.uid in selected }) },
            enabled = !session.localMode && controller.saving == 0 && selected != plan.safeContactUids.toSet(),
            modifier = Modifier.fillMaxWidth().testTag("share_safety_plan"),
        ) {
            Text(stringResource(if (controller.saving > 0) R.string.safety_saving else R.string.safety_save_sharing))
        }
    }
}

/**
 * Lets a user request or cancel a separate plan consult ticket.
 *
 * @param session Shared session view model owning application state and actions.
 * @param plan Safety plan data model.
 */
@Composable
internal fun SafetyConsultationControls(session: SessionViewModel, plan: SafetyPlan) {
    val controller = session.safetyPlans
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveIconBadge(Icons.Outlined.SupportAgent, OliveTileColor.Teal, 40.dp)
            Text(
                stringResource(R.string.safety_consult),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        SafetyHelpLine(
            text = stringResource(R.string.plan4_consult_hint),
            detail = stringResource(R.string.safety_consult_description),
        )
        val message = when {
            plan.shareAction == "stop" -> stringResource(R.string.safety_share_queued)
            plan.consultationRequested && plan.staffUid.isNotBlank() -> stringResource(R.string.safety_staff_assigned)
            plan.shareAction == "request" && !plan.consultationRequested -> stringResource(R.string.safety_share_queued)
            plan.consultationRequested -> stringResource(R.string.safety_waiting)
            plan.plansCompletedAt > 0 -> stringResource(R.string.safety_plans_completed)
            else -> null
        }
        if (message != null) Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
            modifier = Modifier.testTag("safety_sharing_status").semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (plan.consultationRequested && plan.consultationConversationId.isNotBlank()) {
            OutlinedButton(
                onClick = { controller.openConsultation(plan.consultationConversationId) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.safety_open_consultation))
            }
        }
        if (plan.shareAction != "request" && !plan.consultationRequested) {
            OutlinedButton(
                onClick = { controller.consult() },
                enabled = !plan.hasConflicts && controller.saving == 0,
                modifier = Modifier.fillMaxWidth().testTag("safety_request_consultation"),
            ) { Text(stringResource(R.string.safety_request)) }
        } else OutlinedButton(
            onClick = { controller.consult(stop = true) },
            enabled = plan.shareAction != "stop" && controller.saving == 0,
            modifier = Modifier.fillMaxWidth().testTag("safety_stop_sharing"),
        ) { Text(stringResource(R.string.safety_stop)) }
        // Show sharing choices only when the plan is not already shared with staff or a safe contact.
        if (plan.staffUid.isNotBlank() && plan.safeContactUids.isNotEmpty()) {
            Text(stringResource(R.string.support_chat_contact), style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                plan.safeContactUids.forEach { uid ->
                    val selected = plan.supportSafeContactUid == uid
                    FilterChip(
                        selected = selected,
                        onClick = { controller.setSupportContact(if (selected) "" else uid) },
                        label = {
                            Text(
                                plan.safeContactNames[uid] ?: stringResource(R.string.safe_contact),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                        enabled = controller.saving == 0,
                        shape = OlivePill,
                        colors = oliveFilterChipColors(selected),
                    )
                }
            }
            Text(stringResource(R.string.support_chat_contact_help), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}
