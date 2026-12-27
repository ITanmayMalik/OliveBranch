// Incoming, active and minimized calls, and the call bubbles shown in chat.
package com.olive.app.ui.users.shared.messaging

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFilledTonalButton as FilledTonalButton
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMissed
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.messaging.VoipCall
import com.olive.app.data.messaging.VoipCallStatus
import com.olive.app.data.messaging.VoipInvitation
import com.olive.app.data.messaging.VoipMedia
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.data.messaging.otherPartyName
import com.olive.app.ui.shared.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

/**
 * Derives elapsed connected call duration in whole seconds from monotonic timestamps,
 * including while the call UI is minimized.
 *
 * @param startedAt Monotonic timestamp when the call connected, or `null` if not connected.
 * @param now Current monotonic timestamp in milliseconds.
 * @return Elapsed duration in whole seconds (never negative).
 */
internal fun connectedCallSeconds(startedAt: Long?, now: Long): Long =
    if (startedAt == null) 0 else ((now - startedAt).coerceAtLeast(0L) / 1_000L)

/**
 * Formats call duration.
 */
internal fun formatCallDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%02d:%02d".format(minutes, seconds)
}

/**
 * Displays the incoming call dialog overlay.
 *
 * @param invitation Call that is ringing. A video call offers both ways to answer.
 * @param onAccept Called when accept is triggered. For a video call this answers with video.
 * @param onDecline Called when decline is triggered.
 * @param onQuickExit Called when the user quick-exits from the incoming call prompt.
 * @param onAcceptAudioOnly Answers a video call with the camera off, or null to hide the choice.
 */
@Composable
internal fun IncomingCallDialog(
    invitation: VoipInvitation,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onQuickExit: (() -> Unit)?,
    onAcceptAudioOnly: (() -> Unit)? = null,
) = FullScreenCallDialog(onBack = onDecline, onQuickExit = onQuickExit, living = true) {
    val video = invitation.media == VoipMedia.VIDEO
    val audioOnly = onAcceptAudioOnly.takeIf { video }
    val wide = isWideCallScreen()
    // Quick Exit is in the top end corner, so the name starts below it.
    val quickExitRoom = if (onQuickExit != null) CallQuickExitRoom else 0.dp
    val decline: @Composable () -> Unit = {
        CallAction(
            label = stringResource(R.string.decline),
            icon = Icons.Outlined.CallEnd,
            color = CallRed,
            tag = "decline_voice_call",
            size = CallMainButton,
            minWidth = 112.dp,
            onClick = onDecline,
        )
    }
    val accept: @Composable () -> Unit = {
        CallAction(
            label = stringResource(if (video) R.string.calls2_accept_video else R.string.accept),
            icon = if (video) Icons.Outlined.Videocam else Icons.Outlined.Call,
            color = CallGreen,
            tag = "accept_voice_call",
            size = CallMainButton,
            minWidth = 112.dp,
            onClick = onAccept,
        )
    }
    CallColumn {
        CallStage(Modifier.weight(1f).padding(top = quickExitRoom)) { avatar ->
            CallIdentity(
                name = invitation.name.ifBlank { stringResource(R.string.ui_voice_call) },
                status = stringResource(if (video) R.string.call_incoming_video else R.string.calls2_incoming_voice),
                avatar = avatar,
                pulsing = true,
            )
        }
        Spacer(Modifier.height(OliveSpace.md))
        if (wide) Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            decline()
            Box(Modifier.weight(1f).padding(horizontal = OliveSpace.lg), contentAlignment = Alignment.Center) {
                if (audioOnly != null) AnswerWithoutVideo(audioOnly)
            }
            accept()
        } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Decline and Accept get their room first, so they stay on the screen with any text size.
            if (audioOnly != null) Box(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = OliveSpace.xl),
            ) { AnswerWithoutVideo(audioOnly) }
            Row(
                Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                decline()
                accept()
            }
        }
    }
}

/**
 * Answers a video call with this phone's camera off.
 *
 * @param onClick Called when this answer is chosen.
 */
@Composable
private fun AnswerWithoutVideo(onClick: () -> Unit) = Button(
    onClick = onClick,
    colors = ButtonDefaults.buttonColors(containerColor = CallControlBackground, contentColor = Color.White),
    border = BorderStroke(1.dp, CallPalette.Hairline),
    elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp, pressedElevation = 1.dp),
    contentPadding = PaddingValues(horizontal = OliveSpace.xl, vertical = OliveSpace.md),
    modifier = Modifier.heightIn(min = 56.dp).testTag("accept_audio_only_call"),
) {
    Icon(Icons.Outlined.VideocamOff, null, Modifier.size(OliveSpace.xl))
    Spacer(Modifier.width(OliveSpace.sm))
    Text(
        stringResource(R.string.calls2_answer_without_video),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier.weight(1f, fill = false),
    )
}

/**
 * Displays the active call dialog overlay.
 *
 * @param state Current state instance to read or render.
 * @param onMute Called when mute is triggered.
 * @param onSpeaker Called when speaker is triggered.
 * @param onFinish Called when finish is triggered.
 * @param onMinimize Called when minimize is triggered.
 * @param onQuickExit Called when the user quick-exits during an active call.
 * @param onCamera Turns this phone's camera on or off, or null when video is not offered.
 * @param onFlipCamera Changes between the front and back camera.
 * @param cameraBusy Whether the camera is starting or switching.
 * @param cameraNotice String resource explaining why the camera is off.
 * @param onCameraNoticeShown Called after the explanation has been on screen long enough to read.
 * @param participantName Finds the name of a person in the call room.
 * @param latestCall Newest server record of this call, used to tell that everyone declined.
 */
@Composable
internal fun ActiveCallDialog(
    state: VoipSessionState,
    currentUid: String,
    onMute: (Boolean) -> Unit,
    onSpeaker: (Boolean) -> Unit,
    onFinish: () -> Unit,
    onMinimize: () -> Unit,
    onQuickExit: (() -> Unit)?,
    onCamera: ((Boolean) -> Unit)? = null,
    onFlipCamera: () -> Unit = {},
    cameraBusy: Boolean = false,
    cameraNotice: Int? = null,
    onCameraNoticeShown: () -> Unit = {},
    participantName: (String) -> String? = { null },
    latestCall: VoipCall? = null,
) {
    val active = state as? VoipSessionState.Active
    val call = when (state) {
        is VoipSessionState.Connecting -> state.call
        is VoipSessionState.Active -> state.call
        is VoipSessionState.Leaving -> state.call
        is VoipSessionState.Error -> state.call
        VoipSessionState.Idle -> null
    }
    val phase = callPhase(state, currentUid, latestCall)
    val connected = phase == CallPhase.Connected
    val failed = phase == CallPhase.Failed
    val isGroupCall = (call?.participants?.size ?: 0) > 2
    val knownName = if (isGroupCall) call?.name.orEmpty() else call?.otherPartyName(currentUid).orEmpty()
    val name = knownName.ifBlank {
        stringResource(if (isGroupCall) R.string.ui_group_voice_call else R.string.ui_voice_call)
    }
    val status = callPhaseText(phase)
    val detail = callDetail(state, phase, knownName.takeIf { !isGroupCall && it.isNotBlank() }, isGroupCall)
    val remote = active?.video?.remote.orEmpty()
    val videoVisible = remote.any { it.video != null }
    val personName: @Composable (String) -> String = { uid ->
        participantName(uid) ?: if (isGroupCall) stringResource(R.string.call_participant) else name
    }
    val wide = isWideCallScreen()
    val density = LocalDensity.current
    var topBarHeight by remember { mutableIntStateOf(0) }
    var bottomHeight by remember { mutableIntStateOf(0) }
    // Quick Exit sits in the top end corner. The top bar, the self preview, and a group wide enough to
    // reach the top all start below it when wide, and the top bar keeps clear of it beside it.
    val quickExitRoom = if (onQuickExit != null) CallQuickExitRoom else 0.dp
    FullScreenCallDialog(onBack = onMinimize, onQuickExit = onQuickExit, living = phase.reaching) {
        // Space between the name at the top and the controls at the bottom, however tall they are.
        val between = Modifier.safeDrawingPadding().padding(
            start = OliveSpace.lg,
            top = if (wide) OliveSpace.lg + quickExitRoom else with(density) { topBarHeight.toDp() } + OliveSpace.xl,
            end = OliveSpace.lg,
            bottom = with(density) { bottomHeight.toDp() } + OliveSpace.xl,
        )
        if (videoVisible) CallVideoStage(
            participants = remote,
            name = personName,
            // One person fills the screen. A group stays clear of the bars, so every name can be read.
            modifier = when {
                remote.size > 1 && !wide -> between
                // A wide group starts below Quick Exit, and keeps the bars clear of the tiles.
                remote.size > 1 -> Modifier.safeDrawingPadding().padding(top = OliveSpace.lg + quickExitRoom)
                else -> Modifier
            },
        )
        val toggles: @Composable () -> Unit = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CameraNotice(cameraNotice, onCameraNoticeShown)
                if (active != null || state is VoipSessionState.Connecting) {
                    CallControls(
                        active != null, cameraBusy, onMute, onCamera, onFlipCamera, onSpeaker,
                        muted = active?.microphoneMuted == true, speakerOn = active?.speakerEnabled == true,
                        cameraOn = active?.video?.cameraEnabled == true, canFlip = active?.video?.canFlip == true,
                    )
                }
            }
        }
        val finish: @Composable () -> Unit = {
            if (state !is VoipSessionState.Leaving && state != VoipSessionState.Idle) CallAction(
                label = stringResource(
                    when {
                        failed -> R.string.close
                        isGroupCall && connected -> R.string.ui_leave_call
                        call?.callerId == currentUid -> R.string.ui_end_call
                        else -> R.string.ui_leave_call
                    }
                ),
                icon = if (failed) Icons.Outlined.Close else Icons.Outlined.CallEnd,
                color = if (failed) CallControlBackground else CallRed,
                tag = "finish_voice_call",
                size = CallMainButton,
                overVideo = videoVisible,
                onClick = onFinish,
            )
        }
        ActiveCallLayout(
            name, status, detail, failed, isGroupCall, connected, phase.reaching, wide, videoVisible,
            quickExitRoom, onMinimize, toggles, finish,
            onTopHeight = { topBarHeight = it }, onBottomHeight = { bottomHeight = it },
            people = {
                if (isGroupCall && connected && !wide) CallPeople(remote.map { personName(it.userId) })
            },
        )
        val ownVideo = active?.video
        val ownFeed = ownVideo?.local
        if (ownVideo != null && ownFeed != null) CallSelfPreview(
            ownFeed,
            mirrored = ownVideo.frontCamera,
            modifier = between,
            small = wide,
        )
    }
}

/**
 * Lists who else is on a group voice call.
 *
 * @param names Names of the other connected people.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CallPeople(names: List<String>) {
    if (names.isEmpty()) return
    FlowRow(
        Modifier.padding(top = OliveSpace.lg).testTag("call_people"),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        names.forEach { name ->
            Row(
                Modifier.background(CallPalette.Scrim, OlivePill).border(1.dp, CallPalette.Hairline, OlivePill)
                    .padding(start = OliveSpace.xs, top = OliveSpace.xs, end = OliveSpace.md, bottom = OliveSpace.xs),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OliveAvatar(name, size = 32.dp)
                Text(
                    name,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }
}

/**
 * Leaves the full screen call without ending it.
 *
 * @param onMinimize Called when minimize is triggered.
 */
@Composable
private fun MinimizeCall(onMinimize: () -> Unit) = Button(
    onClick = onMinimize,
    shape = CircleShape,
    colors = ButtonDefaults.buttonColors(containerColor = CallPalette.Scrim, contentColor = Color.White),
    border = BorderStroke(1.dp, CallPalette.Hairline),
    elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp, pressedElevation = 1.dp),
    modifier = Modifier.size(48.dp).testTag("minimize_voice_call"),
    contentPadding = PaddingValues(0.dp),
) {
    Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.ui_minimize_call))
}

/**
 * Shows minimize, and the name and timer while video fills the screen.
 *
 * @param title Name shown here over video, or null when the page shows it large.
 * @param status Call status shown under the name.
 * @param detail Timer or explanation shown after the status.
 * @param isError Whether the status reports a problem.
 * @param onMinimize Called when minimize is triggered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CallTopBar(
    title: String?,
    status: String,
    detail: String?,
    isError: Boolean,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MinimizeCall(onMinimize)
        if (title != null) CallPanel(Modifier.weight(1f, fill = false)) {
            Column(Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    CallStatusText(status, isError, MaterialTheme.typography.labelMedium)
                    if (detail != null) Text(
                        detail,
                        color = Color.White.copy(alpha = .86f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

/**
 * Shows microphone, camera, and sound controls on one glass dock.
 *
 * @param connected Whether the controls are available.
 */
@Composable
internal fun CallControls(
    connected: Boolean,
    cameraBusy: Boolean,
    onMute: (Boolean) -> Unit,
    onCamera: ((Boolean) -> Unit)?,
    onFlipCamera: () -> Unit,
    onSpeaker: (Boolean) -> Unit,
    muted: Boolean = false, speakerOn: Boolean = false, cameraOn: Boolean = false, canFlip: Boolean = false,
) {
    CallPanel(Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
        CallControlRow(Modifier.padding(OliveSpace.lg)) {
            CallAction(
                label = stringResource(if (muted) R.string.ui_unmute else R.string.ui_mute),
                icon = if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                selected = muted,
                enabled = connected,
                tag = "mute_voice_call",
                onClick = { onMute(!muted) },
            )
            if (onCamera != null) CallAction(
                label = stringResource(R.string.call_camera),
                description = stringResource(
                    if (cameraOn) R.string.call_camera_turn_off else R.string.call_camera_turn_on,
                ),
                icon = if (cameraOn) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff,
                selected = cameraOn,
                // Turning the camera off always works, even while it is still starting.
                enabled = connected && (cameraOn || !cameraBusy),
                tag = "camera_video_call",
                onClick = { onCamera(!cameraOn) },
            )
            if (onCamera != null && cameraOn && canFlip) CallAction(
                label = stringResource(R.string.call_flip),
                description = stringResource(R.string.call_flip_camera),
                icon = Icons.Outlined.Cameraswitch,
                enabled = !cameraBusy,
                tag = "flip_camera_video_call",
                onClick = onFlipCamera,
            )
            CallAction(
                label = stringResource(if (speakerOn) R.string.ui_speaker_off else R.string.ui_speaker),
                icon = if (speakerOn) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff,
                selected = speakerOn,
                enabled = connected,
                tag = "speaker_voice_call",
                onClick = { onSpeaker(!speakerOn) },
            )
        }
    }
}

/**
 * Explains for a while why this phone's camera is off, and reads it aloud with TalkBack.
 *
 * @param notice String resource to show, or null.
 * @param onShown Called when the explanation can go away.
 */
@Composable
private fun CameraNotice(notice: Int?, onShown: () -> Unit) {
    if (notice == null) return
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(notice) {
        delay(10_000.milliseconds)
        shown()
    }
    val noticeShape = RoundedCornerShape(20.dp)
    Text(
        stringResource(notice),
        color = Color.White,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .oliveSwap(notice, onEntry = true)
            .padding(bottom = OliveSpace.md)
            .fillMaxWidth()
            .background(CallPalette.Scrim, noticeShape)
            .border(1.dp, CallPalette.Hairline, noticeShape)
            .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("camera_notice_call"),
    )
}

/**
 * Shows a small movable call bar while the user works elsewhere inside Olive Branch.
 *
 * @param state Current state instance to read or render.
 * @param onOpen Called when the user taps the bar to return to the call.
 */
@Composable
internal fun DraggableCallBubble(
    state: VoipSessionState,
    onOpen: () -> Unit,
) {
    val label = stringResource(R.string.ui_return_to_call)
    val active = state as? VoipSessionState.Active
    val duration = if (active != null && active.remoteParticipantCount > 0) {
        callDuration(active)
    } else null
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val edgeInset = with(LocalDensity.current) { OliveSpace.md.toPx() }
    val source = rememberOliveInteraction()
    DraggableInside(
        // Starts near the end edge, clear of the page title and the controls at the bottom.
        start = { area, child ->
            val startX = if (rtl) edgeInset else (area.width - child.width - edgeInset)
            Offset(startX.coerceAtLeast(0f), (area.height - child.height) / 2f)
        },
    ) { drag ->
        Surface(
            onClick = onOpen,
            interactionSource = source,
            modifier = drag
                .olivePress(source)
                .widthIn(max = 240.dp)
                .heightIn(min = 56.dp)
                .semantics {
                    contentDescription = label
                    role = Role.Button
                }
                .testTag("minimized_voice_call"),
            shape = OlivePill,
            color = CallBackground,
            contentColor = Color.White,
            border = BorderStroke(1.dp, CallPalette.Hairline),
            shadowElevation = 6.dp,
        ) {
            Row(
                Modifier.padding(start = OliveSpace.sm, top = OliveSpace.sm, end = OliveSpace.lg, bottom = OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                Box(Modifier.size(40.dp).background(CallGreen, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f, fill = false)) {
                    Text(
                        label,
                        Modifier.clearAndSetSemantics { },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (duration != null) Text(
                        duration,
                        color = Color.White.copy(alpha = .86f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

/**
 * Shows one call bubble in the conversation timeline, coloured like the rest of the chat.
 *
 * @param canJoin Whether can join.
 * @param onJoin Called when join is triggered.
 */
@Composable
internal fun CallHistoryRow(
    call: VoipCall,
    canJoin: Boolean = false,
    onJoin: () -> Unit = {},
) {
    val label = stringResource(
        when (call.status) {
            VoipCallStatus.MISSED -> R.string.ui_missed_call
            VoipCallStatus.DECLINED -> R.string.ui_call_declined
            VoipCallStatus.ENDED -> R.string.ui_call_ended
            VoipCallStatus.ACTIVE -> R.string.ui_call_in_progress
        }
    )
    val active = call.status == VoipCallStatus.ACTIVE
    val unanswered = call.status == VoipCallStatus.MISSED || call.status == VoipCallStatus.DECLINED
    val joinable = active && canJoin
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val scheme = MaterialTheme.colorScheme
    val cardShape = MaterialTheme.shapes.large
    val source = rememberOliveInteraction()
    val badgeColor = if (unanswered) scheme.errorContainer else OliveTint.Olive.soft
    val badgeIconTint = if (unanswered) scheme.error else OliveTint.Olive.solid
    val join: @Composable () -> Unit = {
        FilledTonalButton(
            onClick = onJoin,
            modifier = Modifier.heightIn(min = 48.dp).testTag("join_call_${call.callId}"),
        ) {
            Text(stringResource(R.string.ui_join_call), fontWeight = FontWeight.SemiBold)
        }
    }
    Surface(
        color = ElevatedPaper,
        contentColor = scheme.onSurface,
        border = if (active) BorderStroke(1.5.dp, scheme.primary) else null,
        shape = cardShape,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = OliveSpace.xl)
            .oliveLayer(OliveLevel.Card, cardShape, rim = !active)
            .then(if (joinable) Modifier.olivePress(source) else Modifier)
            .testTag("call_history_${call.callId}")
            .then(
                if (joinable) Modifier.clickable(
                    interactionSource = source,
                    indication = LocalIndication.current,
                    onClick = onJoin,
                ) else Modifier,
            ),
    ) {
        Row(
            Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(OliveSpace.chapter).background(badgeColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    when {
                        call.status == VoipCallStatus.MISSED -> Icons.AutoMirrored.Outlined.CallMissed
                        call.media == VoipMedia.VIDEO -> Icons.Outlined.Videocam
                        else -> Icons.Outlined.Call
                    },
                    contentDescription = null,
                    tint = badgeIconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                val timestamp = call.endedAt.takeIf { it > 0 } ?: call.createdAt
                if (timestamp > 0) Text(
                    DateTimeFormatter.ofPattern("MMM d, HH:mm")
                        .withZone(ZoneId.systemDefault())
                        .format(Instant.ofEpochMilli(timestamp)),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
                if (joinable && stacked) join()
            }
            if (joinable && !stacked) join()
        }
    }
}

@Composable
internal fun ActiveCallLayout(
    name: String, status: String, detail: String?, failed: Boolean, isGroupCall: Boolean,
    connected: Boolean, reaching: Boolean, wide: Boolean, videoVisible: Boolean,
    quickExitRoom: Dp, onMinimize: () -> Unit, toggles: @Composable () -> Unit, finish: @Composable () -> Unit,
    controlsModifier: Modifier = Modifier, onTopHeight: (Int) -> Unit = {}, onBottomHeight: (Int) -> Unit = {},
    people: @Composable () -> Unit = {},
) {
    CallColumn {
        val identity: @Composable ColumnScope.(Dp) -> Unit = { avatar ->
            CallIdentity(
                name = name,
                status = status,
                avatar = avatar,
                detail = detail,
                isError = failed,
                isGroup = isGroupCall,
                connected = connected,
                pulsing = reaching,
            )
            people()
        }
        if (wide && !videoVisible) Row(
            Modifier.weight(1f).fillMaxWidth().padding(end = quickExitRoom),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            MinimizeCall(onMinimize)
            CallStage(Modifier.weight(1f).fillMaxHeight(), identity)
            // Balances the minimize button, so the name stays in the middle.
            Spacer(Modifier.width(48.dp))
        } else {
            CallTopBar(
                title = name.takeIf { videoVisible },
                status = status,
                detail = detail,
                isError = failed,
                onMinimize = onMinimize,
                modifier = Modifier.padding(end = quickExitRoom).onSizeChanged { onTopHeight(it.height) },
            )
            if (videoVisible) Spacer(Modifier.weight(1f)) else CallStage(Modifier.weight(1f), identity)
        }
        // The red button gets its room first. The other controls scroll if large text needs more.
        if (wide) Row(
            controlsModifier.fillMaxWidth().onSizeChanged { onBottomHeight(it.height) },
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(
                Modifier.weight(1f)
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * .45f).dp)
                    .verticalScroll(rememberScrollState()),
            ) { toggles() }
            finish()
        } else Column(
            controlsModifier.fillMaxWidth().onSizeChanged { onBottomHeight(it.height) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { toggles() }
            Spacer(Modifier.height(OliveSpace.lg))
            finish()
        }
    }
}
