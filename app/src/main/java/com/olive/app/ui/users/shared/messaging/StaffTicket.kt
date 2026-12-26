// The staff ticket a user already has, so staff help never opens a second one by accident.
package com.olive.app.ui.users.shared.messaging

import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.SUPPORT_TAG_PLAN_CONSULT

/** The newest open staff ticket owned by [uid]. Safety plan consultations are not counted. */
internal fun newestStaffTicket(conversations: List<ChatConversation>, uid: String): ChatConversation? =
    conversations.filter {
        it.type == "SUPPORT" && it.ownerUid == uid && it.closedAt == 0L &&
            it.supportOrigin != SUPPORT_TAG_PLAN_CONSULT && it.supportTag != SUPPORT_TAG_PLAN_CONSULT
    }.maxWithOrNull(compareBy<ChatConversation> { it.ticketSequence }.thenBy { it.updatedAt })
