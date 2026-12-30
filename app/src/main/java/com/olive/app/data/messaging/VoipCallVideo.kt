// Camera pictures inside a LiveKit call: what the call screen sees, and how LiveKit provides it.
package com.olive.app.data.messaging

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.View
import io.livekit.android.events.RoomEvent
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.RemoteTrackPublication
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import livekit.org.webrtc.RendererCommon

/** One live camera picture. The same camera always compares equal, so a screen can keep its view. */
interface VoipVideoFeed {
    /**
     * Creates a view that draws this camera. Call on the main thread and close it when it is removed.
     *
     * @param context Context of the window that shows the picture.
     * @return The drawing view, or null when the call has already ended.
     */
    fun open(context: Context): VoipVideoView?
}

/** A view drawing one camera. It holds graphics memory until it is closed. */
interface VoipVideoView {
    val view: View

    /** Flips the picture sideways like a mirror, used for your own front camera. */
    fun setMirrored(mirrored: Boolean)

    /** Stops drawing and frees graphics memory. Closing twice is safe. */
    fun close()
}

/** Another person in the call, with their picture while their camera is on. */
data class VoipRemoteParticipant(val userId: String, val video: VoipVideoFeed? = null)

/** Every camera in the call as it is now. */
data class VoipVideoState(
    val cameraEnabled: Boolean = false,
    val frontCamera: Boolean = true,
    val canFlip: Boolean = false,
    val local: VoipVideoFeed? = null,
    val remote: List<VoipRemoteParticipant> = emptyList(),
)

/**
 * Checks whether a room event can change which cameras are visible.
 */
internal fun RoomEvent.changesVideo(): Boolean = this is RoomEvent.TrackSubscribed ||
    this is RoomEvent.TrackUnsubscribed || this is RoomEvent.TrackMuted || this is RoomEvent.TrackUnmuted ||
    this is RoomEvent.TrackPublished || this is RoomEvent.TrackUnpublished || this is RoomEvent.Reconnected ||
    this is RoomEvent.ParticipantConnected || this is RoomEvent.ParticipantDisconnected

/** Controls the cameras of the connected LiveKit room and reports what can be shown. */
internal class LiveKitCallVideo(private val context: Context, private val currentRoom: () -> Room?, private val media: () -> ProtectedMedia?) {
    var listener: (VoipVideoState) -> Unit = {}
    private var remoteVisible = true
    private var cameraWanted = false

    /**
     * Turns this phone's camera on or off and reports the result.
     */
    suspend fun setCameraEnabled(enabled: Boolean) {
        val room = currentRoom()
        if (room == null) {
            check(!enabled) { "No LiveKit room is connected" }
            return
        }
        if (enabled) check(
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        ) { "Camera permission is required to share video" }
        cameraWanted = enabled
        if (!enabled) stopCapture(room)
        var changed = false
        try {
            check(!enabled || remoteVisible) { "The call screen is hidden" }
            check(checkNotNull(media()).setCameraEnabled(enabled)) { "LiveKit could not change the camera" }
            changed = true
        } finally {
            if (!changed) cameraWanted = false
            // Also covers a hide or disconnect while an asynchronous camera start is completing.
            if (!cameraWanted || !remoteVisible || currentRoom() !== room) stopCapture(room)
            if (currentRoom() === room) publish(room)
        }
    }

    /**
     * Changes between the front and back camera, then reports it once the new picture has arrived.
     */
    suspend fun flipCamera() {
        val room = currentRoom() ?: return
        val track = localTrack(room) ?: return
        val before = track.options.position
        track.switchCamera(
            position = if (before == CameraPosition.BACK) CameraPosition.FRONT else CameraPosition.BACK,
        )
        withTimeoutOrNull(FLIP_TIMEOUT_MILLIS) {
            while (track.options.position == before) delay(FLIP_CHECK_MILLIS)
        }
        if (currentRoom() === room) publish(room)
    }

    /**
     * Pauses or resumes other people's video, so nothing is downloaded while no one is looking.
     */
    fun setRemoteVisible(visible: Boolean) {
        remoteVisible = visible
        currentRoom()?.let { room ->
            if (!visible) stopCapture(room)
            publish(room)
        }
    }

    /**
     * Closes the camera at once without waiting for the network.
     */
    fun stopCapture(room: Room) {
        if (currentRoom() === room) cameraWanted = false
        runCatching {
            (room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack)?.stopCapture()
        }
    }

    /**
     * Removes every picture from the call screen.
     */
    fun clear() = listener(VoipVideoState())

    /**
     * Reports which cameras in the room can be shown now.
     */
    fun publish(room: Room) {
        applyRemoteVisibility(room)
        val local = localTrack(room)
        listener(
            VoipVideoState(
                cameraEnabled = local != null,
                frontCamera = local?.options?.position != CameraPosition.BACK,
                canFlip = local != null && hasTwoCameras(),
                local = local?.let { LiveKitVideoFeed(room, it) },
                remote = room.remoteParticipants.map { (identity, participant) ->
                    val publication = participant.getTrackPublication(Track.Source.CAMERA)
                    val track = publication?.takeUnless { it.muted }?.track as? VideoTrack
                    VoipRemoteParticipant(identity.value, track?.let { LiveKitVideoFeed(room, it) })
                },
            )
        )
    }

    /**
     * Finds this phone's camera while it is on.
     */
    private fun localTrack(room: Room): LocalVideoTrack? =
        room.localParticipant.getTrackPublication(Track.Source.CAMERA).takeIf { cameraWanted && remoteVisible }
            ?.takeUnless { it.muted }?.track as? LocalVideoTrack

    /**
     * Applies the current screen visibility to each camera received from other people.
     */
    private fun applyRemoteVisibility(room: Room) {
        room.remoteParticipants.values.forEach { participant ->
            (participant.getTrackPublication(Track.Source.CAMERA) as? RemoteTrackPublication)?.setEnabled(remoteVisible)
        }
    }

    /**
     * Checks whether this phone has a front and a back camera to switch between.
     */
    private fun hasTwoCameras(): Boolean = with(context.packageManager) {
        hasSystemFeature(PackageManager.FEATURE_CAMERA) && hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)
    }

    private companion object {
        const val FLIP_TIMEOUT_MILLIS = 3_000L
        const val FLIP_CHECK_MILLIS = 100L
    }
}

/** Draws one LiveKit camera track. */
private data class LiveKitVideoFeed(private val room: Room, private val track: VideoTrack) : VoipVideoFeed {
    override fun open(context: Context): VoipVideoView? {
        // A closed room's graphics context is about to be freed, so nothing new may use it.
        if (room.state == Room.State.DISCONNECTED) return null
        val renderer = TextureViewRenderer(context)
        room.initVideoRenderer(renderer)
        renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        track.addRenderer(renderer)
        return LiveKitVideoView(renderer, track)
    }
}

/** Connects a renderer to its track and separates them again in the safe order. */
private class LiveKitVideoView(
    private val renderer: TextureViewRenderer,
    private val track: VideoTrack,
) : VoipVideoView {
    private var closed = false
    override val view: View get() = renderer

    override fun setMirrored(mirrored: Boolean) {
        if (!closed) renderer.setMirror(mirrored)
    }

    override fun close() {
        if (closed) return
        closed = true
        // Frames must stop before the renderer frees its graphics memory. The track may already be gone.
        runCatching { track.removeRenderer(renderer) }
        renderer.release()
    }
}
