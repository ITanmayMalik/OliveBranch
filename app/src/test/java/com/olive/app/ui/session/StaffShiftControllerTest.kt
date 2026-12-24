package com.olive.app.ui.session

import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.*
import com.olive.app.security.EncryptionUtils
import com.olive.app.security.KeyManager
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StaffShiftControllerTest {
    private val ticket = ChatConversation(
        "ticket", "ticket", listOf("owner", "staff"), mapOf("owner" to "fixture_owner", "staff" to "staff_name"),
        type = "SUPPORT", ownerUid = "owner", staffUid = "staff", staffClockedOutAt = 100L,
    )

    @Test
    fun clockOutOpensTenMinutesBeforeTheShiftEnds() {
        val end = 10_000_000L
        val state = StaffShiftUiState(shiftEndsAt = end)
        assertFalse(state.canClockOut(end - CLOCK_OUT_WINDOW_MILLIS - 1))
        assertTrue(state.canClockOut(end - CLOCK_OUT_WINDOW_MILLIS))
        assertTrue(state.canClockOut(end + 1))
        assertFalse(state.copy(clockedOutAt = 1L).canClockOut(end))
        assertFalse(StaffShiftUiState().canClockOut(end))
    }

    @Test
    fun staffShiftShowsServerStateAndExplainsARefusedClockOut() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.STAFF).use { f ->
            val repo = mock(StaffShiftRepository::class.java)
            val controller = StaffShiftController(f.runtime) { repo }
            `when`(repo.status()).thenReturn(StaffShift(true, 500L, 0L, 3))
            controller.refresh()
            f.await { controller.uiState.value.loaded }
            assertEquals(3, controller.uiState.value.openChats)
            assertTrue(controller.uiState.value.onShift)

            `when`(repo.clockOut()).thenAnswer { throw StaffShiftRefusedException() }
            controller.clockOut()
            f.await { !controller.uiState.value.saving }
            assertEquals(R.string.handover_clock_out_early, controller.uiState.value.error)
            assertTrue(controller.uiState.value.onShift)

            controller.startShift(System.currentTimeMillis() - 1)
            assertEquals(R.string.handover_shift_invalid_end, controller.uiState.value.error)
            controller.clear()
            assertEquals(StaffShiftUiState(), controller.uiState.value)
        }
    }

    @Test
    fun offlineStaffCanViewAndExerciseShiftsWithoutCreatingARepository() {
        SessionRuntimeFixture(AccountRole.STAFF, localMode = true).use { f ->
            val controller = StaffShiftController(f.runtime) { error("Offline shifts must stay local") }
            controller.refresh()
            assertTrue(controller.uiState.value.loaded)
            assertFalse(controller.uiState.value.onShift)
            controller.startShift(System.currentTimeMillis() + 30 * 60 * 1000L)
            assertTrue(controller.uiState.value.onShift)
            controller.clockOut()
            assertEquals(R.string.handover_clock_out_early, controller.uiState.value.error)
            assertTrue(controller.uiState.value.onShift)
            controller.startShift(System.currentTimeMillis() + 5 * 60 * 1000L)
            assertEquals(R.string.handover_shift_save_failed, controller.uiState.value.error)
            controller.clear()
            controller.refresh()
            controller.startShift(System.currentTimeMillis() + 5 * 60 * 1000L)
            controller.clockOut()
            assertFalse(controller.uiState.value.onShift)
            assertFalse(controller.uiState.value.available)
            assertNull(controller.uiState.value.error)
            controller.refresh()
            assertFalse(controller.uiState.value.onShift)
            controller.clear()
            assertEquals(StaffShiftUiState(), controller.uiState.value)
        }
    }

    @Test
    fun aClockOutIsAnnouncedOnceToTheOwnerAndNeverOutsideTheSafeApp() = runBlocking<Unit> {
        SessionRuntimeFixture().use { f ->
            val repo = mock(StaffShiftRepository::class.java)
            val controller = StaffShiftController(f.runtime) { repo }
            f.runtime.state.conversations = listOf(ticket)
            for (screen in listOf(SessionScreen.Cover, SessionScreen.Pin)) {
                f.runtime.state.screen = screen
                assertNull(controller.clockOutToAnnounce())
            }
            f.runtime.state.screen = SessionScreen.Safe
            assertEquals(ticket, controller.clockOutToAnnounce())
            controller.markAnnounced(ticket)
            assertEquals(ticket, controller.clockOutToAnnounce())
            controller.dismissAnnouncement()
            assertNull(controller.clockOutToAnnounce())
            verifyNoInteractions(repo)

            // A new controller stands in for a process restart.
            val restarted = StaffShiftController(f.runtime) { repo }
            assertNull(restarted.clockOutToAnnounce())
            f.runtime.state.conversations = listOf(ticket.copy(staffClockedOutAt = 200L))
            assertNotNull(restarted.clockOutToAnnounce())
            for (other in listOf(
                ticket.copy(id = "a", ownerUid = "friend"), ticket.copy(id = "b", staffClockedOutAt = 0L),
                ticket.copy(id = "c", closedAt = 5L), ticket.copy(id = "d", staffHandoverChoice = STAFF_HANDOVER_WAIT),
            )) {
                f.runtime.state.conversations = listOf(other)
                assertNull(restarted.clockOutToAnnounce())
            }
        }
    }

    @Test
    fun nobodyAvailableKeepsTheChatAndAcceptedRequestsHideTheOldNotice() = runBlocking<Unit> {
        SessionRuntimeFixture().use { f ->
            val repo = mock(StaffShiftRepository::class.java)
            val controller = StaffShiftController(f.runtime) { repo }
            f.runtime.state.conversations = listOf(ticket)
            `when`(repo.requestNewStaff("ticket")).thenAnswer { throw StaffShiftRefusedException() }
            controller.requestNewStaff("ticket")
            f.await { controller.handover.value.savingConversationId == null }
            assertEquals(R.string.handover_nobody_available, controller.handover.value.error)
            assertEquals("ticket", controller.handover.value.errorConversationId)
            assertEquals(listOf(ticket), f.runtime.state.conversations)
            assertTrue(controller.isStaffAway(ticket))

            doReturn(Unit).`when`(repo).requestNewStaff("ticket")
            controller.requestNewStaff("ticket")
            f.await { controller.handover.value.replaced != null }
            assertNull(controller.handover.value.error)
            assertFalse(controller.isStaffAway(ticket))
            assertTrue(controller.isStaffAway(ticket.copy(staffClockedOutAt = 300L)))
        }
    }

    @Test
    fun onlyTheTicketOwnerCanChooseAndLocalModeExplainsSignIn() = runBlocking<Unit> {
        SessionRuntimeFixture().use { f ->
            val repo = mock(StaffShiftRepository::class.java)
            val controller = StaffShiftController(f.runtime) { repo }
            f.runtime.state.conversations = listOf(ticket.copy(ownerUid = "friend"))
            controller.requestNewStaff("ticket")
            controller.waitForStaff("ticket")
            controller.clockOut()
            verifyNoInteractions(repo)
        }
        SessionRuntimeFixture(localMode = true).use { f ->
            val controller = StaffShiftController(f.runtime)
            f.runtime.state.conversations = listOf(ticket)
            controller.waitForStaff("ticket")
            assertEquals(R.string.handover_sign_in_required, controller.handover.value.error)
        }
    }

    @Test
    fun roomKeySharingIsConfirmedByTheServerAndStopsForRemovedMembers() = runBlocking<Unit> {
        SessionRuntimeFixture().use { f ->
            val key = EncryptionUtils.generateSymmetricKey()
            `when`(f.messaging.getConversation("ticket")).thenReturn(ticket)
            `when`(f.messaging.prepareTicketParticipantNames("ticket")).thenReturn(ticket.participantUsernames)
            `when`(f.messaging.searchUsers("staff_name", "owner")).thenReturn(emptyList())
            `when`(f.secureChat.existingRoomKey("ticket", "owner")).thenReturn(key)
            `when`(f.secureChat.readyRoomKey(ticket, "owner")).thenReturn(KeyManager.UnwrappedKeyEnvelope("", key))
            assertTrue(f.runtime.conversationActions.shareRoomKeyWithMembers("ticket"))

            `when`(f.messaging.getConversation("ticket")).thenReturn(ticket.copy(participantIds = listOf("friend", "staff")))
            assertFalse(f.runtime.conversationActions.shareRoomKeyWithMembers("ticket"))
        }
    }
}
