package com.olive.app.data.messaging

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI

/** Connection details required by LiveKit Cloud to join a voice call room. */
data class LiveKitConnectionDetails(
    val serverUrl: String,
    val token: String,
    val roomName: String
) {
    init {
        val uri = runCatching { URI(serverUrl) }.getOrNull()
        require(
            uri != null &&
                uri.scheme.equals("wss", ignoreCase = true) &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null
        ) { "LiveKit server URL must be a secure WebSocket URL" }
        require(token.isNotBlank()) { "LiveKit token must not be blank" }
        require(roomName.isNotBlank()) { "LiveKit room name must not be blank" }
    }
}

/** Audio session interface for connecting to LiveKit. */
interface VoipAudioSession {
    /**
     * Sets on disconnected.
     *
     * @param listener Callback invoked with the disconnect message, if any.
     */
    fun setOnDisconnected(listener: (String?) -> Unit)
    /**
     * Sets on participant count changed.
     *
     * @param listener Callback invoked with the current number of participants.
     */
    fun setOnParticipantCountChanged(listener: (Int) -> Unit)
    /**
     * Connects the VoIP audio session. Nothing is sent or played without encryption.
     *
     * @param key Secret that protects the call.
     */
    suspend fun connect(details: LiveKitConnectionDetails, key: String)
    /**
     * Changes the secret that protects the connected call.
     */
    fun setCallKey(key: String) {}
    /**
     * Sets on encryption lost.
     *
     * @param listener Callback invoked when the call can no longer be protected and must stop.
     */
    fun setOnEncryptionLost(listener: () -> Unit) {}
    /**
     * Sets on microphone lost.
     *
     * @param listener Callback invoked when the microphone was on and could not be brought back after a lost connection.
     */
    fun setOnMicrophoneLost(listener: () -> Unit) {}
    /**
     * Sets on participant left.
     *
     * @param listener Callback invoked with this phone's account and everyone else who is still in the call.
     */
    fun setOnParticipantLeft(listener: (self: String, remaining: Set<String>) -> Unit) {}
    /**
     * Sets microphone muted.
     */
    suspend fun setMicrophoneMuted(muted: Boolean)
    /**
     * Sets speaker enabled.
     *
     * @param enabled True to route call audio through the loudspeaker.
     */
    suspend fun setSpeakerEnabled(enabled: Boolean)
    /**
     * Disconnects the VoIP audio session.
     */
    suspend fun disconnect()
    /**
     * Reports whether sound can already go to a headset, so video should not switch to the loudspeaker.
     */
    fun hasHeadset(): Boolean = false
    /**
     * Sets on video changed.
     *
     * @param listener Callback invoked when any camera in the call changes.
     */
    fun setOnVideoChanged(listener: (VoipVideoState) -> Unit) {}
    /**
     * Turns this phone's camera on or off for the call.
     */
    suspend fun setCameraEnabled(enabled: Boolean) {}
    /**
     * Changes between the front and back camera while the camera is on.
     */
    suspend fun flipCamera() {}
    /**
     * Stops or resumes receiving other people's video while the call screen is hidden or shown.
     */
    fun setRemoteVideoVisible(visible: Boolean) {}
}

/** LiveKit-backed implementation of [VoipAudioSession]. */
class LiveKitAudioSession internal constructor(
    context: Context,
    private val roomFactory: (Context) -> EncryptedRoom,
) : VoipAudioSession {
    constructor(context: Context) : this(context, ::createEncryptedRoom)

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mutex = Mutex()
    private val eventScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile
    private var room: Room? = null
    @Volatile
    private var changeKey: ((String) -> Boolean)? = null
    private var currentKey = ""
    private val keyLock = Any()
    private var media: ProtectedMedia? = null
    private val video = LiveKitCallVideo(appContext, { room }, { media })
    private var roomEventJob: Job? = null
    private var protectionJob: Job? = null
    private var onEncryptionLost: () -> Unit = {}
    private var onMicrophoneLost: () -> Unit = {}
    private var onParticipantLeft: (String, Set<String>) -> Unit = { _, _ -> }
    private var localDisconnect = false
    private var onDisconnected: (String?) -> Unit = {}
    private var onParticipantCountChanged: (Int) -> Unit = {}
    private var previousAudioMode = AudioManager.MODE_NORMAL
    private var previousSpeakerEnabled = false
    private var audioFocusRequest: AudioFocusRequest? = null

    /**
     * Sets on disconnected.
     *
     * @param listener Callback invoked with the disconnect message, if any.
     */
    override fun setOnDisconnected(listener: (String?) -> Unit) {
        onDisconnected = listener
    }

    /**
     * Sets on participant count changed.
     *
     * @param listener Callback invoked with the current number of participants.
     */
    override fun setOnParticipantCountChanged(listener: (Int) -> Unit) {
        onParticipantCountChanged = listener
    }

    override fun setOnEncryptionLost(listener: () -> Unit) {
        onEncryptionLost = listener
    }

    override fun setOnMicrophoneLost(listener: () -> Unit) {
        onMicrophoneLost = listener
    }

    override fun setOnParticipantLeft(listener: (self: String, remaining: Set<String>) -> Unit) {
        onParticipantLeft = listener
    }

    override fun setCallKey(key: String) = synchronized(keyLock) {
        currentKey = key
        changeKey?.invoke(key)
        Unit
    }

    /**
     * Applies the present key again, which makes LiveKit try once more to open sound it had given up on.
     */
    private fun retryKey() = synchronized(keyLock) {
        changeKey?.invoke(currentKey)
        Unit
    }

    /**
     * Connects the live kit audio session.
     */
    override suspend fun connect(details: LiveKitConnectionDetails, key: String) = mutex.withLock {
        check(room == null) { "A LiveKit room is already connected" }
        check(
            appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        ) { "Microphone permission is required to join a voice call" }

        prepareCallAudio()
        val encrypted = try {
            roomFactory(appContext)
        } catch (failure: Exception) {
            restoreAudioRoute()
            throw failure
        }
        val newRoom = encrypted.room
        try {
            if (!encrypted.setKey(key)) throw VoipEncryptionException("The call key was not accepted")
            synchronized(keyLock) {
                currentKey = key
                changeKey = encrypted.setKey
            }
            val newMedia = ProtectedMedia(
                newRoom.localParticipant, eventScope,
                onMicrophoneLost = { if (room === newRoom) onMicrophoneLost() },
                onCameraLost = {
                    video.stopCapture(newRoom)
                    if (room === newRoom) video.publish(newRoom)
                },
            )
            media = newMedia
            protectionJob = protect(newRoom, newMedia)
            newRoom.connect(details.serverUrl, details.token)
            if (newRoom.e2eeManager == null) throw VoipEncryptionException("The room is not encrypted")
            // Someone who left while this was connecting must never have their microphone turned on.
            currentCoroutineContext().ensureActive()
            check(newMedia.setMicrophoneEnabled(true)) {
                "LiveKit could not publish microphone audio"
            }
            // Calls begin privately through the phone earpiece. The user can turn the speaker on.
            applySpeakerRoute(enabled = false)
            room = newRoom
            onParticipantCountChanged(newRoom.remoteParticipants.size)
            video.publish(newRoom)
            roomEventJob = eventScope.launch {
                newRoom.events.collect { event ->
                    if ((event is RoomEvent.ParticipantConnected ||
                            event is RoomEvent.ParticipantDisconnected) && room === newRoom) {
                        onParticipantCountChanged(newRoom.remoteParticipants.size)
                    }
                    if (event is RoomEvent.ParticipantDisconnected && room === newRoom &&
                        newRoom.state == Room.State.CONNECTED
                    ) newRoom.localParticipant.identity?.value?.let { self ->
                        onParticipantLeft(self, newRoom.remoteParticipants.keys.map { it.value }.toSet())
                    }
                    if (event.changesVideo() && room === newRoom) video.publish(newRoom)
                    if (event is RoomEvent.Disconnected && room === newRoom) {
                        room = null
                        endProtection()
                        video.clear()
                        roomEventJob?.cancel()
                        roomEventJob = null
                        onParticipantCountChanged(0)
                        restoreAudioRoute()
                        if (!localDisconnect) {
                            releaseLater(newRoom)
                            onDisconnected(event.error?.message)
                        }
                    }
                }
            }
        } catch (error: Exception) {
            endProtection()
            try {
                newRoom.disconnect()
            } catch (disconnectError: Exception) {
                error.addSuppressed(disconnectError)
            }
            restoreAudioRoute()
            releaseLater(newRoom)
            throw error
        }
    }

    /**
     * Watches the room's encryption from before it connects, so the first problem is not missed.
     */
    private fun protect(newRoom: Room, newMedia: ProtectedMedia): Job = eventScope.launch {
        val watch = EncryptionWatch(this, ::retryKey, onLost = { onEncryptionLost() })
        newRoom.events.collect { event ->
            newMedia.onEvent(event)
            watch.onEvent(event)
        }
    }

    /**
     * Forgets the key and the tracks of a call that is over.
     */
    private fun endProtection() {
        protectionJob?.cancel()
        protectionJob = null
        synchronized(keyLock) {
            changeKey = null
            currentKey = ""
        }
        media?.end()
        media = null
    }

    /**
     * Frees the closed room's video and audio engine once the call screen has let go of its pictures.
     *
     * @param closedRoom Room that has already disconnected and is not used again.
     */
    private fun releaseLater(closedRoom: Room) {
        eventScope.launch {
            delay(ROOM_RELEASE_DELAY_MILLIS)
            runCatching { closedRoom.release() }
        }
    }

    override fun setOnVideoChanged(listener: (VoipVideoState) -> Unit) {
        video.listener = listener
    }

    override suspend fun setCameraEnabled(enabled: Boolean) = video.setCameraEnabled(enabled)

    override suspend fun flipCamera() = video.flipCamera()

    override fun setRemoteVideoVisible(visible: Boolean) = video.setRemoteVisible(visible)

    override fun hasHeadset(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.availableCommunicationDevices.any { it.isHeadset() }
        } else {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.isHeadset() }
        }

    /**
     * Checks whether a sound device is worn, so only the person on the call hears it.
     */
    private fun AudioDeviceInfo.isHeadset(): Boolean = type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_USB_HEADSET ||
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_HEARING_AID ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET)

    /**
     * Sets microphone muted.
     */
    override suspend fun setMicrophoneMuted(muted: Boolean) = mutex.withLock {
        val connected = media.takeIf { room != null } ?: error("No LiveKit room is connected")
        check(connected.setMicrophoneEnabled(!muted)) {
            "LiveKit could not update microphone state"
        }
    }

    /**
     * Sets speaker enabled.
     *
     * @param enabled True to route call audio through the loudspeaker.
     */
    override suspend fun setSpeakerEnabled(enabled: Boolean) = mutex.withLock {
        check(room != null) { "No LiveKit room is connected" }
        applySpeakerRoute(enabled)
    }

    /**
     * Moves call audio between the private earpiece and the loudspeaker.
     *
     * @param enabled True to use the loudspeaker, or false for the earpiece.
     */
    private fun applySpeakerRoute(enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = audioManager.availableCommunicationDevices
            // A worn headset stays in use when the loudspeaker is off, before trying the earpiece.
            if (!enabled && devices.firstOrNull { it.isHeadset() }?.let(audioManager::setCommunicationDevice) == true) {
                return
            }
            val type = if (enabled) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            } else {
                AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            }
            val device = devices.firstOrNull { it.type == type }
            if (device != null) {
                check(audioManager.setCommunicationDevice(device)) {
                    "Could not change the call audio route"
                }
            } else if (!enabled) {
                // Devices without an earpiece let Android choose a private headset route if present.
                audioManager.clearCommunicationDevice()
            } else {
                error("Speaker is unavailable")
            }
        } else {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = enabled
        }
    }

    /**
     * Disconnects the live kit audio session.
     */
    override suspend fun disconnect() = mutex.withLock {
        val connectedRoom = room ?: return@withLock
        try {
            localDisconnect = true
            // The camera goes dark first, before any slower network goodbye.
            video.stopCapture(connectedRoom)
            video.clear()
            connectedRoom.disconnect()
            room = null
            releaseLater(connectedRoom)
        } finally {
            endProtection()
            roomEventJob?.cancel()
            roomEventJob = null
            localDisconnect = false
            onParticipantCountChanged(0)
            restoreAudioRoute()
        }
    }

    /**
     * Prepares call audio.
     */
    private fun prepareCallAudio() {
        previousAudioMode = audioManager.mode
        @Suppress("DEPRECATION")
        previousSpeakerEnabled = audioManager.isSpeakerphoneOn
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .build()
            .also(audioManager::requestAudioFocus)
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
    }

    /**
     * Restores audio route.
     */
    private fun restoreAudioRoute() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audioManager.clearCommunicationDevice()
        @Suppress("DEPRECATION")
        runCatching { audioManager.isSpeakerphoneOn = previousSpeakerEnabled }
        runCatching { audioManager.mode = previousAudioMode }
        audioFocusRequest?.let(audioManager::abandonAudioFocusRequest)
        audioFocusRequest = null
    }

    private companion object {
        const val ROOM_RELEASE_DELAY_MILLIS = 2_000L
    }
}

/** Represents the current state of a VoIP session. */
sealed interface VoipSessionState {
    data object Idle : VoipSessionState
    data class Connecting(val call: VoipCall) : VoipSessionState
    data class Active(
        val call: VoipCall,
        val microphoneMuted: Boolean,
        val speakerEnabled: Boolean = false,
        val remoteParticipantCount: Int = 0,
        val connectedAtElapsedRealtime: Long? = null,
        val video: VoipVideoState = VoipVideoState(),
    ) : VoipSessionState
    data class Leaving(val call: VoipCall) : VoipSessionState
    data class Error(val call: VoipCall?, val message: String) : VoipSessionState {
        /** The failure behind [message], for wording on screen. Not part of equality. */
        var cause: Throwable? = null
    }
}

/** Coordinates VoIP API calls and LiveKit audio sessions. */
class VoipSessionController(
    private val voipManager: VoipManager,
    private val audioSession: VoipAudioSession,
    private val callKeys: VoipCallKeys,
    private val elapsedRealtime: () -> Long = android.os.SystemClock::elapsedRealtime,
) {
    private val mutex = Mutex()
    // Camera work can wait on the network, so it must never hold up muting or hanging up.
    private val cameraMutex = Mutex()
    private val mutableState = MutableStateFlow<VoipSessionState>(VoipSessionState.Idle)
    private var remoteParticipantCount = 0
    private var latestVideo = VoipVideoState()
    @Volatile
    private var keyring: CallKeyring? = null

    /** True while a new call has no record yet and nobody's phone has rung, so it can simply be dropped. */
    @Volatile
    var sharingKey = false
        private set
    private val leaving = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val state: StateFlow<VoipSessionState> = mutableState.asStateFlow()

    init {
        audioSession.setOnParticipantCountChanged { count ->
            remoteParticipantCount = count.coerceAtLeast(0)
            updateActive { active ->
                active.copy(
                    remoteParticipantCount = remoteParticipantCount,
                    connectedAtElapsedRealtime = active.connectedAtElapsedRealtime
                        ?: if (remoteParticipantCount > 0) elapsedRealtime() else null,
                )
            }
        }
        audioSession.setOnVideoChanged { video ->
            latestVideo = video
            updateActive { it.copy(video = video) }
        }
        audioSession.setOnParticipantLeft { self, remaining -> keyring?.replaceAfterLeaving(self, remaining) }
        audioSession.setOnDisconnected { message ->
            closeKeys()
            val call = when (val current = mutableState.value) {
                is VoipSessionState.Connecting -> current.call
                is VoipSessionState.Active -> current.call
                else -> null
            } ?: return@setOnDisconnected
            mutableState.value = if (message.isNullOrBlank()) VoipSessionState.Idle
            else VoipSessionState.Error(call, message)
        }
    }

    companion object {
        private const val KEY_SHARE_MILLIS = 20_000L

        /**
         * Creates the VoIP session controller.
         *
         * @param context Context used to create the LiveKit audio session.
         */
        fun create(
            context: Context,
            voipManager: VoipManager = VoipManager()
        ) = VoipSessionController(voipManager, LiveKitAudioSession(context), FirestoreCallKeys())
    }

    /**
     * Changes the connected call without overwriting people, video, or controls that changed meanwhile.
     *
     * @param change Builds the new state from the newest one. A call that has ended is left alone.
     */
    private fun updateActive(change: (VoipSessionState.Active) -> VoipSessionState) {
        mutableState.update { current -> if (current is VoipSessionState.Active) change(current) else current }
    }

    /**
     * Starts and join.
     *
     * @param name Display name for the new call.
     * @param callerId Firebase UID of the caller initiating the call.
     * @param conversationId Chat the call belongs to. The call server checks that everyone in the call is in it.
     * @param media Voice or video call. Video uses the loudspeaker unless a headset is connected.
     */
    suspend fun startAndJoin(
        name: String,
        callerId: String,
        participantIds: List<String>,
        callerName: String = name,
        conversationId: String,
        media: VoipMedia = VoipMedia.AUDIO,
    ): VoipCall = mutex.withLock {
        check(mutableState.value == VoipSessionState.Idle) { "A VoIP session is already in progress" }
        // The key is shared first, so nobody's phone rings for a call that cannot be protected.
        sharingKey = true
        val callKey = try {
            withTimeoutOrNull(KEY_SHARE_MILLIS) { callKeys.create(conversationId) }
                ?: throw VoipEncryptionException("The call key could not be shared in time")
        } finally {
            sharingKey = false
        }
        val call = voipManager.startCall(name, callerId, participantIds, callerName, conversationId, callKey, media)
        joinAudio(call, speaker = media == VoipMedia.VIDEO)
    }

    /**
     * Accepts and join.
     *
     * @param callId Incoming call to accept and join.
     * @param video Whether this person chose to answer with video, not only what the caller started.
     */
    suspend fun acceptAndJoin(
        callId: String,
        userId: String,
        video: Boolean = false,
    ): VoipCall = mutex.withLock {
        check(mutableState.value == VoipSessionState.Idle) { "A VoIP session is already in progress" }
        val call = voipManager.acceptCall(callId, userId)
        joinAudio(call, speaker = video)
    }

    /**
     * Joins call.
     */
    suspend fun joinCall(
        call: VoipCall
    ): VoipCall = mutex.withLock {
        val current = mutableState.value
        check(
            current == VoipSessionState.Idle ||
                (current is VoipSessionState.Error && current.call?.callId == call.callId)
        ) { "A different VoIP session is already in progress" }
        joinAudio(call)
    }

    /**
     * Computes rejoin call.
     *
     * @param callId Call to rejoin after leaving.
     */
    suspend fun rejoinCall(callId: String): VoipCall = mutex.withLock {
        check(mutableState.value == VoipSessionState.Idle) {
            "A VoIP session is already in progress"
        }
        joinAudio(voipManager.rejoinCall(callId))
    }

    /**
     * Mutes or unmutes the microphone. A problem is thrown but never ends the call.
     */
    suspend fun setMicrophoneMuted(muted: Boolean) = mutex.withLock {
        check(mutableState.value is VoipSessionState.Active) { "No active VoIP session" }
        audioSession.setMicrophoneMuted(muted)
        updateActive { it.copy(microphoneMuted = muted) }
    }

    /**
     * Changes where call audio plays. A problem is thrown but never ends the call.
     *
     * @param enabled True to route call audio through the loudspeaker.
     */
    suspend fun setSpeakerEnabled(enabled: Boolean) = mutex.withLock {
        check(mutableState.value is VoipSessionState.Active) { "No active VoIP session" }
        audioSession.setSpeakerEnabled(enabled)
        updateActive { it.copy(speakerEnabled = enabled) }
    }

    /**
     * Turns this phone's camera on or off. A camera problem is thrown but never ends the call.
     */
    suspend fun setCameraEnabled(enabled: Boolean) = cameraMutex.withLock {
        if (mutableState.value is VoipSessionState.Active) audioSession.setCameraEnabled(enabled)
        else check(!enabled) { "No active VoIP session" }
    }

    /**
     * Changes between the front and back camera.
     */
    suspend fun flipCamera() = cameraMutex.withLock {
        if (mutableState.value is VoipSessionState.Active) audioSession.flipCamera()
    }

    /**
     * Pauses other people's video while the call screen is hidden.
     */
    fun setRemoteVideoVisible(visible: Boolean) = audioSession.setRemoteVideoVisible(visible)

    /**
     * Leaves call.
     */
    suspend fun leaveCall() = mutex.withLock {
        val call = when (val current = mutableState.value) {
            is VoipSessionState.Connecting -> current.call
            is VoipSessionState.Active -> current.call
            is VoipSessionState.Error -> current.call ?: error("No call to leave")
            else -> error("No call to leave")
        }
        mutableState.value = VoipSessionState.Leaving(call)
        closeKeys()
        try {
            audioSession.disconnect()
            mutableState.value = VoipSessionState.Idle
        } catch (error: Exception) {
            mutableState.value = VoipSessionState.Error(
                call,
                error.message ?: "Could not disconnect from LiveKit"
            ).also { it.cause = error }
            throw error
        }
        // Tell the call service that this member left while keeping the group room open.
        try {
            voipManager.leaveCall(call.callId)
        } catch (error: Exception) {
            if (error !is VoipApiException || error.statusCode !in setOf(403, 409)) throw error
        }
    }

    /**
     * Ends call.
     */
    suspend fun endCall() = mutex.withLock {
        val call = when (val current = mutableState.value) {
            is VoipSessionState.Connecting -> current.call
            is VoipSessionState.Active -> current.call
            is VoipSessionState.Error -> current.call ?: error("No call to end")
            else -> error("No call to end")
        }
        mutableState.value = VoipSessionState.Leaving(call)
        closeKeys()
        try {
            audioSession.disconnect()
        } catch (error: Exception) {
            mutableState.value = VoipSessionState.Error(
                call,
                error.message ?: "Could not disconnect from LiveKit"
            ).also { it.cause = error }
            throw error
        }
        // Hangup is locally complete once audio is disconnected. A server cleanup failure can
        // still be reported outside the call, but must never strand the user on a Close screen.
        mutableState.value = VoipSessionState.Idle
        try {
            voipManager.endCall(call.callId)
        } catch (error: Exception) {
            if (error is VoipApiException &&
                error.statusCode == 409 &&
                error.errorCode == "group_member_must_leave") {
                voipManager.leaveCall(call.callId)
            } else if (error !is VoipApiException || error.statusCode != 409) {
                throw error
            }
        }
    }

    /**
     * Reports a microphone that went off by itself. The call then already shows it as muted.
     */
    fun setOnMicrophoneLost(listener: () -> Unit) = audioSession.setOnMicrophoneLost {
        if (mutableState.value is VoipSessionState.Active) {
            updateActive { it.copy(microphoneMuted = true) }
            listener()
        }
    }

    /**
     * Reports a call that can no longer be protected. The listener must stop it.
     */
    fun setOnEncryptionLost(listener: () -> Unit) = audioSession.setOnEncryptionLost(listener)

    /**
     * Stops a call that can no longer be protected, instead of going on without encryption.
     *
     * @return False when the call was already over.
     */
    suspend fun stopUnprotectedCall(): Boolean = mutex.withLock {
        val call = (mutableState.value as? VoipSessionState.Active)?.call ?: return@withLock false
        runCatching { audioSession.disconnect() }
        closeKeys()
        mutableState.value = VoipSessionState.Idle
        leaveQuietly(call)
        true
    }

    /**
     * Tells the call service this phone is gone, so the others are not left waiting for it.
     */
    private fun leaveQuietly(call: VoipCall) {
        leaving.launch { runCatching { voipManager.leaveCall(call.callId) } }
    }

    private fun closeKeys() {
        keyring?.close()
        keyring = null
    }

    /**
     * Closes an unrecoverable/stale call screen without making another failing server request.
     */
    suspend fun dismiss() = mutex.withLock {
        runCatching { audioSession.disconnect() }
        closeKeys()
        mutableState.value = VoipSessionState.Idle
    }

    /**
     * Joins audio.
     *
     * @param speaker Whether to start on the loudspeaker when no headset is connected.
     */
    private suspend fun joinAudio(call: VoipCall, speaker: Boolean = false): VoipCall {
        mutableState.value = VoipSessionState.Connecting(call)
        remoteParticipantCount = 0
        latestVideo = VoipVideoState()
        closeKeys()
        val keys = CallKeyring(callKeys, call, audioSession::setCallKey).also { keyring = it }
        try {
            val key = keys.open()
            val connection = voipManager.getLiveKitConnectionDetails(call.callId)
            audioSession.connect(connection, key.secret)
            keys.catchUp(key)
            val speakerEnabled = speaker && startSpeaker()
            mutableState.value = VoipSessionState.Active(
                call,
                microphoneMuted = false,
                speakerEnabled = speakerEnabled,
                remoteParticipantCount = remoteParticipantCount,
                connectedAtElapsedRealtime = if (remoteParticipantCount > 0) elapsedRealtime() else null,
                video = latestVideo,
            )
            return call
        } catch (error: Exception) {
            closeKeys()
            mutableState.value = VoipSessionState.Error(
                call,
                error.message ?: "Could not connect to the LiveKit voice room"
            ).also { it.cause = error }
            if (error is VoipEncryptionException) leaveQuietly(call)
            throw error
        }
    }

    /**
     * Uses the loudspeaker for a video call. A phone that cannot switch keeps its private route.
     *
     * @return True when the loudspeaker is now in use.
     */
    private suspend fun startSpeaker(): Boolean {
        if (audioSession.hasHeadset()) return false
        return try {
            audioSession.setSpeakerEnabled(true)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        }
    }
}
