// Draws the list of people who need this staff member now.
package com.olive.app.ui.users.staff

import com.olive.app.ui.shared.OliveTextButton as TextButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
    Column(modifier.testTag("staff_queue"), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.staff_queue_title),
                style = MaterialTheme.typography.titleLarge,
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
            icon = Icons.Outlined.CloudOff,
            tint = OliveTileColor.Honey,
            actions = {
                TextButton(onClick = onReconnect) { Text(stringResource(R.string.staff_queue_reconnect)) }
            },
        )
        // A failed load says nothing about who is waiting either.
        if (loadFailed) OliveNotice(
            text = stringResource(R.string.ui_unable_to_load_messages_value, "").trim(),
            icon = Icons.Outlined.CloudOff,
            tint = OliveTileColor.Honey,
            actions = {
                TextButton(onClick = onRetry, modifier = Modifier.testTag("staff_queue_retry")) {
                    Text(stringResource(R.string.retry))
                }
            },
        )
        if (loading && items.isEmpty()) LoadingSkeleton(SkeletonLayout.TicketList)
        else if (items.isEmpty() && !disconnected && !loadFailed) OliveEmptyState(
            icon = Icons.Outlined.TaskAlt,
            title = stringResource(R.string.staff_queue_empty_title),
            message = stringResource(R.string.staff_queue_empty_message),
        )
        StaffQueueReason.entries.forEach { reason ->
            val group = items.filter { it.reason == reason }
            if (group.isNotEmpty()) StaffQueueGroup(reason, group, now, onChat, onPlan)
        }
    }
}

/**
 * Lists one group. People waiting for a reply are never folded away.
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
    val groupTitle = stringResource(R.string.staff_queue_group_count, stringResource(reason.title()), items.size)
    // A chip beside the words leaves them too little room once text is much larger.
    val roomForChip = LocalDensity.current.fontScale < LARGE_TEXT_SCALE
    val rows: @Composable ColumnScope.() -> Unit = {
        shown.forEachIndexed { index, item ->
            val markUnread = item.unread && reason != StaffQueueReason.Unread
            val detail = item.detail(now)
            val unreadText = stringResource(R.string.staff_queue_unread)
            OliveRow(
                title = item.conversation?.ticketDisplayName() ?: consultTicketLabel(item.consultation),
                subtitle = if (markUnread && !roomForChip) "$detail\n$unreadText" else detail,
                icon = reason.icon(),
                iconTint = reason.tint(),
                divider = foldable || index < shown.lastIndex,
                showChevron = true,
                trailing = if (roomForChip && markUnread) {
                    {
                        OliveChip(
                            text = unreadText,
                            icon = Icons.Outlined.MarkChatUnread,
                            tint = OliveTileColor.Sky,
                        )
                    }
                } else null,
                onClick = {
                    // A plan that needs no reply opens the plan itself. Everything else opens the chat.
                    val plan = item.consultation
                    if (plan != null && (reason == StaffQueueReason.PlanConsultation || item.conversation == null)) {
                        onPlan(plan)
                    } else item.conversation?.let(onChat)
                },
                modifier = Modifier.testTag("staff_queue_${item.key}"),
            )
        }
        if (foldable) OliveRow(
            title = if (expanded) stringResource(R.string.staff_queue_show_less)
            else stringResource(R.string.staff_queue_show_all, items.size),
            showChevron = false,
            divider = false,
            onClick = { expanded = !expanded },
        )
    }
    if (reason != StaffQueueReason.WaitingForReply) {
        OliveSection(title = groupTitle, content = rows)
        return
    }
    // People waiting for a reply get a larger heading and an outlined group of their own.
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Text(
            groupTitle,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = OliveSpace.xs).semantics { heading() },
        )
        val waitingShape = oliveCorners(26.dp)
        Surface(
            modifier = Modifier.fillMaxWidth().oliveLayer(OliveLevel.Card, waitingShape),
            shape = waitingShape,
            color = ElevatedPaper,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(2.dp, oliveReadableTint(reason.tint(), ElevatedPaper)),
        ) { Column(content = rows) }
    }
}

/**
 * Explains why a ticket is listed, with the time of its last activity when that is known.
 *
 * @param now Current time in epoch millis.
 */
@Composable
private fun StaffQueueItem.detail(now: Long): String {
    val text = stringResource(
        when (reason) {
            StaffQueueReason.WaitingForReply ->
                if (firstContact) R.string.staff_queue_first_contact else R.string.staff_queue_waiting_detail
            StaffQueueReason.Unread -> R.string.staff_queue_unread_detail
            StaffQueueReason.NeedsAdmin -> R.string.staff_queue_admin_detail
            StaffQueueReason.PlanConsultation ->
                if (consultation != null) R.string.safety_open_anonymous_plan else R.string.staff_queue_plan_chat
        }
    )
    if (lastActivityAt <= 0L || reason == StaffQueueReason.PlanConsultation) return text
    val passed = staffDurationText(timePassed(now - lastActivityAt))
    return text + "\n" + stringResource(R.string.staff_queue_last_activity, passed)
}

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

/** Accent tint for one queue reason, always paired with explicit text and icon. */
private fun StaffQueueReason.tint(): Color = when (this) {
    StaffQueueReason.WaitingForReply -> OliveTileColor.Honey
    StaffQueueReason.Unread -> OliveTileColor.Sky
    StaffQueueReason.NeedsAdmin -> OliveTileColor.Plum
    StaffQueueReason.PlanConsultation -> OliveTileColor.Leaf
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
