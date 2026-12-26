package com.olive.app.ui.users.shared.messaging

import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.SUPPORT_TAG_PLAN_CONSULT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StaffTicketTest {
    private fun ticket(id: String, number: Long) = ChatConversation(
        id, "", listOf("me", "staff"), emptyMap(), type = "SUPPORT", ownerUid = "me",
        staffUid = "staff", ticketSequence = number,
    )

    @Test
    fun picksTheNewestOpenStaffTicketOfThisAccount() {
        val chats = listOf(
            ticket("old", 3), ticket("newest", 7), ticket("closed", 9).copy(closedAt = 1L),
            ticket("other", 10).copy(ownerUid = "someone"),
            ticket("plan", 11).copy(supportOrigin = SUPPORT_TAG_PLAN_CONSULT),
            ticket("direct", 12).copy(type = "DIRECT"),
        )

        assertEquals("newest", newestStaffTicket(chats, "me")?.id)
        assertNull(newestStaffTicket(chats, "nobody"))
    }
}
