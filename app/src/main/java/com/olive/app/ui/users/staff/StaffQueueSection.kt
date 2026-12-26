// Draws the list of people who need this staff member now.
package com.olive.app.ui.users.staff

import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.safety.SafetyConsultation
import com.olive.app.ui.shared.*

private const val COLLAPSED_ROWS = 3

/**
 * Shows every ticket that needs attention, grouped by why it needs it.
 *
 * @param items Tickets already ordered by [staffQueue].
 * @param now Current time in epoch millis.
 * @param loading Whether chats are still loading.
 * @param loadFailed Whether chats could not be loaded.
 * @param onRetry Loads the chats again.
 * @param disconnected Whether chats need the account password before they can update.
 * @param onReconnect Opens the chat page, which holds the reconnect form.
 * @param onChat Opens one chat.
 * @param onPlan Opens one consultation.
 */
@Composable
internal fun StaffQueueSection(
    items: List<StaffQueueItem>,
    now: Long,
    loading: Boolean,
    disconnected: Boolean,
    onReconnect: () -> Unit,
    onChat: (ChatConversation) -> Unit,
    onPlan: (SafetyConsultation) -> Unit,
    modifier: Modifier = Modifier,
    loadFailed: Boolean = false,
    onRetry: () -> Unit = {},
) {
    val waiting = items.count { it.reason == StaffQueueReason.WaitingForReply }
    Column(
        modifier.testTag("staff_queue").staffSmoothSize().padding(horizontal = 2.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.staff_queue_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                modifier = Modifier.semantics { heading() },
            )
            if (waiting > 0) Text(
                pluralStringResource(R.plurals.staff_queue_summary, waiting, waiting),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
        }
        // Without a live connection an empty list does not mean that nobody is waiting.
        if (disconnected) OliveNotice(
            text = stringResource(R.string.staff_queue_disconnected),
            modifier = Modifier.oliveEaseIn(),
            icon = Icons.Outlined.CloudOff,
            tint = OliveTileColor.Honey,
            actions = {
                TextButton(onClick = onReconnect) { Text(stringResource(R.string.staff_queue_reconnect)) }
            },
        )
        // A failed load says nothing about who is waiting either.
        if (loadFailed) OliveNotice(
            text = stringResource(R.string.ui_unable_to_load_messages_value, "").trim(),
            modifier = Modifier.oliveEaseIn(),
            icon = Icons.Outlined.CloudOff,
            tint = OliveTileColor.Honey,
            actions = {
                TextButton(onClick = onRetry, modifier = Modifier.testTag("staff_queue_retry")) {
                    Text(stringResource(R.string.retry))
                }
            },
        )
        if (loading && items.isEmpty()) LoadingSkeleton(SkeletonLayout.TicketList, rows = COLLAPSED_ROWS)
        else if (items.isEmpty() && !disconnected && !loadFailed) OliveEmptyState(
            icon = Icons.Outlined.TaskAlt,
            title = stringResource(R.string.staff_queue_empty_title),
            message = stringResource(R.string.staff_queue_empty_message),
        )
        StaffQueueReason.entries.forEach { reason ->
            val group = items.filter { it.reason == reason }
            if (group.isNotEmpty()) key(reason) { StaffQueueGroup(reason, group, now, onChat, onPlan) }
        }
    }
}

/**
 * Lists one group as raised rows. People waiting for a reply are never folded away.
 *
 * @param reason Why these tickets need attention.
 * @param items Tickets in this group.
 * @param now Current time in epoch millis.
 * @param onChat Opens one chat.
 * @param onPlan Opens one consultation.
 */
@Composable
private fun StaffQueueGroup(
    reason: StaffQueueReason,
    items: List<StaffQueueItem>,
    now: Long,
    onChat: (ChatConversation) -> Unit,
    onPlan: (SafetyConsultation) -> Unit,
) {
    var expanded by rememberSaveable(reason) { mutableStateOf(false) }
    val foldable = reason != StaffQueueReason.WaitingForReply && items.size > COLLAPSED_ROWS
    val shown = if (foldable && !expanded) items.take(COLLAPSED_ROWS) else items
    val urgent = reason == StaffQueueReason.WaitingForReply
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Text(
            stringResource(R.string.staff_queue_group_count, stringResource(reason.title()), items.size),
            Modifier.padding(horizontal = OliveSpace.xs).oliveFreshen(items.size).semantics { heading() },
            style = if (urgent) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = reason.tint(0L).solid,
        )
        shown.forEach { item ->
            key(item.key) {
                StaffQueueRow(item, now) {
                    // A plan that needs no reply opens the plan itself. Everything else opens the chat.
                    val plan = item.consultation
                    if (plan != null && (reason == StaffQueueReason.PlanConsultation || item.conversation == null)) {
                        onPlan(plan)
                    } else item.conversation?.let(onChat)
                }
            }
        }
        if (foldable) TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (expanded) stringResource(R.string.staff_queue_show_less)
                else stringResource(R.string.staff_queue_show_all, items.size),
            )
        }
    }
}

/** One person to look after: why, how long, and a single action. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StaffQueueRow(item: StaffQueueItem, now: Long, onClick: () -> Unit) {
    // A plan has no reply clock, so only chats show a waiting time.
    val timed = item.lastActivityAt > 0L && item.reason != StaffQueueReason.PlanConsultation
    val tint = item.reason.tint(if (timed) now - item.lastActivityAt else 0L)
    val markUnread = item.unread && item.reason != StaffQueueReason.Unread
    OliveCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().staffArrive().heightIn(min = 72.dp)
            .testTag("staff_queue_${item.key}").semantics { role = Role.Button },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = OliveSpace.md, vertical = OliveSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveShapeIcon(item.reason.icon(), tint, size = 48.dp, solid = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                Text(
                    item.conversation?.ticketDisplayName() ?: consultTicketLabel(item.consultation),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                )
                Text(item.detail(), style = MaterialTheme.typography.bodySmall, color = Muted)
                if (timed || markUnread) FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    if (timed) StaffWaitPill(now - item.lastActivityAt, tint)
                    if (markUnread) OliveChip(
                        text = stringResource(R.string.staff_queue_unread),
                        icon = Icons.Outlined.MarkChatUnread,
                        tint = OliveTileColor.Sky,
                    )
                }
            }
            // Enlarged text needs the whole width.
            if (LocalDensity.current.fontScale < LARGE_TEXT_SCALE) StaffGoDisc(tint)
        }
    }
}

/** How long since the ticket last changed, big enough to compare down the list. */
@Composable
private fun StaffWaitPill(millis: Long, tint: OliveTint) {
    val passed = staffDurationText(timePassed(millis))
    val spoken = stringResource(R.string.staff_queue_last_activity, passed)
    Row(
        Modifier.background(tint.soft, OlivePill).padding(horizontal = 10.dp, vertical = OliveSpace.xs)
            .clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.Outlined.Schedule, null, Modifier.size(16.dp), tint = tint.solid)
        StaffNumber(
            passed,
            MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Black),
            color = tint.solid,
        )
    }
}

/** Explains why a ticket is listed. */
@Composable
private fun StaffQueueItem.detail(): String = stringResource(
    when (reason) {
        StaffQueueReason.WaitingForReply ->
            if (firstContact) R.string.staff_queue_first_contact else R.string.staff_queue_waiting_detail
        StaffQueueReason.Unread -> R.string.staff_queue_unread_detail
        StaffQueueReason.NeedsAdmin -> R.string.staff_queue_admin_detail
        StaffQueueReason.PlanConsultation ->
            if (consultation != null) R.string.safety_open_anonymous_plan else R.string.staff_queue_plan_chat
    }
)

/** Heading resource for one group. */
private fun StaffQueueReason.title(): Int = when (this) {
    StaffQueueReason.WaitingForReply -> R.string.staff_queue_waiting
    StaffQueueReason.Unread -> R.string.staff_queue_unread
    StaffQueueReason.NeedsAdmin -> R.string.staff_queue_admin
    StaffQueueReason.PlanConsultation -> R.string.staff_queue_plans
}

/** Icon for one group. The heading carries the same meaning in words. */
private fun StaffQueueReason.icon(): ImageVector = when (this) {
    StaffQueueReason.WaitingForReply -> Icons.Outlined.PendingActions
    StaffQueueReason.Unread -> Icons.Outlined.MarkChatUnread
    StaffQueueReason.NeedsAdmin -> Icons.Outlined.AdminPanelSettings
    StaffQueueReason.PlanConsultation -> Icons.Outlined.HealthAndSafety
}

/** Long enough without a reply that the row turns warmer. */
private const val LONG_WAIT_MILLIS = 30 * 60 * 1000L

/** Accent for one queue reason, always paired with explicit text and icon. */
private fun StaffQueueReason.tint(waited: Long): OliveTint = when (this) {
    StaffQueueReason.WaitingForReply -> if (waited >= LONG_WAIT_MILLIS) OliveTint.Clay else OliveTint.Gold
    StaffQueueReason.Unread -> OliveTint.Sky
    StaffQueueReason.NeedsAdmin -> OliveTint.Plum
    StaffQueueReason.PlanConsultation -> OliveTint.Olive
}

/**
 * Names a consultation by ticket number so the person stays anonymous.
 *
 * @param consultation Consultation to name.
 */
internal fun consultTicketLabel(consultation: SafetyConsultation?): String {
    val number = consultation?.ticketNumber ?: -1L
    return if (number >= 0L) "Consult Ticket #$number" else "Consult Ticket"
}
