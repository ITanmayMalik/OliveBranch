package com.olive.app.ui.users.shared.navigation

import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.*
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SessionCallsVideoTest {
    private val manager = mock(VoipManager::class.java)
    private val session = CameraSession()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val calls = SessionCalls(
        RuntimeEnvironment.getApplication(), scope, manager, VoipSessionController(manager, session, TestCallKeys()), available = true,
    )
    private val room = VoipCall("call", "Synthetic call", "owner", listOf(
        VoipParticipant("owner", VoipParticipantStatus.ACCEPTED),
        VoipParticipant("friend", VoipParticipantStatus.ACCEPTED),
    ), media = VoipMedia.VIDEO, callKey = "test-call-key")
    private val invitation = VoipInvitation(
        "call", "owner", "Synthetic caller", VoipParticipantStatus.PENDING, media = VoipMedia.VIDEO,
    )

    @Before fun setUp() = runBlocking<Unit> {
        `when`(manager.acceptCall("call", "friend")).thenReturn(room)
        `when`(manager.getLiveKitConnectionDetails("call"))
            .thenReturn(LiveKitConnectionDetails("wss://voice.example.test", "fixture-token", "fixture-room"))
    }

    @After fun cleanUp() {
        calls.close()
        scope.cancel()
    }

    @Test
    fun answeringAVideoCallWithAudioNeverTurnsTheCameraOn() {
        calls.setCallScreenVisible(true)
        calls.accept(invitation, "friend", AccountRole.USER)
        assertTrue(calls.state.value is VoipSessionState.Active)
        assertTrue(session.camera.isEmpty())
    }

    @Test
    fun chosenVideoWaitsForTheCallScreenAndStopsWhenItIsHidden() {
        calls.accept(invitation, "friend", AccountRole.USER, video = true)
        assertTrue(session.camera.isEmpty())
        calls.setCallScreenVisible(true)
        assertEquals(listOf(true), session.camera)
        calls.setCallScreenVisible(false)
        assertEquals(listOf(true, false), session.camera)
        // Coming back must not show the person again without asking.
        calls.setCallScreenVisible(true)
        assertEquals(listOf(true, false), session.camera)
        assertFalse(calls.cameraBusy)
    }

    @Test
    fun hidingTheScreenInterruptsACameraThatIsStillStarting() {
        session.hold = CompletableDeferred()
        calls.setCallScreenVisible(true)
        calls.accept(invitation, "friend", AccountRole.USER, video = true)
        assertTrue(calls.cameraBusy)
        calls.setMuted(true)
        assertTrue((calls.state.value as VoipSessionState.Active).microphoneMuted)
        calls.setCallScreenVisible(false)
        assertEquals(listOf(false), session.camera)
        assertFalse(calls.cameraBusy)
    }

    @Test
    fun hangingUpDoesNotWaitForAStartingCamera() = runBlocking<Unit> {
        session.hold = CompletableDeferred()
        calls.setCallScreenVisible(true)
        calls.accept(invitation, "friend", AccountRole.USER, video = true)
        withTimeout(5_000) { calls.finish("friend").join() }
        assertEquals(VoipSessionState.Idle, calls.state.value)
        assertTrue(session.camera.isEmpty())
    }

    @Test
    fun cameraProblemIsExplainedAndTheCallGoesOn() {
        calls.setCallScreenVisible(true)
        calls.accept(invitation, "friend", AccountRole.USER)
        session.failure = IllegalStateException("Camera in use")
        calls.setCameraEnabled(true)
        assertEquals(R.string.call_camera_failed, calls.cameraNotice)
        assertTrue(calls.state.value is VoipSessionState.Active)
        calls.reportCameraDenied()
        assertEquals(R.string.call_camera_denied, calls.cameraNotice)
        calls.clearCameraNotice()
        assertNull(calls.cameraNotice)
    }

    private class CameraSession : VoipAudioSession {
        val camera = mutableListOf<Boolean>()
        var hold: CompletableDeferred<Unit>? = null
        var failure: Exception? = null
        private var video: (VoipVideoState) -> Unit = {}

        override fun setOnDisconnected(listener: (String?) -> Unit) = Unit
        override fun setOnParticipantCountChanged(listener: (Int) -> Unit) = Unit
        override suspend fun connect(details: LiveKitConnectionDetails, key: String) = Unit
        override suspend fun setMicrophoneMuted(muted: Boolean) = Unit
        override suspend fun setSpeakerEnabled(enabled: Boolean) = Unit
        override suspend fun disconnect() = Unit
        override fun setOnVideoChanged(listener: (VoipVideoState) -> Unit) {
            video = listener
        }
        override suspend fun setCameraEnabled(enabled: Boolean) {
            if (enabled) {
                hold?.await()
                failure?.let { throw it }
            }
            camera += enabled
            video(VoipVideoState(cameraEnabled = enabled))
        }
    }
}
