// The staff home summary: what is in the queue now and the next person to answer.
package com.olive.app.ui.users.staff

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.MarkChatUnread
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
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.user.dashboard.HomeProgressRing

private const val OPEN_ROWS = 3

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
    // The gold line card carries the day at a glance; its counts sit on darker tiles.
    OliveHero(Modifier.oliveAppear(1)) {
        Text(
            stringResource(R.string.home_staff_title), Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge, color = OliveGold.text,
        )
        val stats = buildList {
            add(StaffStat(waiting, R.string.home_staff_waiting, Icons.Outlined.HourglassEmpty, OliveTint.Gold, "staff_stat_waiting"))
            add(StaffStat(items.count { it.unread }, R.string.home_staff_unread,
                Icons.Outlined.MarkChatUnread, OliveTint.Sky, "staff_stat_unread"))
            if (plansLoaded) add(StaffStat(items.count { it.consultation != null }, R.string.home_staff_plans,
                Icons.Outlined.HealthAndSafety, OliveTint.Teal, "staff_stat_plans"))
        }
        val columns = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 1 else 2
        stats.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                row.forEach { StaffStatTile(it, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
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
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("staff_next_ticket"),
        ) { Text(stringResource(R.string.home_staff_next)) }
    }
}

private class StaffStat(val count: Int, val label: Int, val icon: ImageVector, val tint: OliveTint, val tag: String)

/** One total with its badge. It reads as a single item. */
@Composable
private fun StaffStatTile(stat: StaffStat, modifier: Modifier) {
    val label = stringResource(stat.label)
    val description = "${stat.count} $label"
    val tileShape = oliveCorners(20.dp)
    Column(
        modifier.testTag(stat.tag).oliveLayer(OliveLevel.Group, tileShape)
            .background(ElevatedPaper, tileShape).padding(OliveSpace.md)
            .clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            OliveShapeIcon(stat.icon, stat.tint, size = 40.dp, solid = true)
            StaffNumber(
                stat.count.toString(),
                MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Black),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Lists this account's open tickets that the queue above does not already show.
 *
 * @param tickets Open tickets that need nothing right now.
 * @param now Current time in epoch millis.
 * @param onChat Opens one chat.
 */
@Composable
internal fun StaffOpenTickets(tickets: List<ChatConversation>, now: Long, onChat: (ChatConversation) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val ordered = tickets.sortedByDescending { it.updatedAt }
    val shown = if (expanded) ordered else ordered.take(OPEN_ROWS)
    Column(
        Modifier.fillMaxWidth().testTag("staff_open_tickets").staffSmoothSize().padding(horizontal = 2.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Text(
            stringResource(R.string.staffui_open_tickets),
            Modifier.padding(horizontal = OliveSpace.xs).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        shown.forEach { ticket ->
            key(ticket.id) {
                OliveCard(
                    onClick = { onChat(ticket) },
                    modifier = Modifier.fillMaxWidth().staffArrive().heightIn(min = 64.dp)
                        .testTag("staff_open_${ticket.id}").semantics { role = Role.Button },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(OliveSpace.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                    ) {
                        OliveShapeIcon(Icons.Outlined.Forum, OliveTint.Olive, size = 44.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(ticket.ticketDisplayName(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (ticket.updatedAt > 0L) Text(
                                stringResource(
                                    R.string.staff_queue_last_activity, staffDurationText(timePassed(now - ticket.updatedAt)),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                            )
                        }
                        if (LocalDensity.current.fontScale < LARGE_TEXT_SCALE) StaffGoDisc(OliveTint.Olive)
                    }
                }
            }
        }
        if (ordered.size > OPEN_ROWS) OliveTextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (expanded) stringResource(R.string.staff_queue_show_less)
                else stringResource(R.string.staff_queue_show_all, ordered.size),
            )
        }
    }
}
