package com.olive.app.data.messaging

import com.google.firebase.firestore.DocumentSnapshot
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.security.EncryptionUtils
import com.olive.app.ui.users.shared.navigation.SessionCalls
import com.olive.app.ui.users.shared.navigation.callFailureText
import io.livekit.android.e2ee.E2EEState
import io.livekit.android.events.RoomEvent
import io.livekit.android.room.Room
import io.livekit.android.room.participant.AudioTrackPublishDefaults
import io.livekit.android.room.participant.AudioTrackPublishOptions
import io.livekit.android.room.participant.LocalParticipant
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.participant.RemoteParticipant
import io.livekit.android.room.participant.VideoTrackPublishDefaults
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.LocalAudioTrackOptions
import io.livekit.android.room.track.LocalTrackPublication
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.TrackException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.EmptyCoroutineContext

@RunWith(RobolectricTestRunner::class)
class CallEncryptionTest {
    private val manager = mock(VoipManager::class.java)
    private val call = VoipCall("call", "Call", "owner", listOf(
        VoipParticipant("owner", VoipParticipantStatus.ACCEPTED),
        VoipParticipant("friend", VoipParticipantStatus.ACCEPTED),
    ), conversationId = "chat", callKey = "test-call-key")

    @Test
    fun aCopyOpensOnlyForItsOwnPhoneCallAndKeyNumberAndNeedsTheChatKey() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val phone = mock(DocumentSnapshot::class.java)
        `when`(phone.getString("uid")).thenReturn("friend")
        `when`(phone.getString("deviceId")).thenReturn("phone")
        `when`(phone.getString("publicKey")).thenReturn(Base64.getEncoder().encodeToString(pair.public.encoded))
        val chatKey = EncryptionUtils.generateSymmetricKey()
        val secret = EncryptionUtils.generateSymmetricKey()
        val unwrap = { wrapped: String ->
            val cipher = Cipher.getInstance("RSA/ECB/OAEPPadding")
            cipher.init(Cipher.DECRYPT_MODE, pair.private, OAEPParameterSpec("SHA-256", "MGF1",
                java.security.spec.MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT))
            SecretKeySpec(cipher.doFinal(Base64.getDecoder().decode(wrapped)), "AES") as SecretKey
        }
        val (device, sealed) = checkNotNull(sealCallKey(phone, "key", 2, secret, chatKey))
        fun row(epoch: Long, owner: String = device) = mock(DocumentSnapshot::class.java).also {
            `when`(it.getLong("epoch")).thenReturn(epoch)
            `when`(it.get("keys")).thenReturn(mapOf(owner to sealed))
        }

        assertEquals("friend--phone", device)
        val opened = checkNotNull(openCallKey(row(2), "key", device, chatKey, unwrap))
        assertEquals(2, opened.epoch)
        assertEquals(Base64.getEncoder().encodeToString(secret.encoded), opened.secret)
        assertFalse(opened.toString().contains(opened.secret))
        assertNull(openCallKey(row(3), "key", device, chatKey, unwrap))
        assertNull(openCallKey(row(2), "other", device, chatKey, unwrap))
        assertNull(openCallKey(row(2, "eve--phone"), "key", "eve--phone", chatKey, unwrap))
        assertNull(openCallKey(row(2), "key", "removed--phone", chatKey, unwrap))
        assertNull(openCallKey(row(2), "key", device, EncryptionUtils.generateSymmetricKey(), unwrap))
        `when`(phone.getString("publicKey")).thenReturn("not a key")
        assertNull(sealCallKey(phone, "key", 2, secret, chatKey))
    }

    @Test
    fun nobodyIsCalledWhenTheKeyCannotBeShared() = runBlocking<Unit> {
        val keys = TestCallKeys().apply { failure = VoipEncryptionException("no key") }
        val audio = FakeAudio()
        val controller = VoipSessionController(manager, audio, keys)
        assertTrue(runCatching { controller.startAndJoin("Call", "owner", listOf("friend"), conversationId = "chat") }
            .exceptionOrNull() is VoipEncryptionException)
        verifyNoInteractions(manager)
        assertEquals(VoipSessionState.Idle, controller.state.value)
    }

    @Test
    fun aCallStartedWithoutEncryptionIsNeverJoinedAndTheOthersAreTold() = runBlocking<Unit> {
        `when`(manager.acceptCall("call", "friend")).thenReturn(call.copy(callKey = ""))
        val audio = FakeAudio()
        val controller = VoipSessionController(manager, audio, TestCallKeys())
        assertTrue(runCatching { controller.acceptAndJoin("call", "friend") }.exceptionOrNull() is VoipEncryptionException)
        assertTrue(audio.keys.isEmpty())
        verify(manager, never()).getLiveKitConnectionDetails("call")
        verify(manager, timeout(2_000)).leaveCall("call")
    }

    @Test
    fun aKeyThatNeverArrivesStopsTheCall() = runTest {
        var failure: Throwable? = null
        runCatching { CallKeyring(TestCallKeys(first = null), call) {}.open() }.onFailure { failure = it }
        assertTrue(failure is VoipEncryptionException)
    }

    @Test
    fun aNewKeyIsUsedAsSoonAsItArrivesButNeverAfterTheCall() = runBlocking<Unit> {
        `when`(manager.getLiveKitConnectionDetails("call")).thenReturn(DETAILS)
        val keys = TestCallKeys()
        val audio = FakeAudio()
        // This key arrives while the room is still connecting.
        audio.whileConnecting = { keys.shared.value = VoipCallKey(1, "secret-1") }
        val controller = VoipSessionController(manager, audio, keys)
        controller.joinCall(call)
        assertEquals("secret-0", audio.keys.first())
        assertEquals("secret-1", audio.keys.last())

        audio.left("friend", setOf("owner", "third"))
        assertTrue(keys.replaced.isEmpty() || keys.replaced == listOf(1))
        keys.shared.value = VoipCallKey(2, "secret-2")
        assertEquals("secret-2", audio.keys.last())
        controller.dismiss()
        keys.shared.value = VoipCallKey(3, "secret-3")
        assertEquals("secret-2", audio.keys.last())
    }

    @Test
    fun theFirstInLineChangesTheKeyAfterSomeoneLeaves() = runBlocking<Unit> {
        val used = mutableListOf<String>()
        val keys = TestCallKeys()
        val ring = CallKeyring(keys, call) { used += it }
        ring.open()
        ring.replaceAfterLeaving("a", emptySet())
        assertTrue(keys.replaced.isEmpty())
        ring.replaceAfterLeaving("a", setOf("b", "c"))
        assertEquals(listOf(0), keys.replaced)
        assertEquals(listOf("secret-1"), used)
        // The second in line waits, then sees that it is already done.
        ring.replaceAfterLeaving("b", setOf("a", "c"))
        assertEquals(listOf(0), keys.replaced)
        // A failed change leaves the present key in use.
        keys.failure = IllegalStateException("offline")
        ring.replaceAfterLeaving("a", setOf("b"))
        assertEquals(listOf("secret-1"), used)
        ring.close()
    }

    /** A LiveKit participant whose microphone publication can be taken away and brought back like in a reconnect. */
    private class Microphone(scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)) {
        val room: Room = mock(Room::class.java)
        val local: LocalParticipant = mock(LocalParticipant::class.java)
        val track = track()
        val newTrack = track()
        var publishes = true
        val published = mutableListOf<LocalAudioTrack>()
        var lost = 0
        val media = ProtectedMedia(local, scope, onMicrophoneLost = { lost++ })

        init {
            `when`(local.getOrCreateDefaultAudioTrack()).thenReturn(track)
            doReturn(newTrack).`when`(local).createAudioTrack(anyString(), any() ?: LocalAudioTrackOptions())
            `when`(local.audioTrackCaptureDefaults).thenReturn(LocalAudioTrackOptions())
            `when`(local.audioTrackPublishDefaults).thenReturn(AudioTrackPublishDefaults())
            doAnswer { invocation ->
                val sent = invocation.arguments[0] as LocalAudioTrack
                assertFalse("The track was open before its encryption was attached", sent.enabled)
                assertFalse((invocation.arguments[1] as AudioTrackPublishOptions).red)
                published += sent
                if (publishes) list(sent)
                publishes
            }.`when`(local).let { runBlocking<Unit> { it.publishAudioTrack(any() ?: track, any() ?: AudioTrackPublishOptions(), any()) } }
            doAnswer { invocation ->
                local.getTrackPublication(Track.Source.MICROPHONE)?.track?.enabled = invocation.arguments[0] as Boolean
                true
            }.`when`(local).let { runBlocking<Unit> { it.setMicrophoneEnabled(anyBoolean()) } }
        }

        fun list(sent: LocalAudioTrack?): LocalTrackPublication? {
            val row = sent?.let { mock(LocalTrackPublication::class.java) }
            if (row != null) `when`(row.track).thenReturn(sent)
            `when`(local.getTrackPublication(Track.Source.MICROPHONE)).thenReturn(row)
            return row
        }

        fun set(on: Boolean) = runBlocking { media.setMicrophoneEnabled(on) }

        /** Loses the connection completely, so LiveKit forgets what was published. */
        fun lose() {
            list(null)
            media.onEvent(RoomEvent.Reconnecting(room))
        }

        /** LiveKit announces the connection before it publishes the tracks again. */
        fun reconnect() = media.onEvent(RoomEvent.Reconnected(room))

        fun republish(): LocalTrackPublication {
            val row = checkNotNull(list(track))
            media.onEvent(RoomEvent.TrackPublished(room, row, local))
            return row
        }

        private fun track(): LocalAudioTrack = mock(LocalAudioTrack::class.java).also { track ->
            var on = true
            doAnswer { on }.`when`(track).enabled
            doAnswer { on = it.arguments[0] as Boolean; null }.`when`(track).enabled = anyBoolean()
            doAnswer { on = true; null }.`when`(track).start()
            doAnswer { on = false; null }.`when`(track).stop()
        }
    }

    @Test
    fun theMicrophoneIsSilentUntilItsEncryptionIsAttachedAndWhileReconnecting() {
        val mic = Microphone()
        assertTrue(mic.set(true))
        assertTrue(mic.track.enabled)
        mic.lose()
        assertFalse(mic.track.enabled)
        mic.reconnect()
        assertFalse(mic.track.enabled)
        mic.republish()
        assertTrue(mic.track.enabled)
        // A short interruption keeps the publication and its encryption.
        mic.media.onEvent(RoomEvent.Reconnecting(mic.room))
        assertFalse(mic.track.enabled)
        mic.reconnect()
        assertTrue(mic.track.enabled)
    }

    @Test
    fun mutingAndUnmutingDuringAReconnectNeverPublishesOrOpensTheTrackEarly() {
        for (afterReconnected in listOf(false, true)) {
            val mic = Microphone()
            mic.set(true)
            mic.lose()
            if (afterReconnected) mic.reconnect()
            assertTrue(mic.set(false))
            assertTrue(mic.set(true))
            assertFalse(mic.track.enabled)
            assertEquals(listOf(mic.track), mic.published)
            mic.reconnect()
            assertFalse(mic.track.enabled)
            mic.republish()
            assertTrue(mic.track.enabled)
        }
    }

    @Test
    fun someoneWhoMutedDuringAReconnectStaysMutedAndTheOthersAreTold() {
        val mic = Microphone()
        mic.set(true)
        mic.lose()
        assertTrue(mic.set(false))
        mic.reconnect()
        val row = mic.republish()
        assertFalse(mic.track.enabled)
        verify(row).muted = true
        assertTrue(mic.set(true))
        assertTrue(mic.track.enabled)
    }

    @Test
    fun someoneAlreadyMutedCannotUnmuteWhileReconnectingAndGetsANewTrackAfterwards() {
        val mic = Microphone()
        mic.set(true)
        mic.set(false)
        mic.lose()
        assertFalse(mic.set(true))
        assertFalse(mic.track.enabled)
        mic.reconnect()
        assertFalse(mic.track.enabled)
        assertTrue(mic.set(true))
        assertEquals(listOf(mic.track, mic.newTrack), mic.published)
        assertTrue(mic.newTrack.enabled)
        assertFalse(mic.track.enabled)
    }

    @Test
    fun mutingJustAsAReconnectStartsDoesNotSilenceTheRestOfTheCall() {
        val mic = Microphone()
        mic.set(true)
        // LiveKit has announced the lost connection but still lists the track.
        mic.media.onEvent(RoomEvent.Reconnecting(mic.room))
        assertTrue(mic.set(false))
        runBlocking<Unit> { verify(mic.local, never()).setMicrophoneEnabled(false) }
        mic.list(null)
        mic.media.onEvent(RoomEvent.Connected(mic.room))
        val row = mic.republish()
        verify(row).muted = true
        assertTrue(mic.set(true))
        assertTrue(mic.track.enabled)
    }

    @Test
    fun aMicrophoneThatDoesNotComeBackIsReportedAndCanBeTurnedOnAgain() = runTest(UnconfinedTestDispatcher()) {
        for (reported in listOf(true, false)) {
            val mic = Microphone(backgroundScope)
            suspend fun set(on: Boolean) = mic.media.setMicrophoneEnabled(on)
            set(true)
            mic.lose()
            mic.reconnect()
            // LiveKit does not always say that publishing failed.
            if (reported) {
                mic.media.onEvent(RoomEvent.TrackPublicationFailed(mic.room, mic.track, mic.local, TrackException.PublishException("failed")))
            }
            advanceTimeBy(20_000)
            runCurrent()
            assertEquals(1, mic.lost)
            assertFalse(mic.track.enabled)
            assertTrue(set(true))
            assertTrue(mic.newTrack.enabled)
            // Nothing is reported while the microphone is off or back in time.
            mic.media.onEvent(RoomEvent.Reconnecting(mic.room))
            mic.reconnect()
            advanceTimeBy(20_000)
            assertEquals(1, mic.lost)
        }
    }

    @Test
    fun nothingIsCheckedOrReportedAfterTheCall() = runTest(UnconfinedTestDispatcher()) {
        val mic = Microphone(backgroundScope)
        mic.media.setMicrophoneEnabled(true)
        mic.lose()
        mic.reconnect()
        mic.media.end()
        clearInvocations(mic.track)
        advanceTimeBy(20_000)
        assertEquals(0, mic.lost)
        verifyNoInteractions(mic.track)
    }

    @Test
    fun aFailedUnmuteNeverOpensTheMicrophoneLater() {
        val mic = Microphone()
        mic.publishes = false
        assertFalse(mic.set(true))
        assertFalse(mic.track.enabled)
        mic.reconnect()
        mic.republish()
        assertFalse(mic.track.enabled)
    }

    @Test
    fun theCameraStartsOnlyAfterItsEncryptionIsAttached() = runBlocking<Unit> {
        for (published in listOf(true, false)) {
            val local = mock(LocalParticipant::class.java)
            val track = mock(LocalVideoTrack::class.java)
            `when`(local.getOrCreateDefaultVideoTrack()).thenReturn(track)
            `when`(local.videoTrackPublishDefaults).thenReturn(VideoTrackPublishDefaults())
            doAnswer {
                verify(track).enabled = false
                verify(track, never()).startCapture()
                published
            }.`when`(local).publishVideoTrack(eq(track) ?: track, any() ?: VIDEO_OPTIONS, any())
            assertEquals(published, ProtectedMedia(local, CoroutineScope(Dispatchers.Unconfined)).setCameraEnabled(true))
            verify(track, times(if (published) 1 else 0)).startCapture()
            verify(track, times(if (published) 0 else 1)).stop()
        }
    }

    @Test
    fun aSlowKeyChangeIsForgivenButALastingFailureStopsTheCall() = runTest(UnconfinedTestDispatcher()) {
        val room = mock(Room::class.java)
        val publication = mock(LocalTrackPublication::class.java)
        val track = mock(LocalAudioTrack::class.java)
        `when`(publication.sid).thenReturn("track")
        val own = mock(LocalParticipant::class.java)
        val other = mock(RemoteParticipant::class.java)
        fun state(state: E2EEState, who: Participant) = RoomEvent.TrackE2EEStateEvent(room, track, publication, who, state)
        var lost = 0
        var retries = 0
        val watch = EncryptionWatch(backgroundScope, { retries++ }, EmptyCoroutineContext) { lost++ }

        watch.onEvent(state(E2EEState.DECRYPTION_FAILED, other))
        advanceTimeBy(20_000)
        runCurrent()
        // The present key is tried again, because LiveKit has stopped trying by itself.
        assertEquals(4, retries)
        watch.onEvent(state(E2EEState.OK, other))
        advanceTimeBy(60_000)
        assertEquals(0, lost)
        assertEquals(4, retries)

        for ((who, seconds) in listOf(own to EncryptionWatch.OWN_SECONDS, other to EncryptionWatch.OTHERS_SECONDS)) {
            lost = 0
            watch.onEvent(state(E2EEState.INTERNAL_ERROR, who))
            advanceTimeBy(seconds * 1_000L - 1)
            assertEquals(0, lost)
            advanceTimeBy(2)
            runCurrent()
            assertEquals(1, lost)
        }
        lost = 0
        for (end in listOf(RoomEvent.Reconnecting(room), RoomEvent.TrackMuted(room, publication, other))) {
            watch.onEvent(state(E2EEState.MISSING_KEY, other))
            watch.onEvent(end)
            advanceTimeBy(60_000)
            assertEquals(0, lost)
        }
        // Muting only pauses the wait. LiveKit does not report the same problem twice.
        watch.onEvent(RoomEvent.TrackUnmuted(room, publication, other))
        advanceTimeBy(EncryptionWatch.OTHERS_SECONDS * 1_000L + 1)
        runCurrent()
        assertEquals(1, lost)
    }

    @Test
    fun hangingUpWhileTheKeyIsSharedCallsNobody() = runBlocking<Unit> {
        val keys = TestCallKeys().apply { hold = CompletableDeferred() }
        val controller = VoipSessionController(manager, FakeAudio(), keys)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val calls = SessionCalls(RuntimeEnvironment.getApplication(), scope, manager, controller, available = true)
        try {
            val chat = ChatConversation("chat", "chat", listOf("owner", "friend"), mapOf("owner" to "O", "friend" to "F"), type = "GROUP")
            calls.start(chat, "owner", AccountRole.USER)
            assertTrue(controller.sharingKey)
            withTimeout(5_000) { calls.finish("owner").join() }
            assertFalse(controller.sharingKey)
            assertEquals(VoipSessionState.Idle, calls.state.value)
            assertNull(calls.message)
            verifyNoInteractions(manager)
        } finally {
            calls.close()
            scope.cancel()
        }
    }

    @Test
    fun aKeyThatCannotBeSharedInTimeGivesUp() = runTest {
        val keys = TestCallKeys().apply { hold = CompletableDeferred() }
        val controller = VoipSessionController(manager, FakeAudio(), keys)
        var failure: Throwable? = null
        runCatching { controller.startAndJoin("Call", "owner", listOf("friend"), conversationId = "chat") }
            .onFailure { failure = it }
        assertTrue(failure is VoipEncryptionException)
        verifyNoInteractions(manager)
    }

    @Test
    fun losingEncryptionEndsTheCallWithAClearMessage() = runBlocking<Unit> {
        `when`(manager.getLiveKitConnectionDetails("call")).thenReturn(DETAILS)
        val app = RuntimeEnvironment.getApplication()
        val audio = FakeAudio()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val calls = SessionCalls(app, scope, manager, VoipSessionController(manager, audio, TestCallKeys()), available = true)
        try {
            calls.joinActive(call, "owner", AccountRole.USER)
            assertTrue(calls.state.value is VoipSessionState.Active)
            audio.microphoneLost()
            assertTrue((calls.state.value as VoipSessionState.Active).microphoneMuted)
            assertEquals(app.getString(R.string.call_microphone_lost), calls.message)
            audio.lost()
            assertEquals(1, audio.disconnects)
            assertEquals(VoipSessionState.Idle, calls.state.value)
            assertEquals(app.getString(R.string.call_not_protected), calls.message)
            verify(manager, timeout(2_000)).leaveCall("call")
            // The same report after the call is over says nothing.
            calls.clearMessage()
            audio.lost()
            assertNull(calls.message)
        } finally {
            calls.close()
            scope.cancel()
        }
    }

    @Test
    fun theCallerIsToldWhenTheOtherAppIsTooOld() = runBlocking<Unit> {
        `when`(manager.getLiveKitConnectionDetails("call")).thenReturn(DETAILS)
        `when`(manager.listCalls()).thenReturn(listOf(call.copy(status = VoipCallStatus.ENDED, endReason = "app_outdated")))
        val app = RuntimeEnvironment.getApplication()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val calls = SessionCalls(app, scope, manager, VoipSessionController(manager, FakeAudio(), TestCallKeys()), available = true)
        try {
            calls.joinActive(call, "owner", AccountRole.USER)
            calls.observeInvitations("owner", AccountRole.USER)
            assertEquals(VoipSessionState.Idle, calls.state.value)
            assertEquals(app.getString(R.string.call_other_app_outdated), calls.message)
            assertEquals(
                app.getString(R.string.call_update_app),
                app.callFailureText(VoipApiException(426, "app_update_required", "")),
            )
            assertEquals(
                app.getString(R.string.call_not_protected),
                app.callFailureText(VoipApiException(409, "call_not_encrypted", "")),
            )
        } finally {
            calls.close()
            scope.cancel()
        }
    }

    private class FakeAudio : VoipAudioSession {
        val keys = mutableListOf<String>()
        var disconnects = 0
        var whileConnecting: () -> Unit = {}
        var lost: () -> Unit = {}
        var microphoneLost: () -> Unit = {}
        var left: (String, Set<String>) -> Unit = { _, _ -> }

        override fun setOnDisconnected(listener: (String?) -> Unit) = Unit
        override fun setOnParticipantCountChanged(listener: (Int) -> Unit) = Unit
        override fun setOnEncryptionLost(listener: () -> Unit) { lost = listener }
        override fun setOnParticipantLeft(listener: (String, Set<String>) -> Unit) { left = listener }
        override fun setOnMicrophoneLost(listener: () -> Unit) { microphoneLost = listener }
        override fun setCallKey(key: String) { keys += key }
        override suspend fun connect(details: LiveKitConnectionDetails, key: String) {
            keys += key
            whileConnecting()
        }
        override suspend fun setMicrophoneMuted(muted: Boolean) = Unit
        override suspend fun setSpeakerEnabled(enabled: Boolean) = Unit
        override suspend fun disconnect() { disconnects++ }
    }

    private companion object {
        val DETAILS = LiveKitConnectionDetails("wss://voice.example.test", "fixture-token", "fixture-room")
        val VIDEO_OPTIONS = io.livekit.android.room.participant.VideoTrackPublishOptions()
    }
}
