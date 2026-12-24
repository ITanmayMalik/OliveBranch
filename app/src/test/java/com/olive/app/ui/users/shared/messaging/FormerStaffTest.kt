package com.olive.app.ui.users.shared.messaging

import com.olive.app.data.messaging.ChatMembershipAction
import com.olive.app.data.messaging.ChatMembershipEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class FormerStaffTest {
    private fun event(action: ChatMembershipAction, participant: String, at: Long, previous: String = "") =
        ChatMembershipEvent("$action-$at", action, "owner", "", participant, "", at, previous)

    @Test
    fun onlyReplacedStaffAreFormer() {
        assertEquals(emptySet<String>(), formerStaffUids(emptyList()))
        assertEquals(
            emptySet<String>(),
            formerStaffUids(listOf(
                event(ChatMembershipAction.STAFF_CLOCKED_OUT, "a", 1), event(ChatMembershipAction.STAFF_RETURNED, "a", 2),
                event(ChatMembershipAction.REMOVED, "friend", 3),
            )),
        )
        val handovers = listOf(
            event(ChatMembershipAction.STAFF_REPLACED, "c", 4, previous = "b"),
            event(ChatMembershipAction.STAFF_REPLACED, "b", 2, previous = "a"),
        )
        assertEquals(setOf("a", "b"), formerStaffUids(handovers))
        assertEquals(
            setOf("b", "c"),
            formerStaffUids(handovers + event(ChatMembershipAction.STAFF_REPLACED, "a", 6, previous = "c")),
        )
    }

    @Test
    fun aReplacementWithoutThePreviousAccountUsesTheEarlierClockOut() {
        assertEquals(setOf("a"), formerStaffUids(listOf(
            event(ChatMembershipAction.STAFF_CLOCKED_OUT, "a", 1), event(ChatMembershipAction.STAFF_REPLACED, "b", 2),
        )))
        assertEquals(emptySet<String>(), formerStaffUids(listOf(event(ChatMembershipAction.STAFF_REPLACED, "b", 2))))
    }
}
