// What a call is doing right now, in words, using only what the call state really knows.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.ui.platform.LocalContext
import com.olive.app.ui.users.shared.navigation.callFailureText
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.messaging.VoipCall
import com.olive.app.data.messaging.VoipCallStatus
import com.olive.app.data.messaging.VoipParticipantStatus
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.data.messaging.otherPartyName
import com.olive.app.ui.shared.OliveSpace
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

private const val OUTCOME_VISIBLE_MILLIS = 4_000L

/**
 * One step of a call as it can be proven from the call state. There is no ringing, busy, or
 * reconnecting step, because neither the call service nor the call state reports them.
 */
internal enum class CallPhase {
    Calling,
    Connecting,
    Connected,
    Alone,
    Declined,
    NoAnswer,
    Ending,
    Ended,
    Failed,
    None;

    /** Whether the call is still trying to reach someone, so the stage may move. */
    val reaching: Boolean get() = this == Calling || this == Connecting
}

/**
 * Works out the step a call is in.
 *
 * @param state Current call state on this phone.
 * @param currentUid Person using this phone.
 * @param latestCall Newest server record of the same call, which knows who accepted or declined.
 */
internal fun callPhase(state: VoipSessionState, currentUid: String, latestCall: VoipCall? = null): CallPhase = when (state) {
    is VoipSessionState.Connecting ->
        if (state.call.callerId == currentUid && state.call.acceptedAt <= 0L) CallPhase.Calling else CallPhase.Connecting
    is VoipSessionState.Active -> {
        val others = latestCall?.takeIf { it.callId == state.call.callId }?.participants
            .orEmpty().filter { it.userId != currentUid }
        when {
            state.remoteParticipantCount > 0 -> CallPhase.Connected
            state.connectedAtElapsedRealtime != null -> CallPhase.Alone
            state.call.callerId != currentUid -> CallPhase.Connecting
            others.any { it.status == VoipParticipantStatus.ACCEPTED } -> CallPhase.Connecting
            others.isNotEmpty() && others.all { it.status == VoipParticipantStatus.DECLINED } -> CallPhase.Declined
            else -> CallPhase.Calling
        }
    }
    is VoipSessionState.Leaving -> CallPhase.Ending
    is VoipSessionState.Error -> CallPhase.Failed
    VoipSessionState.Idle -> CallPhase.None
}

/** Short status line for one step of a call. */
@Composable
internal fun callPhaseText(phase: CallPhase): String = when (phase) {
    CallPhase.Calling -> stringResource(R.string.ui_calling)
    CallPhase.Connecting -> stringResource(R.string.calls2_connecting)
    CallPhase.Connected -> stringResource(R.string.calls2_connected)
    CallPhase.Alone -> stringResource(R.string.calls2_alone)
    CallPhase.Declined -> stringResource(R.string.ui_call_declined)
    CallPhase.NoAnswer -> stringResource(R.string.calls2_no_answer)
    CallPhase.Ending -> stringResource(R.string.calls2_ending)
    CallPhase.Ended -> stringResource(R.string.ui_call_ended)
    CallPhase.Failed -> stringResource(R.string.calls2_failed)
    CallPhase.None -> ""
}

/**
 * Second line under the status: the timer once connected, otherwise what is being waited for.
 *
 * @param state Current call state.
 * @param phase Step the call is in.
 * @param name Person being called, or null for a group or an unknown name.
 * @param isGroupCall Whether to include how many people are connected.
 */
@Composable
internal fun callDetail(state: VoipSessionState, phase: CallPhase, name: String?, isGroupCall: Boolean): String? {
    val active = state as? VoipSessionState.Active
    val duration = callDuration(active)
    return when (phase) {
        CallPhase.Connected -> if (isGroupCall) stringResource(
            R.string.ui_group_call_status,
            (active?.remoteParticipantCount ?: 0) + 1,
            duration,
        ) else duration
        CallPhase.Calling -> {
            val undelivered = when (state) {
                is VoipSessionState.Connecting -> state.call.undeliveredInviteeIds
                is VoipSessionState.Active -> state.call.undeliveredInviteeIds
                else -> emptyList()
            }
            when {
                name == null -> stringResource(R.string.calls2_waiting_group)
                undelivered.isNotEmpty() -> stringResource(R.string.calls2_may_not_ring)
                else -> stringResource(R.string.calls2_waiting_answer, name)
            }
        }
        CallPhase.Alone -> stringResource(R.string.calls2_alone_detail)
        CallPhase.Declined -> stringResource(R.string.calls2_declined_detail)
        CallPhase.Failed -> (state as? VoipSessionState.Error)?.cause
            ?.let { LocalContext.current.callFailureText(it) }
            ?: stringResource(R.string.fb_errchat_call_dropped)
        else -> null
    }
}

/**
 * Connected time of a call, updated every second.
 *
 * @param active Connected call, or null while there is none.
 */
@Composable
internal fun callDuration(active: VoipSessionState.Active?): String {
    var now by remember(active?.call?.callId) { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(active?.call?.callId, active?.connectedAtElapsedRealtime) {
        if (active?.connectedAtElapsedRealtime == null) return@LaunchedEffect
        while (true) {
            now = android.os.SystemClock.elapsedRealtime()
            delay(1_000.milliseconds)
        }
    }
    return formatCallDuration(connectedCallSeconds(active?.connectedAtElapsedRealtime, now))
}

/**
 * Says for a moment how a call finished when this person did not hang up: no answer, or ended.
 * Keep it on the page next to the call screens for as long as calls may be shown.
 *
 * @param state Current call state.
 * @param calls Newest call records, which know whether a call was missed.
 * @param currentUid Person using this phone.
 * @param minimized Whether the call was in its small bubble, where a full screen page would interrupt.
 * @param onQuickExit Called when the user quick-exits from this page.
 */
@Composable
internal fun CallOutcomeDialog(
    state: VoipSessionState,
    calls: List<VoipCall>,
    currentUid: String,
    minimized: Boolean,
    onQuickExit: (() -> Unit)?,
) {
    var onTheLine by remember { mutableStateOf<VoipCall?>(null) }
    var finished by remember { mutableStateOf<VoipCall?>(null) }
    val latestCalls by rememberUpdatedState(calls)
    val wasMinimized by rememberUpdatedState(minimized)
    LaunchedEffect(state) {
        when (state) {
            is VoipSessionState.Connecting -> { onTheLine = state.call; finished = null }
            is VoipSessionState.Active -> { onTheLine = state.call; finished = null }
            // Hanging up and errors already have their own words on the call screen.
            is VoipSessionState.Leaving, is VoipSessionState.Error -> onTheLine = null
            VoipSessionState.Idle -> {
                finished = onTheLine?.takeUnless { wasMinimized }
                    ?.let { call -> latestCalls.firstOrNull { it.callId == call.callId } ?: call }
                onTheLine = null
            }
        }
    }
    LaunchedEffect(finished) {
        if (finished == null) return@LaunchedEffect
        delay(OUTCOME_VISIBLE_MILLIS.milliseconds)
        finished = null
    }
    val call = finished ?: return
    val close = { finished = null }
    // Quick Exit is in the top end corner, so the name starts below it.
    val quickExitRoom = if (onQuickExit != null) CallQuickExitRoom else 0.dp
    FullScreenCallDialog(onBack = close, onQuickExit = onQuickExit) {
        CallColumn {
            CallStage(Modifier.weight(1f).padding(top = quickExitRoom)) { avatar ->
                CallIdentity(
                    name = call.otherPartyName(currentUid).ifBlank { stringResource(R.string.ui_voice_call) },
                    status = callPhaseText(if (call.status == VoipCallStatus.MISSED) CallPhase.NoAnswer else CallPhase.Ended),
                    avatar = avatar,
                    isGroup = call.participants.size > 2,
                )
            }
            Spacer(Modifier.height(OliveSpace.md))
            CallAction(
                label = stringResource(R.string.close),
                icon = Icons.Outlined.Close,
                tag = "close_call_outcome",
                size = CallMainButton,
                onClick = close,
            )
        }
    }
}
