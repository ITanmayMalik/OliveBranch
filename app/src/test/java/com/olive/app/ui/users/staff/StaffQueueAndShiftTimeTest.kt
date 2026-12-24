// Tests queue order and shift time rules for staff.
package com.olive.app.ui.users.staff

import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.STAFF_HANDOVER_WAIT
import com.olive.app.data.messaging.SUPPORT_TAG_NEEDS_ADMIN
import com.olive.app.data.messaging.SUPPORT_TAG_PLAN_CONSULT
import com.olive.app.data.messaging.SUPPORT_TAG_SUPPORT
import com.olive.app.data.safety.SafetyConsultation
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StaffQueueAndShiftTimeTest {
    private val minute = 60_000L
    private val hour = 60 * minute

    private fun ticket(
        id: String,
        sender: String = "owner",
        updatedAt: Long = 100L,
        tag: String = SUPPORT_TAG_SUPPORT,
        messageId: String = "message",
        closedAt: Long = 0L,
    ) = ChatConversation(
        id = id, friendshipId = id, participantIds = listOf("owner", "friend", "staff", "admin"),
        participantUsernames = emptyMap(), updatedAt = updatedAt, lastMessageId = messageId, lastSenderUid = sender,
        type = "SUPPORT", ownerUid = "owner", staffUid = "staff", adminUid = "admin", supportTag = tag, closedAt = closedAt,
    )

    private fun queue(
        conversations: List<ChatConversation>,
        consultations: List<SafetyConsultation> = emptyList(),
        archived: Set<String> = emptySet(),
        unread: Set<String> = emptySet(),
    ) = staffQueue(conversations, consultations, "staff", archived) { it.id in unread }

    @Test
    fun longestWaitComesFirstAndOtherReasonsFollowInOrder() {
        val result = queue(
            listOf(
                ticket("admin", sender = "staff", tag = SUPPORT_TAG_NEEDS_ADMIN, updatedAt = 1),
                ticket("recent", updatedAt = 300),
                ticket("unread", sender = "admin", updatedAt = 2),
                ticket("oldest", updatedAt = 200),
                ticket("answered", sender = "staff", updatedAt = 3),
                ticket("no-time-yet", updatedAt = 0),
            ),
            consultations = listOf(SafetyConsultation("person", "Name", staffUid = "staff", ticketNumber = 4)),
            unread = setOf("unread", "recent"),
        )
        assertEquals(listOf("oldest", "recent", "no-time-yet", "unread", "admin", "plan_person"), result.map { it.key })
        assertEquals(StaffQueueReason.PlanConsultation, result.last().reason)
    }

    @Test
    fun eachTicketAppearsOnceAndUnassignedPlansStayHidden() {
        val plan = SafetyConsultation("person", "Name", conversationId = "consult", staffUid = "staff")
        val result = queue(
            listOf(ticket("consult", tag = SUPPORT_TAG_PLAN_CONSULT)),
            consultations = listOf(plan, SafetyConsultation("other", "Other")),
        )
        assertEquals(listOf("consult"), result.map { it.key })
        assertEquals(plan, result.single().consultation)
        assertEquals(StaffQueueReason.WaitingForReply, result.single().reason)
    }

    @Test
    fun closedTicketsAreHiddenAndArchivedOnesReturnOnlyForANewMessage() {
        val conversations = listOf(ticket("closed", closedAt = 5), ticket("quiet"), ticket("wrote-again"))
        val result = queue(conversations, archived = setOf("quiet", "wrote-again"), unread = setOf("wrote-again"))
        assertEquals(listOf("wrote-again"), result.map { it.key })
    }

    @Test
    fun onlyAPersonalMemberCountsAsWaiting() {
        assertTrue(isWaitingForStaffReply(ticket("a"), "staff"))
        assertTrue(isWaitingForStaffReply(ticket("a", sender = "friend"), "staff"))
        assertTrue(isWaitingForStaffReply(ticket("a", sender = "", messageId = ""), "staff"))
        assertFalse(isWaitingForStaffReply(ticket("a", sender = "staff"), "staff"))
        assertFalse(isWaitingForStaffReply(ticket("a", sender = "admin"), "staff"))
        assertFalse(isWaitingForStaffReply(ticket("a", sender = "previous-staff"), "staff"))
    }

    @Test
    fun returnCountIncludesOnlyPeopleWhoChoseToWait() {
        val away = ticket("a").copy(staffClockedOutAt = 9)
        val waiting = away.copy(id = "b", staffHandoverChoice = STAFF_HANDOVER_WAIT)
        assertEquals(1, peopleWaitingForReturn(listOf(away, waiting, waiting.copy(id = "c", closedAt = 1)), "staff"))
    }

    @Test
    fun shiftPhaseOpensClockOutTenMinutesBeforeTheEnd() {
        val end = 10 * hour
        assertEquals(StaffShiftPhase.Loading, staffShiftPhase(false, end, 0, 0))
        assertEquals(StaffShiftPhase.OffShift, staffShiftPhase(true, 0, 0, 0))
        assertEquals(StaffShiftPhase.OnShift, staffShiftPhase(true, end, 0, end - 10 * minute - 1))
        assertEquals(StaffShiftPhase.ClockOutOpen, staffShiftPhase(true, end, 0, end - 10 * minute))
        assertEquals(StaffShiftPhase.Overtime, staffShiftPhase(true, end, 0, end))
        assertEquals(StaffShiftPhase.ClockedOut, staffShiftPhase(true, end, 1, end))
    }

    @Test
    fun remainingTimeRoundsUpAndWaitingTimeRoundsDown() {
        assertEquals(StaffDuration(0, 0, 1), timeLeft(1))
        assertEquals(StaffDuration(0, 2, 0), timeLeft(2 * hour))
        assertEquals(StaffDuration(0, 0, 0), timeLeft(-5))
        assertEquals(StaffDuration(0, 0, 0), timePassed(minute - 1))
        assertEquals(StaffDuration(1, 1, 5), timePassed(25 * hour + 5 * minute))
    }

    @Test
    fun clockWakesWhenClockOutOpens() {
        val end = hour
        assertEquals(20_000L, shiftTickDelay(0, end))
        assertEquals(3_000L, shiftTickDelay(end - 10 * minute - 3_000, end))
        assertEquals(20_000L, shiftTickDelay(end + 1, end))
    }

    @Test
    fun chosenEndRollsToTomorrowButNeverPastSixteenHours() {
        val now = Instant.parse("2030-01-01T22:00:00Z").toEpochMilli()
        assertEquals(now + 8 * hour, nextShiftEnd(now, 6, 0, ZoneOffset.UTC))
        assertEquals(now + hour, nextShiftEnd(now, 23, 0, ZoneOffset.UTC))
        assertNull(nextShiftEnd(now, 21, 0, ZoneOffset.UTC))
        assertEquals(now + 2 * hour, extendedShiftEnd(now, now + hour, hour))
        assertEquals(now + hour, extendedShiftEnd(now, now - hour, hour))
        assertNull(extendedShiftEnd(now, now + 16 * hour, minute))
    }
}
