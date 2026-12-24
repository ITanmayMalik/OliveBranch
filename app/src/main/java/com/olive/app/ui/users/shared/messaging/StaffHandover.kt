// Support chats, shows when staff have clocked out and lets the ticket owner decide what happens next.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.ChatMembershipAction
import com.olive.app.data.messaging.ChatMembershipEvent
import com.olive.app.data.messaging.STAFF_HANDOVER_WAIT
import com.olive.app.ui.session.StaffHandoverUiState
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel

/**
 * Finds staff who were replaced in a chat, so their old messages keep the anonymous staff label.
 *
 * Someone who was replaced and later assigned again is current staff, not former staff.
 *
 * @param events Membership events in any order.
 * @return Account IDs of staff who no longer belong to the chat.
 */
internal fun formerStaffUids(events: List<ChatMembershipEvent>): Set<String> {
    val former = mutableSetOf<String>()
    var assigned = ""
    for (event in events.sortedBy(ChatMembershipEvent::createdAt)) {
        when (event.action) {
            ChatMembershipAction.STAFF_CLOCKED_OUT, ChatMembershipAction.STAFF_RETURNED -> assigned = event.participantUid
            ChatMembershipAction.STAFF_REPLACED -> {
                // An event without the replaced account still follows that account's own clock-out event.
                former += event.previousUid.ifBlank { assigned }
                former -= event.participantUid
                assigned = event.participantUid
            }
            ChatMembershipAction.ADDED, ChatMembershipAction.REMOVED, ChatMembershipAction.ADMIN_HELP_REQUESTED -> Unit
        }
    }
    return former.filterTo(mutableSetOf(), String::isNotBlank)
}

/**
 * Shows that the assigned staff member is away. The ticket owner can ask for someone new at any time.
 *
 * @param session The active session supplying the account and handover actions.
 * @param conversation The open chat.
 * @param modifier Layout modifier for the notice.
 */
@Composable
internal fun StaffHandoverBar(
    session: SessionViewModel, conversation: ChatConversation, modifier: Modifier = Modifier,
) {
    val handover by session.staffShift.handover.collectAsState()
    val currentUid = session.coverAccountId ?: return
    if (currentUid !in conversation.participantIds || !session.staffShift.isStaffAway(conversation)) return
    val owner = conversation.ownerUid == currentUid
    val waiting = conversation.staffHandoverChoice == STAFF_HANDOVER_WAIT
    val saving = handover.savingConversationId != null
    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm)
            .testTag("staff_handover_bar"),
        shape = MaterialTheme.shapes.large,
        color = oliveTintWash(OliveTileColor.Honey, ElevatedPaper, 0.12f),
        border = androidx.compose.foundation.BorderStroke(
            0.5.dp,
            oliveTintWash(OliveTileColor.Honey, OliveHairline, 0.35f),
        ),
    ) {
        // Only the message scrolls when the chat page caps the height, so the button always stays in view.
        Column(
            Modifier.padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Row(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                verticalAlignment = Alignment.Top,
            ) {
                OliveIconBadge(Icons.Outlined.Schedule, OliveTileColor.Honey, 34.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                    Text(
                        stringResource(
                            if (conversation.staffUid == currentUid) R.string.handover_staff_title else R.string.handover_title,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        color = Ink,
                    )
                    Text(
                        stringResource(
                            when {
                                owner && waiting -> R.string.handover_bar_waiting
                                owner -> R.string.handover_bar_undecided
                                conversation.staffUid == currentUid -> R.string.handover_bar_staff
                                else -> R.string.handover_bar_member
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Ink,
                    )
                }
            }
            if (owner) {
                OutlinedButton(
                    onClick = {
                        session.noteInteraction()
                        session.staffShift.requestNewStaff(conversation.id)
                    },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("request_staff_member"),
                ) { RequestLabel(handover, conversation.id, R.string.handover_request_staff) }
                HandoverError(session, handover, conversation.id)
            }
        }
    }
}

/**
 * Tells the ticket owner once that their staff member clocked out and asks what they would like to do.
 *
 * @param session The active session. Nothing is shown over a cover app or lock screen.
 */
@Composable
internal fun StaffClockedOutPopup(session: SessionViewModel) {
    if (session.screen != SessionScreen.Safe) return
    val controller = session.staffShift
    val handover by controller.handover.collectAsState()
    val owned = session.messages.conversations.filter {
        it.type == "SUPPORT" && it.ownerUid == session.coverAccountId
    }
    // New staff may still need the chat key if the app closed right after they were requested.
    LaunchedEffect(session.coverAccountId, owned.map { it.id to it.participantIds }) { controller.resumeKeySharing() }
    val conversation = controller.clockOutToAnnounce() ?: return
    LaunchedEffect(conversation.id, conversation.staffClockedOutAt) { controller.markAnnounced(conversation) }
    val saving = handover.savingConversationId != null
    AlertDialog(
        onDismissRequest = { if (!saving) controller.dismissAnnouncement() },
        modifier = Modifier.testTag("staff_clocked_out_popup"),
        icon = { OliveIconBadge(Icons.Outlined.Schedule, OliveTileColor.Honey, 40.dp) },
        title = { Text(stringResource(R.string.handover_title), textAlign = TextAlign.Center) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.handover_popup_body))
                Text(stringResource(R.string.handover_new_staff_can_read))
                HandoverError(session, handover, conversation.id)
            }
        },
        confirmButton = {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Button(
                    onClick = {
                        session.noteInteraction()
                        controller.waitForStaff(conversation.id)
                    },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("handover_wait"),
                ) { Text(stringResource(R.string.handover_wait), textAlign = TextAlign.Center) }
                OutlinedButton(
                    onClick = {
                        session.noteInteraction()
                        controller.requestNewStaff(conversation.id)
                    },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("handover_accept_new"),
                ) { RequestLabel(handover, conversation.id, R.string.handover_accept_new) }
                TextButton(
                    onClick = controller::dismissAnnouncement,
                    enabled = !saving,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("handover_not_now"),
                ) { Text(stringResource(R.string.handover_not_now)) }
                // The dialog covers the floating Quick Exit button, so it carries its own.
                if (session.usesCover) TextButton(
                    onClick = { session.quickExit() },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("handover_quick_exit"),
                ) { Text(stringResource(R.string.quick_exit)) }
            }
        },
    )
}

/**
 * Labels a request button and says when a choice is being saved.
 *
 * @param handover Current handover state.
 * @param conversationId The chat this button belongs to.
 * @param idle Label shown while nothing is saving.
 */
@Composable
private fun RequestLabel(handover: StaffHandoverUiState, conversationId: String, idle: Int) {
    val saving = handover.savingConversationId == conversationId
    Text(stringResource(if (saving) R.string.handover_saving else idle), textAlign = TextAlign.Center)
}

/**
 * Explains a failed choice and points to the hotline directory when nobody is available.
 *
 * @param session The active session used to open the directory.
 * @param handover Current handover state.
 * @param conversationId The chat whose message is shown.
 */
@Composable
private fun HandoverError(session: SessionViewModel, handover: StaffHandoverUiState, conversationId: String) {
    val error = handover.error?.takeIf { handover.errorConversationId == conversationId } ?: return
    val nobodyAvailable = error == R.string.handover_nobody_available
    // Only the user's own Safe App has the hotline page.
    val hotlines = nobodyAvailable && session.accountRole == AccountRole.USER
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(error),
            color = if (nobodyAvailable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("handover_error"),
        )
        if (hotlines) {
            Text(stringResource(R.string.handover_hotline_hint), style = MaterialTheme.typography.bodyMedium)
            TextButton(
                onClick = {
                    session.staffShift.dismissAnnouncement()
                    session.navigation.openSafePage(SafePage.Hotlines)
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("handover_hotlines"),
            ) { Text(stringResource(R.string.handover_open_hotlines)) }
        }
    }
}
