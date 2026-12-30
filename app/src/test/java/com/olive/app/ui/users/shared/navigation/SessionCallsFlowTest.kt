package com.olive.app.ui.users.shared.navigation

import com.olive.app.data.errors.errorWithReason

import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SessionCallsFlowTest {
    private val manager = mock(VoipManager::class.java)
    private val audio = mock(VoipAudioSession::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val controller = VoipSessionController(manager, audio, TestCallKeys())
    private val calls = SessionCalls(RuntimeEnvironment.getApplication(), scope, manager, controller, available = true)
    private val room = VoipCall("call", "Synthetic call", "owner", listOf(
        VoipParticipant("owner", VoipParticipantStatus.ACCEPTED),
        VoipParticipant("friend", VoipParticipantStatus.ACCEPTED),
        VoipParticipant("third", VoipParticipantStatus.PENDING),
    ), conversationId = "group", callKey = "test-call-key")
    private val details = LiveKitConnectionDetails("wss://voice.example.test", "fixture-token", "fixture-room")

    @org.junit.After fun cleanUp() {
        calls.close()
        scope.cancel()
    }

    @Test
    fun backgroundAuthenticationFailureDoesNotInterruptConnectedAudio() = runBlocking<Unit> {
        `when`(manager.getLiveKitConnectionDetails("call")).thenReturn(details)
        calls.joinActive(room, "owner", AccountRole.USER)
        val connected = calls.state.value
        `when`(manager.listCalls()).thenAnswer {
            throw VoipApiException(401, "unauthorized", "A valid Firebase bearer token is required")
        }
        calls.observeInvitations("owner", AccountRole.USER)
        assertEquals(connected, calls.state.value)
        assertNull(calls.message)
        assertNotNull(calls.pollingError)
        calls.joinActive(room, "owner", AccountRole.USER)
        verify(manager, times(1)).getLiveKitConnectionDetails("call")
    }

    @Test
    fun outgoingGroupCallTargetsEveryoneElseAndWrongNotificationCannotEndIt() = runBlocking<Unit> {
        val group = ChatConversation("group", "group", listOf("owner", "friend", "third"),
            mapOf("owner" to "Owner", "friend" to "Friend", "third" to "Third"), type = "GROUP")
        `when`(manager.startCall("Friend, Third", "owner", listOf("friend", "third"), "Owner", "group", "test-call-key")).thenReturn(room)
        `when`(manager.getLiveKitConnectionDetails("call")).thenReturn(details)
        calls.start(group.copy(type = "SUPPORT"), "owner", AccountRole.USER)
        assertNotNull(calls.message)
        calls.start(group, "owner", AccountRole.USER)
        assertTrue(calls.canHandleNotification("call"))
        calls.setMuted(true)
        calls.setSpeakerEnabled(true)
        val active = calls.state.value as VoipSessionState.Active
        assertTrue(active.microphoneMuted)
        assertTrue(active.speakerEnabled)
        calls.finish("owner", "wrong-call").join()
        assertTrue(calls.canHandleNotification("call"))
        calls.finish("owner", "call").join()
        assertEquals(VoipSessionState.Idle, calls.state.value)
        verify(manager).endCall("call")
    }

    @Test
    fun acceptingAnInvitationAsAGroupMemberAndLeavingKeepsTheRemoteRoom() = runBlocking<Unit> {
        val invitation = VoipInvitation("call", "owner", "Synthetic caller", VoipParticipantStatus.PENDING)
        `when`(manager.acceptCall("call", "friend")).thenReturn(room)
        `when`(manager.getLiveKitConnectionDetails("call")).thenReturn(details)
        calls.accept(invitation, "friend", AccountRole.STAFF)
        verify(manager, never()).acceptCall("call", "friend")
        calls.accept(invitation, "friend", AccountRole.SAFE_CONTACT)
        assertTrue(calls.canHandleNotification("call"))
        calls.finish("friend").join()
        verify(manager).leaveCall("call")
        verify(manager, never()).endCall("call")
        assertEquals(VoipSessionState.Idle, calls.state.value)
    }

    /** Quick Exit on a slow network must stop the connection itself, not wait for it and hang up later. */
    @Test
    fun finishingWhileConnectingStopsTheConnectionAndTellsTheService() = runBlocking<Unit> {
        val neverConnects = CompletableDeferred<Unit>()
        var connectionStopped = false
        val slowAudio = object : VoipAudioSession by audio {
            override suspend fun connect(details: LiveKitConnectionDetails, key: String) {
                try {
                    neverConnects.await()
                } catch (error: CancellationException) {
                    connectionStopped = true
                    throw error
                }
            }
        }
        val slowCalls = SessionCalls(
            RuntimeEnvironment.getApplication(), scope, manager, VoipSessionController(manager, slowAudio, TestCallKeys()), available = true,
        )
        `when`(manager.getLiveKitConnectionDetails("call")).thenReturn(details)
        val direct = room.copy(participants = room.participants.take(2))
        slowCalls.joinActive(direct, "owner", AccountRole.USER)
        assertTrue(slowCalls.state.value is VoipSessionState.Connecting)

        slowCalls.finish("owner", "wrong-call").join()
        assertFalse(connectionStopped)
        assertTrue(slowCalls.state.value is VoipSessionState.Connecting)

        withTimeout(5_000) { slowCalls.finish("owner").join() }
        assertTrue(connectionStopped)
        assertEquals(VoipSessionState.Idle, slowCalls.state.value)
        verify(manager).endCall("call")
        assertNull(slowCalls.message)
        slowCalls.close()
    }

    @Test
    fun pollingFiltersExpiredInvitesAndDecliningSuppressesTheMatchingCall() = runBlocking<Unit> {
        val incoming = room.copy(participants = room.participants.map {
            if (it.userId == "friend") it.copy(status = VoipParticipantStatus.PENDING) else it
        }, expiresAt = System.currentTimeMillis() + 60_000)
        `when`(manager.listCalls()).thenReturn(listOf(incoming, incoming.copy(callId = "expired", expiresAt = 1)))
        calls.observeInvitations("friend", AccountRole.SAFE_CONTACT)
        assertEquals(listOf("call"), calls.invitations.map { it.callId })
        assertEquals(2, calls.historyFor("group", AccountRole.USER).size)
        assertTrue(calls.historyFor("group", AccountRole.STAFF).isEmpty())
        calls.decline(calls.invitations.single(), "friend", AccountRole.SAFE_CONTACT)
        verify(manager).declineCall("call", "friend")
        assertTrue(calls.invitations.isEmpty())
        // Without an account, nothing from the last one stays.
        calls.observeInvitations("", AccountRole.USER)
        assertTrue(calls.callHistory.isEmpty())
    }

    @Test
    fun joinActiveHandlesPendingAndDeclinedMembersAndUiStateHelpersWorkCleanly() = runBlocking<Unit> {
        val joinablePending = room.copy(participants = listOf(
            VoipParticipant("owner", VoipParticipantStatus.ACCEPTED),
            VoipParticipant("third", VoipParticipantStatus.PENDING),
        ))
        val joinableRejoin = room.copy(participants = listOf(
            VoipParticipant("owner", VoipParticipantStatus.ACCEPTED),
            VoipParticipant("friend", VoipParticipantStatus.ACCEPTED),
            VoipParticipant("third", VoipParticipantStatus.DECLINED),
        ))
        `when`(manager.acceptCall("call", "third")).thenReturn(room)
        `when`(manager.getLiveKitConnectionDetails("call")).thenReturn(details)

        calls.report("Temporary message")
        assertEquals("Temporary message", calls.uiState.value.message)
        calls.clearMessage()
        assertNull(calls.uiState.value.message)

        calls.hide(VoipInvitation("hidden-call", "owner", "Caller", VoipParticipantStatus.PENDING))
        calls.joinActive(joinablePending, "third", AccountRole.STAFF)
        calls.joinActive(joinablePending, "third", AccountRole.USER)
        assertTrue(calls.state.value is VoipSessionState.Active || calls.state.value is VoipSessionState.Idle)

        assertTrue(shouldShowActiveCall(VoipSessionState.Connecting(room)))
        assertTrue(shouldShowActiveCall(VoipSessionState.Leaving(room)))
        assertFalse(shouldShowActiveCall(VoipSessionState.Idle))

        calls.finish("owner").join()
        calls.joinActive(joinableRejoin, "third", AccountRole.SAFE_CONTACT)
        calls.finish("third").join()
    }

    @Test
    fun invitationObserverDismissesEndedCallsHandlesPollFailuresAndJoinsAcceptedCall() = runBlocking<Unit> {
        val group = ChatConversation("group", "group", listOf("owner", "friend"), mapOf("owner" to "Owner", "friend" to "Friend"), type = "GROUP")
        `when`(manager.startCall("Friend", "owner", listOf("friend"), "Owner", "group", "test-call-key")).thenReturn(room)
        `when`(manager.getLiveKitConnectionDetails("call")).thenReturn(details)
        assertFalse(calls.canHandleNotification("call"))

        calls.start(group, "owner", AccountRole.USER)
        assertTrue(calls.canHandleNotification("call"))
        `when`(manager.listCalls())
            .thenReturn(listOf(room.copy(status = VoipCallStatus.ENDED)))
            .thenThrow(IllegalStateException("Poll failure"))
        calls.observeInvitations("owner", AccountRole.USER)
        assertEquals(VoipSessionState.Idle, calls.state.value)

        // Background polling failures stay out of the call-action error dialog
        calls.observeInvitations("owner", AccountRole.STAFF)
        calls.observeInvitations("owner", AccountRole.USER)
        // Re-observe triggers poll cleanly after reset
        val endedCalls = SessionCalls(RuntimeEnvironment.getApplication(), scope, manager, controller, available = true)
        try {
            endedCalls.observeInvitations("owner", AccountRole.USER)
            assertNull(endedCalls.message)
            assertEquals("Poll failure", endedCalls.pollingError)
        } finally {
            endedCalls.close()
        }

        // Accepted participant joins active room directly
        calls.joinActive(room, "owner", AccountRole.USER)
        assertEquals(VoipSessionState.Active::class, calls.state.value::class)

        // Error state dismissal path
        `when`(manager.acceptCall("err-call", "third")).thenThrow(IllegalStateException("Call broken"))
        calls.finish("third").join()
        calls.joinActive(room.copy(callId = "err-call"), "third", AccountRole.SAFE_CONTACT)
        assertEquals(
            RuntimeEnvironment.getApplication().errorWithReason(
                com.olive.app.R.string.fb_errchat_call_failed, IllegalStateException("Call broken"),
            ),
            calls.message,
        )
    }
}
