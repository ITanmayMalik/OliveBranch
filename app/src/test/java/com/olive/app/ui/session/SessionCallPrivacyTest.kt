package com.olive.app.ui.session

import android.os.Looper
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.*
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionCalls
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionCallPrivacyTest {
    @Test
    fun backFromPrivateHomeHangsUpExactlyOnce() {
        SessionRuntimeFixture().use { fixture ->
            val runtime = fixture.runtime
            var hangUps = 0
            runtime.endUserCall = { hangUps++ }
            runtime.state.page = SafePage.Home
            runtime.navigation.back()
            assertEquals(SessionScreen.Cover, runtime.state.screen)
            assertEquals(1, hangUps)
            runtime.navigation.back()
            runtime.navigation.quickExit()
            assertEquals(1, hangUps)
        }
    }

    @Test
    fun idleTimeoutHangsUp() {
        SessionRuntimeFixture(dispatcher = Dispatchers.Main.immediate).use { fixture ->
            val runtime = fixture.runtime
            `when`(fixture.accounts.authenticatedUid()).thenReturn(null)
            var hangUps = 0
            runtime.endUserCall = { hangUps++ }
            runtime.privacy.setIdleTimeoutSeconds(60)
            runtime.privacy.startIdleTimer()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61))
            assertEquals(SessionScreen.Cover, runtime.state.screen)
            assertEquals(1, hangUps)
        }
    }

    @Test
    fun backgroundingAndOtherRolesKeepTheCall() {
        SessionRuntimeFixture().use { fixture ->
            val runtime = fixture.runtime
            var hangUps = 0
            runtime.endUserCall = { hangUps++ }
            runtime.navigation.background()
            assertEquals(SessionScreen.Cover, runtime.state.screen)
            assertEquals(0, hangUps)
        }
        for (role in AccountRole.entries - AccountRole.USER) SessionRuntimeFixture(role).use { fixture ->
            var hangUps = 0
            fixture.runtime.endUserCall = { hangUps++ }
            fixture.runtime.navigation.quickExit()
            assertEquals(0, hangUps)
        }
    }

    @Test
    fun minimizingReallyTurnsTheCameraOff() = withCall { calls, audio ->
        calls.setCameraEnabled(true)
        calls.setCallScreenVisible(false)
        assertEquals(listOf(true, false), audio.camera)
        assertTrue(calls.state.value is VoipSessionState.Active)
    }

    @Test
    fun clearingTheSessionDisconnectsAfterItsScopeIsCancelled() {
        lateinit var session: CallAudio
        withCall { calls, audio ->
            session = audio
            audio.scope.cancel()
            calls.close()
            assertEquals(VoipSessionState.Idle, calls.state.value)
        }
        assertEquals(1, session.disconnects)
    }

    private fun withCall(check: (SessionCalls, CallAudio) -> Unit) = runBlocking<Unit> {
        val manager = mock(VoipManager::class.java)
        val room = VoipCall("call", "Synthetic call", "owner", listOf(
            VoipParticipant("owner", VoipParticipantStatus.ACCEPTED),
            VoipParticipant("friend", VoipParticipantStatus.ACCEPTED),
        ), media = VoipMedia.VIDEO, callKey = "test-call-key")
        `when`(manager.acceptCall("call", "friend")).thenReturn(room)
        `when`(manager.getLiveKitConnectionDetails("call"))
            .thenReturn(LiveKitConnectionDetails("wss://voice.example.test", "fixture-token", "fixture-room"))
        val audio = CallAudio()
        val calls = SessionCalls(
            RuntimeEnvironment.getApplication(), audio.scope, manager, VoipSessionController(manager, audio, TestCallKeys()),
            available = true,
        )
        try {
            calls.setCallScreenVisible(true)
            calls.accept(
                VoipInvitation("call", "owner", "Synthetic caller", VoipParticipantStatus.PENDING),
                "friend",
                AccountRole.USER,
            )
            check(calls, audio)
        } finally {
            calls.close()
            audio.scope.cancel()
        }
    }

    /** Like LiveKit, reports no local camera as soon as the call screen is hidden. */
    private class CallAudio : VoipAudioSession {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val camera = mutableListOf<Boolean>()
        var disconnects = 0
        private var video: (VoipVideoState) -> Unit = {}

        override fun setOnDisconnected(listener: (String?) -> Unit) = Unit
        override fun setOnParticipantCountChanged(listener: (Int) -> Unit) = Unit
        override suspend fun connect(details: LiveKitConnectionDetails, key: String) = Unit
        override suspend fun setMicrophoneMuted(muted: Boolean) = Unit
        override suspend fun setSpeakerEnabled(enabled: Boolean) = Unit
        override suspend fun disconnect() {
            disconnects++
        }
        override fun setOnVideoChanged(listener: (VoipVideoState) -> Unit) {
            video = listener
        }
        override suspend fun setCameraEnabled(enabled: Boolean) {
            camera += enabled
            video(VoipVideoState(cameraEnabled = enabled))
        }
        override fun setRemoteVideoVisible(visible: Boolean) {
            if (!visible) video(VoipVideoState())
        }
    }
}
