// The staff home summary: what is in the queue now and the next person to answer.
package com.olive.app.ui.users.staff

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.olive.app.R
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.user.dashboard.HomeProgressRing
import com.olive.app.ui.users.user.dashboard.HomeStat
import com.olive.app.ui.users.user.dashboard.HomeStatGrid

/**
 * Shows totals for the loaded queue. It describes the work waiting, never how one staff member compares.
 *
 * @param items Queue already worked out for this account.
 * @param openTickets Open tickets assigned to this account.
 * @param answered Those tickets where nobody is waiting on this account.
 * @param plansLoaded Whether consultations have loaded.
 * @param onChat Opens one chat.
 */
@Composable
internal fun StaffHomeSummary(
    items: List<StaffQueueItem>,
    openTickets: Int,
    answered: Int,
    plansLoaded: Boolean,
    onChat: (ChatConversation) -> Unit,
) {
    val waiting = items.count { it.reason == StaffQueueReason.WaitingForReply }
    // The queue lists the longest wait first.
    val next = items.firstOrNull { it.reason == StaffQueueReason.WaitingForReply }?.conversation
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        Text(
            stringResource(R.string.home_staff_title), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        HomeStatGrid(buildList {
            add(HomeStat(waiting.toString(), stringResource(R.string.home_staff_waiting),
                Icons.Outlined.HourglassEmpty, "staff_stat_waiting"))
            add(HomeStat(items.count { it.unread }.toString(), stringResource(R.string.home_staff_unread),
                Icons.Outlined.MarkChatUnread, "staff_stat_unread"))
            if (plansLoaded) add(HomeStat(items.count { it.consultation != null }.toString(),
                stringResource(R.string.home_staff_plans), Icons.Outlined.HealthAndSafety, "staff_stat_plans"))
        })
        if (openTickets > 0) Row(
            Modifier.fillMaxWidth().testTag("staff_answered").semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            HomeProgressRing(answered, openTickets, Icons.Outlined.TaskAlt)
            Text(
                stringResource(R.string.home_staff_answered, answered, openTickets),
                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (next != null) OliveButton(
            onClick = { onChat(next) },
            modifier = Modifier.fillMaxWidth().testTag("staff_next_ticket"),
        ) { Text(stringResource(R.string.home_staff_next)) }
    }
}
