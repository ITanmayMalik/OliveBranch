// Shows the staff workload list in the administrator workspace.
package com.olive.app.ui.users.admin

import com.olive.app.ui.users.staff.reasonedText
import androidx.compose.foundation.layout.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.Status

/**
 * Admin staff management shows each staff member's active and completed plan and support work.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onBack Callback invoked when the user navigates back.
 */
@Composable
internal fun StaffManagement(session: SessionViewModel, onBack: () -> Unit) {
    val uiText = rememberResourceText()
    LaunchedEffect(session.coverAccountId) { session.ensureAdminStaff() }
    // Busiest first, so the person who may need help is easy to find.
    val staff = session.adminStaffAccounts.filter { it.role == AccountRole.STAFF }
        .sortedWith(compareByDescending<AdminAccountSummary> { it.openChats() }.thenBy { it.username })
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        AdminTopBar(
            backDescription = uiText(R.string.ui_back),
            onBack = onBack,
            scrolled = scroll.value > 0,
            actions = {
                OutlinedButton(onClick = session::refreshAdminStaff, enabled = !session.busy) {
                    Text(stringResource(R.string.refresh))
                }
            },
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)
                .padding(horizontal = OliveSpace.lg).padding(bottom = OlivePrivateLayout.FloatingActionClearance),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveLargeTitle(title = stringResource(R.string.admin_staff_management))
            if (session.showAdminStaffSkeleton) LoadingSkeleton(SkeletonLayout.StaffWorkload)
            else if (staff.isEmpty() && session.adminStaffError == null) {
                OliveEmptyState(Icons.Outlined.Badge, stringResource(R.string.admin_no_staff_accounts), "")
            }
            else {
                val busiest = staff.maxOfOrNull { it.openChats() } ?: 0
                staff.forEachIndexed { index, account ->
                    key(account.uid) {
                        OliveSection(Modifier.oliveAppear(index.coerceAtMost(5))) { StaffWorkloadRow(account, busiest) }
                    }
                }
            }
            session.adminStaffError?.let {
                AccessibleMessage(
                    reasonedText(it, session.runtime.adminPreloader.staffErrorReason),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Status(session)
        }
    }
}

/** Support chats assigned to this staff member that are not closed yet. */
private fun AdminAccountSummary.openChats(): Int = (supportChats - closedSupportChats).coerceAtLeast(0)

/** On shift, clocked out or unavailable; null when the server does not report it. */
@Composable
private fun AdminAccountSummary.availabilityLabel(): String? = when {
    available == null -> null
    clockedOutAt > 0L -> stringResource(R.string.admin_status_clocked_out)
    available -> stringResource(R.string.admin_status_available)
    else -> stringResource(R.string.admin_status_unavailable)
}

/**
 * One staff member: who they are, open chats at a glance, then plan and chat totals.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StaffWorkloadRow(account: AdminAccountSummary, busiest: Int) {
    val summary = pluralStringResource(
        R.plurals.admin_staff_workload_accessibility,
        account.safetyPlans,
        account.username,
        account.safetyPlans,
        account.completedSafetyPlans,
        account.supportChats,
        account.closedSupportChats,
    )
    val status = account.availabilityLabel()
    val open = account.openChats()
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics { 
            contentDescription = listOfNotNull(summary, status).joinToString(". ")
        }
            .padding(OliveSpace.lg),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveAvatar(account.username)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(account.username, style = MaterialTheme.typography.titleMedium)
                if (account.fullName.isNotBlank()) Text(account.fullName, style = MaterialTheme.typography.bodyMedium, color = Muted)
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            status?.let {
                val (icon, tint) = when {
                    account.clockedOutAt > 0L -> Icons.Outlined.PauseCircle to OliveTileColor.Plum
                    account.available == true -> Icons.Outlined.CheckCircle to OliveTileColor.Leaf
                    else -> Icons.Outlined.Schedule to OliveTileColor.Honey
                }
                OliveChip(it, icon = icon, tint = tint)
            }
            OliveChip(
                pluralStringResource(R.plurals.admin_open_chats, open, open),
                icon = Icons.Outlined.Forum,
                tint = OliveTileColor.Sky,
            )
        }
        // Open chats compared with the busiest person.
        AdminBar(if (busiest > 0) open.toFloat() / busiest else 0f, OliveTint.Sky.solid)
        val plans: @Composable (Modifier) -> Unit = { modifier ->
            WorkloadTotal(
                stringResource(R.string.admin_safety_plan_tasks),
                account.safetyPlans,
                account.completedSafetyPlans,
                stringResource(R.string.admin_completed),
                modifier,
                OliveTint.Plum,
            )
        }
        val chats: @Composable (Modifier) -> Unit = { modifier ->
            WorkloadTotal(
                stringResource(R.string.admin_support_chat_tasks),
                account.supportChats,
                account.closedSupportChats,
                stringResource(R.string.admin_closed),
                modifier,
                OliveTint.Sky,
            )
        }
        if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
            plans(Modifier.fillMaxWidth())
            chats(Modifier.fillMaxWidth())
        } else Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            plans(Modifier.weight(1f).fillMaxHeight())
            chats(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/**
 * A large total with its label and finished count; each part wraps instead of clipping.
 */
@Composable
private fun WorkloadTotal(label: String, total: Int, finished: Int, finishedLabel: String, modifier: Modifier, tint: OliveTint) {
    Column(
        modifier.clip(oliveBlockShape()).oliveWash(tint).padding(OliveSpace.lg),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        Text("${adminCount(total)}", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = tint.solid)
        Text(label, style = MaterialTheme.typography.bodyMedium)
        AdminBar(if (total > 0) finished.toFloat() / total else 0f, tint.solid)
        Text("$finished $finishedLabel", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
