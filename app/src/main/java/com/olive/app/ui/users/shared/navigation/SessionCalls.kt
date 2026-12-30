// Safe app voice calls, invitation polling, live audio call controls, and background service management.
package com.olive.app.ui.users.shared.navigation

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.VoipCall
import com.olive.app.data.messaging.VoipCallForegroundService
import com.olive.app.data.messaging.VoipCallStatus
import com.olive.app.data.messaging.VoipEncryptionException
import com.olive.app.data.messaging.VoipInvitation
import com.olive.app.data.messaging.VoipManager
import com.olive.app.data.messaging.VoipMedia
import com.olive.app.data.messaging.VoipParticipantStatus
import com.olive.app.data.messaging.VoipPushTokenRegistration
import com.olive.app.data.messaging.VoipSessionController
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.data.messaging.canBeJoinedBy
import com.olive.app.data.messaging.isVoipApiConfigured
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * Determines whether the app should leave group call.
 *
 * @return True when the app should leave group call.
 */
internal fun shouldLeaveGroupCall(
    call: VoipCall,
    currentUid: String,
    remoteParticipantCount: Int,
): Boolean = call.participants.size > 2 && currentUid.isNotBlank() &&
    (call.callerId != currentUid || remoteParticipantCount > 0)

internal data class SessionCallsUiState(
    val invitations: List<VoipInvitation> = emptyList(),
    val callHistory: List<VoipCall> = emptyList(),
    val message: String? = null,
    val pollingError: String? = null,
    /** String resource explaining why this phone's camera is off, shown on the call screen. */
    val cameraNotice: Int? = null,
    /** True while the camera is starting or switching. */
    val cameraBusy: Boolean = false,
)

internal class SessionCalls(
    private val application: Application,
    private val scope: CoroutineScope,
    private val manager: VoipManager = VoipManager(),
    private val controller: VoipSessionController = VoipSessionController.create(application, manager),
    val available: Boolean = isVoipApiConfigured(),
    // Hanging up while the session is being cleared must not be cancelled with [scope].
    private val closingScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val invitationPreferences = application.getSharedPreferences(
        "dismissed-voip-invitations",
        Context.MODE_PRIVATE,
    )
    private var invitationJob: Job? = null
    private var callJoinJob: Job? = null
    private var cameraJob: Job? = null
    // Set only by a direct choice of video. It is forgotten whenever the call screen is hidden.
    private var cameraWanted = false
    // True from asking for the camera until turning it off succeeded. Reported video state can change sooner.
    private var cameraSent = false
    private var callScreenVisible = false
    private var observedUid: String? = null
    private var configuredRole: AccountRole? = null
    private val suppressedInvitationIds = invitationPreferences
        .getStringSet(DISMISSED_INVITATIONS_KEY, emptySet())
        .orEmpty()
        .toMutableSet()
    private val invitationFirstSeenAt = mutableMapOf<String, Long>()

    val state: StateFlow<VoipSessionState> = controller.state
    private val uiStateFlow = MutableStateFlow(SessionCallsUiState())
    val uiState: StateFlow<SessionCallsUiState> = uiStateFlow.asStateFlow()
    private var uiStateSnapshot by mutableStateOf(uiStateFlow.value)

    /**
     * Atomically updates the UI state flow and updates the local state snapshot.
     *
     * @param transform State reducer transforming current state.
     */
    private inline fun updateUiState(transform: (SessionCallsUiState) -> SessionCallsUiState) {
        uiStateSnapshot = uiStateFlow.updateAndGet(transform)
    }

    var invitations: List<VoipInvitation>
        get() = uiStateSnapshot.invitations
        private set(value) = updateUiState { it.copy(invitations = value) }
    var callHistory: List<VoipCall>
        get() = uiStateSnapshot.callHistory
        private set(value) = updateUiState { it.copy(callHistory = value) }
    var message: String?
        get() = uiStateSnapshot.message
        private set(value) = updateUiState { it.copy(message = value) }

    val pollingError: String? get() = uiStateSnapshot.pollingError
    val cameraNotice: Int? get() = uiStateSnapshot.cameraNotice
    val cameraBusy: Boolean get() = uiStateSnapshot.cameraBusy

    init {
        controller.setOnMicrophoneLost { message = application.getString(R.string.call_microphone_lost) }
        controller.setOnEncryptionLost {
            scope.launch {
                runCallAction {
                    if (controller.stopUnprotectedCall()) {
                        throw VoipEncryptionException("The call could no longer be encrypted")
                    }
                }
            }
        }
        // Keeps the microphone session running while the phone is on Home or another app is open.
        scope.launch {
            state.map { callState ->
                when (callState) {
                    is VoipSessionState.Connecting -> callState.call.callId
                    is VoipSessionState.Active -> callState.call.callId
                    is VoipSessionState.Leaving -> callState.call.callId
                    else -> null
                }
            }.distinctUntilChanged().collect { callId ->
                if (callId == null) VoipCallForegroundService.stop(application)
                else VoipCallForegroundService.start(application, callId, configuredRole == AccountRole.USER)
            }
        }
    }

    /**
     * Starts one invitation listener while this signed in person has the messaging screen open.
     *
     * @param uid Firebase UID of the user who receives the call invitations.
     * @param role Account role determining workspace permissions.
     */
    fun observeInvitations(uid: String, role: AccountRole) {
        if (!available || uid.isBlank()) {
            stopObserving()
            return
        }
        if (configuredRole != role) {
            configuredRole = role
            scope.launch {
                runCatching { VoipPushTokenRegistration.configureForRole(application, role) }
            }
        }
        if (!canUseVoip(role)) {
            stopObserving()
            return
        }
        if (observedUid == uid && invitationJob?.isActive == true) return
        stopObserving()
        observedUid = uid
        invitationJob = scope.launch {
            while (isActive) {
                try {
                    val calls = manager.listCalls()
                    if (!isActive || observedUid != uid) return@launch
                    updateUiState { it.copy(pollingError = null) }
                    callHistory = calls
                    val now = System.currentTimeMillis()
                    val received = calls.filter { call ->
                        call.status == VoipCallStatus.ACTIVE && call.callerId != uid &&
                            call.participants.any {
                                it.userId == uid && it.status == VoipParticipantStatus.PENDING
                            }
                    }.map { call ->
                        VoipInvitation(
                            callId = call.callId,
                            callerId = call.callerId,
                            name = call.callerName.ifBlank { call.name },
                            status = VoipParticipantStatus.PENDING,
                            expiresAt = call.expiresAt,
                            media = call.media,
                        )
                    }
                    received.forEach { invitationFirstSeenAt.putIfAbsent(it.callId, now) }
                    val locallyExpired = received.filter { invitation ->
                        val deadline = invitation.expiresAt.takeIf { it > 0 }
                            ?: (invitationFirstSeenAt.getValue(invitation.callId) + LOCAL_RING_TIMEOUT_MS)
                        deadline <= now
                    }.mapTo(mutableSetOf(), VoipInvitation::callId)
                    if (locallyExpired.isNotEmpty()) rememberSuppressed(locallyExpired)
                    invitations = received.filter {
                        it.callId !in suppressedInvitationIds
                    }
                    val sessionCall = when (val current = state.value) {
                        is VoipSessionState.Connecting -> current.call
                        is VoipSessionState.Active -> current.call
                        else -> null
                    }
                    val ended = calls.firstOrNull { it.callId == sessionCall?.callId }
                        ?.takeIf { it.status != VoipCallStatus.ACTIVE }
                    if (ended != null) {
                        controller.dismiss()
                        if (ended.endReason == "app_outdated") {
                            message = application.getString(R.string.call_other_app_outdated)
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    // Metadata polling is independent of the live audio room. Retain history,
                    // retry in the background, and do not queue an unrelated call-error popup.
                    if (isActive && observedUid == uid) {
                        updateUiState {
                            it.copy(
                                pollingError = error.message
                                    ?: application.getString(R.string.voip_check_calls_failed),
                            )
                        }
                    }
                }
                val callIsOpen = state.value is VoipSessionState.Connecting ||
                    state.value is VoipSessionState.Active || invitations.isNotEmpty()
                delay((if (callIsOpen) ACTIVE_CALL_POLL_MS else IDLE_CALL_POLL_MS).milliseconds)
            }
        }
    }

    /**
     * Starts a call with every other person in a direct or personal group chat.
     *
     * @param conversation Conversation metadata including participants and ticket status.
     * @param role Account role determining workspace permissions.
     * @param video Starts a video call with this phone's camera on. The camera must already be allowed.
     */
    fun start(conversation: ChatConversation, callerUid: String, role: AccountRole, video: Boolean = false) {
        if (!available) {
            message = application.getString(R.string.fb_errchat_call_unavailable)
            return
        }
        if (!canCallFromConversation(role, conversation, callerUid, available)) {
            message = application.getString(R.string.voip_personal_chats_only)
            return
        }
        val recipients = conversation.participantIds.filterNot { it == callerUid }.distinct()
        val privateCallLabel = application.getString(R.string.voip_private_call)
        val recipientName = conversation.participantIds
            .filterNot { it == callerUid }
            .mapNotNull(conversation.participantUsernames::get)
            .filter(String::isNotBlank)
            .joinToString(", ")
            .ifBlank { privateCallLabel }
        val callerName = conversation.participantUsernames[callerUid]
            .orEmpty()
            .ifBlank { privateCallLabel }
        launchCallJoin(video) {
            controller.startAndJoin(
                recipientName,
                callerUid,
                recipients,
                callerName,
                conversation.id,
                if (video) VoipMedia.VIDEO else VoipMedia.AUDIO,
            )
        }
    }

    /**
     * Accepts the selected invitation and joins its LiveKit audio room.
     *
     * @param role Account role determining workspace permissions.
     * @param video True only when this person chose to answer with their camera on.
     */
    fun accept(invitation: VoipInvitation, currentUid: String, role: AccountRole, video: Boolean = false) {
        if (!canUseVoip(role) || currentUid.isBlank()) return
        suppressInvitation(invitation.callId)
        launchCallJoin(video) { controller.acceptAndJoin(invitation.callId, currentUid, video) }
    }

    /**
     * Hides the invitation before Android opens its microphone permission window. This prevents the polling loop from restoring the full screen prompt while permission is being answered.
     */
    fun hide(invitation: VoipInvitation) {
        suppressInvitation(invitation.callId)
    }

    /**
     * Declines the invitation without opening the microphone or joining its room.
     *
     * @param role Account role determining workspace permissions.
     */
    fun decline(invitation: VoipInvitation, currentUid: String, role: AccountRole) {
        if (!canUseVoip(role) || currentUid.isBlank()) return
        suppressInvitation(invitation.callId)
        scope.launch {
            runCallAction {
                manager.declineCall(invitation.callId, currentUid)
            }
        }
    }

    /**
     * Joins an active call from the event shown in chat, using the member's current call status.
     *
     * @param role Account role determining workspace permissions.
     */
    fun joinActive(call: VoipCall, currentUid: String, role: AccountRole) {
        if (!canUseVoip(role) || !call.canBeJoinedBy(currentUid)) return
        launchCallJoin {
            when (call.participants.firstOrNull { it.userId == currentUid }?.status) {
                VoipParticipantStatus.PENDING -> controller.acceptAndJoin(call.callId, currentUid)
                VoipParticipantStatus.DECLINED -> controller.rejoinCall(call.callId)
                VoipParticipantStatus.ACCEPTED -> controller.joinCall(call)
                null -> Unit
            }
        }
    }

    /**
     * Updates whether other people in the active call can hear this device's microphone.
     */
    fun setMuted(muted: Boolean) {
        scope.launch { runCallAction { controller.setMicrophoneMuted(muted) } }
    }

    /**
     * Routes call audio to the speaker or earpiece.
     *
     * @param enabled Whether speaker output is turned on.
     */
    fun setSpeakerEnabled(enabled: Boolean) {
        scope.launch { runCallAction { controller.setSpeakerEnabled(enabled) } }
    }

    /**
     * Tells calls whether the full call screen is on display. Hiding it for any reason, such as
     * minimizing, leaving the app, or Quick Exit, turns this phone's camera off.
     *
     * @param visible True while the full call screen is open in the foreground.
     */
    fun setCallScreenVisible(visible: Boolean) {
        callScreenVisible = visible
        // The camera is turned off first, while the call still reports it as on.
        if (!visible) stopCamera()
        controller.setRemoteVideoVisible(visible)
        if (visible) startWantedCamera()
    }

    /**
     * Turns this phone's camera on or off during a call.
     *
     * @param enabled True after the person asked for video and allowed the camera.
     */
    fun setCameraEnabled(enabled: Boolean) {
        cameraNoticeId(null)
        if (enabled) {
            cameraWanted = true
            startWantedCamera()
        } else stopCamera()
    }

    /**
     * Changes between the front and back camera.
     */
    fun flipCamera() {
        if (cameraJob?.isActive == true || !callScreenVisible) return
        runCameraWork(failure = R.string.call_camera_failed) { controller.flipCamera() }
    }

    /**
     * Explains on the call screen that the call continues without this phone's camera.
     */
    fun reportCameraDenied() = cameraNoticeId(R.string.call_camera_denied)

    /**
     * Hides the camera explanation after it has been read.
     */
    fun clearCameraNotice() = cameraNoticeId(null)

    /**
     * Shows or hides one camera explanation.
     */
    private fun cameraNoticeId(id: Int?) = updateUiState { it.copy(cameraNotice = id) }

    /**
     * Turns the camera on once it was chosen, the call is connected, and its screen is being shown.
     */
    private fun startWantedCamera() {
        if (!cameraWanted || !callScreenVisible || state.value !is VoipSessionState.Active) return
        cameraWanted = false
        val previous = cameraJob
        runCameraWork(failure = R.string.call_camera_failed) {
            previous?.join()
            cameraSent = true
            controller.setCameraEnabled(true)
        }
    }

    /**
     * Turns the camera off now, interrupting a camera that is still starting.
     */
    private fun stopCamera() {
        cameraWanted = false
        val previous = cameraJob
        if (previous?.isActive != true && !cameraSent &&
            (state.value as? VoipSessionState.Active)?.video?.cameraEnabled != true
        ) return
        runCameraWork(failure = null) {
            previous?.cancelAndJoin()
            controller.setCameraEnabled(false)
            cameraSent = false
        }
    }

    /**
     * Runs one camera change. A camera problem is explained but never ends the call.
     *
     * @param failure Explanation shown when the change fails, or null when nothing useful can be said.
     * @param work Suspending camera change.
     */
    private fun runCameraWork(failure: Int?, work: suspend () -> Unit) {
        updateUiState { it.copy(cameraBusy = true) }
        val job = scope.launch {
            try {
                work()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (failure != null) cameraNoticeId(failure)
            }
        }
        cameraJob = job
        job.invokeOnCompletion { if (cameraJob === job) updateUiState { it.copy(cameraBusy = false) } }
    }

    /**
     * Launches call join.
     *
     * @param video Whether this phone's camera turns on once the call screen is showing the call.
     * @param action Suspending call operation that starts joining the call.
     */
    private fun launchCallJoin(video: Boolean = false, action: suspend () -> Unit) {
        if (callJoinJob?.isActive == true || state.value is VoipSessionState.Active ||
            state.value is VoipSessionState.Connecting || state.value is VoipSessionState.Leaving) return
        cameraWanted = video
        cameraSent = false
        cameraNoticeId(null)
        callJoinJob = scope.launch {
            runCallAction(action)
            startWantedCamera()
        }
    }

    /**
     * Checks whether the caller can handle notification.
     *
     * @param callId Unique identifier of the VoIP call session.
     * @return True when can handle notification.
     */
    fun canHandleNotification(callId: String): Boolean = when (val current = state.value) {
        is VoipSessionState.Connecting -> current.call.callId == callId
        is VoipSessionState.Active -> current.call.callId == callId
        else -> false
    }

    /**
     * A caller ends the room. A member leaving a group only disconnects their own phone.
     */
    fun finish(currentUid: String, expectedCallId: String? = null): Job {
        val joining = callJoinJob
        if (expectedCallId == null) cameraWanted = false
        return scope.launch {
            val interrupted = joining != null && stopConnecting(joining, expectedCallId)
            runCallAction { hangUp(currentUid, expectedCallId, interrupted) }
        }
    }

    /**
     * Stops a call that is still connecting, so hanging up or Quick Exit never waits for a slow
     * network and the microphone cannot come on afterwards.
     *
     * @param joining Work that is starting or answering the call.
     * @param expectedCallId Only this call may be stopped, or null for whichever is connecting.
     * @return True when the connection was cut short and the call service still has to be told.
     */
    private suspend fun stopConnecting(joining: Job, expectedCallId: String?): Boolean = coroutineScope {
        var stopped = false
        // Nobody has been called yet, so there is nothing to tell the call service.
        if (expectedCallId == null && controller.sharingKey) joining.cancel()
        // The call has no id until the service answers, so wait for that before stopping it.
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
            val connecting = state.first { it != VoipSessionState.Idle } as? VoipSessionState.Connecting ?: return@launch
            if (joining.isActive && (expectedCallId == null || connecting.call.callId == expectedCallId)) {
                stopped = true
                joining.cancel()
            }
        }
        if (state.value == VoipSessionState.Idle || stopped) joining.join()
        watcher.cancel()
        stopped
    }

    /**
     * Ends or leaves the current call, depending on who is calling and how many others remain.
     */
    private suspend fun hangUp(currentUid: String, expectedCallId: String?, interrupted: Boolean = false) {
        val active = state.value
        val call = when (active) {
            is VoipSessionState.Connecting -> active.call
            is VoipSessionState.Active -> active.call
            is VoipSessionState.Error -> active.call
            else -> null
        } ?: return
        if (expectedCallId != null && call.callId != expectedCallId) return
        // A camera that is still starting must not outlive the call or slow down hanging up.
        cameraWanted = false
        cameraJob?.cancel()
        val remoteParticipantCount = (active as? VoipSessionState.Active)
            ?.remoteParticipantCount
            ?: 0
        when {
            // A connection stopped on purpose also reads as an error, but the other person must still be told.
            active is VoipSessionState.Error && !interrupted -> controller.dismiss()
            shouldLeaveGroupCall(call, currentUid, remoteParticipantCount) ->
                controller.leaveCall()
            else -> controller.endCall()
        }
    }

    /**
     * Clears message.
     */
    fun clearMessage() {
        message = null
    }

    /**
     * Reports the session calls.
     *
     * @param message Chat message or remote payload.
     */
    fun report(message: String) {
        this.message = message
    }

    /**
     * Stops network polling when the session is cleared or the account no longer supports calls.
     */
    fun close() {
        stopObserving()
        VoipCallForegroundService.stop(application)
        cameraWanted = false
        val joining = callJoinJob
        // [scope] may already be cancelled here, so the microphone, camera and room are released outside it.
        closingScope.launch {
            joining?.join()
            runCatching { hangUp("", null) }
            // Also releases a disconnect that was cancelled with the session part way through.
            if (state.value != VoipSessionState.Idle) controller.dismiss()
        }
    }

    /**
     * Stops observing.
     */
    private fun stopObserving() {
        invitationJob?.cancel()
        invitationJob = null
        observedUid = null
        invitations = emptyList()
        callHistory = emptyList()
        invitationFirstSeenAt.clear()
        updateUiState { it.copy(pollingError = null) }
    }

    /**
     * Computes history for.
     *
     * @param conversationId Unique identifier of the conversation or support ticket.
     * @param role Account role determining workspace permissions.
     */
    fun historyFor(conversationId: String, role: AccountRole): List<VoipCall> =
        if (canUseVoip(role)) callHistory.filter { it.conversationId == conversationId }
        else emptyList()

    /**
     * Cancels notification.
     *
     * @param callId Unique identifier of the VoIP call session.
     */
    private fun cancelNotification(callId: String) {
        androidx.core.app.NotificationManagerCompat.from(application).cancel(callId.hashCode())
    }

    /**
     * Computes suppress invitation.
     *
     * @param callId Unique identifier of the VoIP call session.
     */
    private fun suppressInvitation(callId: String) {
        rememberSuppressed(setOf(callId))
        invitations = invitations.filterNot { it.callId == callId }
        cancelNotification(callId)
    }

    /**
     * Computes remember suppressed.
     */
    private fun rememberSuppressed(callIds: Set<String>) {
        suppressedInvitationIds += callIds
        invitationPreferences.edit {
            putStringSet(DISMISSED_INVITATIONS_KEY, suppressedInvitationIds.toSet())
        }
    }

    /**
     * Executes call action.
     *
     * @param action Suspending call operation whose failure is reported to the UI.
     */
    private suspend fun runCallAction(action: suspend () -> Unit) {
        message = null
        try {
            action()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            message = application.callFailureText(error)
            // A failed API or room request returns to chat so its error cannot cover unrelated support screens.
            if (state.value is VoipSessionState.Error) controller.dismiss()
        }
    }

    companion object {
        private const val DISMISSED_INVITATIONS_KEY = "call_ids"
        private const val LOCAL_RING_TIMEOUT_MS = 20_000L
        private const val ACTIVE_CALL_POLL_MS = 1_000L
        private const val IDLE_CALL_POLL_MS = 5_000L
    }
}
