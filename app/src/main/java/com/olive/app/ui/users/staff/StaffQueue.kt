// Works out which people a staff member should look at first, using only data already on the session.
package com.olive.app.ui.users.staff

import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.STAFF_HANDOVER_WAIT
import com.olive.app.data.messaging.SUPPORT_TAG_NEEDS_ADMIN
import com.olive.app.data.messaging.SUPPORT_TAG_PLAN_CONSULT
import com.olive.app.data.safety.SafetyConsultation

/** Declared in the order staff should work through them. */
internal enum class StaffQueueReason { WaitingForReply, Unread, NeedsAdmin, PlanConsultation }

/** One ticket in the queue. A ticket appears once, under its most urgent reason. */
internal data class StaffQueueItem(
    val key: String,
    val reason: StaffQueueReason,
    val conversation: ChatConversation? = null,
    val consultation: SafetyConsultation? = null,
    val unread: Boolean = false,
) {
    /** True when a new ticket has no messages from anyone yet. */
    val firstContact: Boolean get() = conversation != null && conversation.lastSenderUid.isBlank()

    /** Last time the ticket changed, or 0 when it is not known. */
    val lastActivityAt: Long get() = conversation?.updatedAt ?: 0L
}

/**
 * Checks whether the next message should come from this staff member.
 *
 * The last sender must still be a personal member of the ticket. A message from a staff member who has since
 * been replaced, or from the administrator, does not mean the person is waiting.
 *
 * @param conversation Support ticket to check.
 * @param staffUid Signed in staff account.
 */
internal fun isWaitingForStaffReply(conversation: ChatConversation, staffUid: String): Boolean {
    val sender = conversation.lastSenderUid
    if (sender.isBlank()) return conversation.lastMessageId.isBlank()
    return sender != staffUid && sender != conversation.staffUid && sender != conversation.adminUid &&
        (sender == conversation.ownerUid || sender in conversation.participantIds)
}

/**
 * Lists open tickets by urgency. People waiting for a reply come first, longest wait at the top.
 *
 * @param conversations Conversations already loaded for this account.
 * @param consultations Plan consultations already loaded for this account.
 * @param staffUid Signed in staff account.
 * @param archivedIds Conversations this account archived.
 * @param isUnread Whether a conversation has a message this account has not opened.
 */
internal fun staffQueue(
    conversations: List<ChatConversation>,
    consultations: List<SafetyConsultation>,
    staffUid: String,
    archivedIds: Set<String>,
    isUnread: (ChatConversation) -> Boolean,
): List<StaffQueueItem> {
    val assigned = consultations.filter { it.staffUid.isNotBlank() }
    val consultationByChat = assigned.filter { it.conversationId.isNotBlank() }.associateBy { it.conversationId }
    val tickets = conversations
        .filter { it.type == "SUPPORT" && it.closedAt == 0L && staffUid in it.participantIds }
        .mapNotNull { conversation ->
            val unread = isUnread(conversation)
            val waiting = isWaitingForStaffReply(conversation, staffUid)
            // Archiving hides a quiet ticket, but never a new message from someone who needs an answer.
            if (conversation.id in archivedIds && !(waiting && unread)) return@mapNotNull null
            val reason = when {
                waiting -> StaffQueueReason.WaitingForReply
                unread -> StaffQueueReason.Unread
                conversation.supportTag == SUPPORT_TAG_NEEDS_ADMIN -> StaffQueueReason.NeedsAdmin
                conversation.supportTag == SUPPORT_TAG_PLAN_CONSULT -> StaffQueueReason.PlanConsultation
                else -> return@mapNotNull null
            }
            StaffQueueItem(conversation.id, reason, conversation, consultationByChat[conversation.id], unread)
        }
    val listedChats = tickets.mapTo(mutableSetOf()) { it.key }
    val plansOnly = assigned.filter { it.conversationId !in listedChats }.map {
        StaffQueueItem("plan_${it.ownerUid}", StaffQueueReason.PlanConsultation, consultation = it)
    }
    return (tickets + plansOnly).sortedWith(
        compareBy<StaffQueueItem> { it.reason.ordinal }
            // A server time that has not arrived yet belongs to the newest ticket.
            .thenBy { if (it.lastActivityAt > 0L) it.lastActivityAt else Long.MAX_VALUE }
            .thenBy { it.key },
    )
}

/**
 * Counts people who chose to wait for this staff member after a clock-out.
 *
 * @param conversations Conversations already loaded for this account.
 * @param staffUid Signed in staff account.
 */
internal fun peopleWaitingForReturn(conversations: List<ChatConversation>, staffUid: String): Int =
    conversations.count {
        it.type == "SUPPORT" && it.closedAt == 0L && it.staffUid == staffUid &&
            it.staffClockedOutAt > 0L && it.staffHandoverChoice == STAFF_HANDOVER_WAIT
    }
