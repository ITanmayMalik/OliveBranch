package com.olive.app.data.messaging

import android.Manifest
import io.livekit.android.room.Room
import io.livekit.android.room.participant.LocalParticipant
import io.livekit.android.room.track.LocalTrackPublication
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.LocalVideoTrackOptions
import io.livekit.android.room.track.Track
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveKitCallVideoPrivacyTest {
    private class Fixture {
        val context = RuntimeEnvironment.getApplication().also { shadowOf(it).grantPermissions(Manifest.permission.CAMERA) }
        val room = mock(Room::class.java)
        val participant = mock(LocalParticipant::class.java)
        val publication = mock(LocalTrackPublication::class.java)
        val track = mock(LocalVideoTrack::class.java)
        val states = mutableListOf<VoipVideoState>()
        val video = LiveKitCallVideo(context, { room }, { ProtectedMedia(participant, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)) }).also { it.listener = { state -> states += state } }

        init {
            `when`(room.localParticipant).thenReturn(participant)
            `when`(room.remoteParticipants).thenReturn(emptyMap())
            `when`(participant.getTrackPublication(Track.Source.CAMERA)).thenReturn(publication)
            `when`(publication.track).thenReturn(track)
            `when`(track.options).thenReturn(LocalVideoTrackOptions())
        }
    }

    @Test
    fun publishedTrackDoesNotTurnOnCameraWithoutAnExplicitRequest() = runBlocking<Unit> {
        val f = Fixture()
        f.video.publish(f.room)
        assertFalse(f.states.last().cameraEnabled)
        assertNull(f.states.last().local)
        verify(f.participant, never()).setCameraEnabled(anyBoolean())
        verify(f.track, never()).stopCapture()
    }

    @Test
    fun disablingStopsCaptureEvenIfTheSdkRefusesOrThrows() = runBlocking<Unit> {
        for (throws in listOf(false, true)) {
            val f = Fixture()
            `when`(f.participant.setCameraEnabled(true)).thenReturn(true)
            if (throws) `when`(f.participant.setCameraEnabled(false)).thenThrow(IllegalStateException("fixture failure"))
            else `when`(f.participant.setCameraEnabled(false)).thenReturn(false)
            f.video.setCameraEnabled(true)
            assertTrue(f.states.last().cameraEnabled)
            assertTrue(runCatching { f.video.setCameraEnabled(false) }.isFailure)
            verify(f.track, atLeastOnce()).stopCapture()
            assertFalse(f.states.last().cameraEnabled)
            assertNull(f.states.last().local)
        }
    }

    @Test
    fun hidingDuringAnAsynchronousStartStopsTheLateCameraAndShowingDoesNotRestartIt() = runBlocking<Unit> {
        val f = Fixture()
        lateinit var pending: Continuation<Boolean>
        `when`(f.participant.setCameraEnabled(true)).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            pending = invocation.rawArguments.last() as Continuation<Boolean>
            COROUTINE_SUSPENDED
        }
        val start = launch(start = CoroutineStart.UNDISPATCHED) { f.video.setCameraEnabled(true) }
        assertTrue(start.isActive)
        f.video.setRemoteVisible(false)
        verify(f.track).stopCapture()
        assertFalse(f.states.last().cameraEnabled)
        pending.resume(true)
        start.join()
        verify(f.track, atLeast(2)).stopCapture()
        assertFalse(f.states.last().cameraEnabled)
        f.video.setRemoteVisible(true)
        assertFalse(f.states.last().cameraEnabled)
        assertNull(f.states.last().local)
        verify(f.participant, times(1)).setCameraEnabled(true)
    }

    @Test
    fun hiddenCallRejectsAnExplicitCameraStart() = runBlocking<Unit> {
        val f = Fixture()
        f.video.setRemoteVisible(false)
        assertTrue(runCatching { f.video.setCameraEnabled(true) }.isFailure)
        verify(f.participant, never()).setCameraEnabled(true)
        f.video.setRemoteVisible(true)
        assertFalse(f.states.last().cameraEnabled)
    }
}
