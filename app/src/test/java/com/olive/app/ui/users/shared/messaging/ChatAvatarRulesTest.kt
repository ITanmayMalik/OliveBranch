package com.olive.app.ui.users.shared.messaging

import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import org.junit.Assert.*
import org.junit.Test

class ChatAvatarRulesTest {
    private val pair = ChatConversation("pair", "pair", listOf("me", "friend"), emptyMap())
    private val ticket = pair.copy(id = "support-1", type = "SUPPORT", ownerUid = "me", ticketSequence = 151)

    @Test
    fun picturesAreNeverSharedWithATicketOrByOrganizationAccounts() {
        assertTrue(maySharePicture(AccountRole.USER, pair))
        assertTrue(maySharePicture(AccountRole.SAFE_CONTACT, pair))
        assertFalse(maySharePicture(AccountRole.USER, ticket))
        assertFalse(maySharePicture(AccountRole.STAFF, pair))
        assertFalse(maySharePicture(AccountRole.ADMIN, pair))
    }

    @Test
    fun onlyTheOtherPersonOfAOneToOneChatHasAPicture() {
        assertEquals("friend", pictureUid(pair, "me"))
        assertNull(pictureUid(ticket, "me"))
        assertNull(pictureUid(pair.copy(participantIds = listOf("me", "friend", "third")), "me"))
    }

    @Test
    fun staffSeeTheTicketNumber() {
        assertEquals("151", ticketAvatarText(ticket))
        assertNull(ticketAvatarText(ticket.copy(ticketSequence = -1L)))
    }
}
