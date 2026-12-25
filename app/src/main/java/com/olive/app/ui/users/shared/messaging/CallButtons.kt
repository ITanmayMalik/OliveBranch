// Call start buttons and the one permission flow every voice and video call goes through.
package com.olive.app.ui.users.shared.messaging

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.olive.app.R
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.canCallFromConversation

/** One call action waiting for Android to answer a permission question. */
private class PendingCallAction(val video: Boolean, val run: (cameraAllowed: Boolean) -> Unit)

/**
 * Runs call actions once the microphone, and for video the camera, may be used.
 * Without the microphone nothing runs. Without the camera the action runs as audio only.
 */
@Stable
internal class CallPermissions(private val context: Context, private val session: SessionViewModel) {
    private var pending by mutableStateOf<PendingCallAction?>(null)
    private var asking = false
    internal var launch: (Array<String>) -> Unit = {}

    /** True while the short explanation should be shown before Android's microphone question. */
    internal val explaining: Boolean
        get() = pending != null && !session.callPermissionRequestOpen
    internal val explainingVideo: Boolean get() = pending?.video == true

    /**
     * Runs a call action now, or after the person has answered the missing permission questions.
     *
     * @param video Whether the person chose video, which is the only time the camera is asked for.
     * @param action Receives whether the camera may be used.
     */
    fun request(video: Boolean, action: (cameraAllowed: Boolean) -> Unit) {
        if (session.callPermissionRequestOpen) return
        val microphone = allowed(Manifest.permission.RECORD_AUDIO)
        if (microphone && (!video || allowed(Manifest.permission.CAMERA))) {
            action(video)
            return
        }
        pending = PendingCallAction(video, action)
        // Tapping a video control already explains a camera question, so it can open directly.
        if (microphone) askAndroid()
    }

    /** Forgets the waiting action, for example on Quick Exit. */
    fun cancel() {
        pending = null
    }

    /** Opens Android's permission question for whatever the waiting action still needs. */
    internal fun askAndroid() {
        val action = pending ?: return
        val missing = listOfNotNull(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA.takeIf { action.video },
        ).filterNot(::allowed)
        asking = true
        session.beginCallPermissionRequest()
        launch(missing.toTypedArray())
    }

    /**
     * Continues the waiting action after Android closes its question.
     *
     * @param stillValid False when the person has left the screen that asked.
     * @param onMicrophoneDenied Called instead of the action when there is no microphone access.
     */
    internal fun onAnswered(stillValid: Boolean, onMicrophoneDenied: () -> Unit) {
        asking = false
        session.endCallPermissionRequest()
        val action = pending
        pending = null
        if (action == null || !stillValid) return
        if (allowed(Manifest.permission.RECORD_AUDIO)) {
            action.run(action.video && allowed(Manifest.permission.CAMERA))
        } else onMicrophoneDenied()
    }

    /** Ends an open question when its screen goes away, so the app's lock on leaving works again. */
    internal fun release() {
        pending = null
        if (asking) session.endCallPermissionRequest()
        asking = false
    }

    /** Checks one permission as Android reports it right now. */
    private fun allowed(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

/**
 * Remembers the shared call permission flow, including its explanation dialog.
 *
 * @param session Active session that keeps the app open while Android's question is shown.
 * @param stillValid Checked after the answer, so a call never starts from a screen that was left.
 */
@Composable
internal fun rememberCallPermissions(
    session: SessionViewModel,
    stillValid: () -> Boolean = { true },
): CallPermissions {
    val context = LocalContext.current
    val uiText = rememberResourceText()
    val valid by rememberUpdatedState(stillValid)
    val permissions = remember(context, session) { CallPermissions(context, session) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissions.onAnswered(session.screen == SessionScreen.Safe && valid()) {
            session.calls.report(uiText(R.string.ui_microphone_permission_required))
        }
    }
    DisposableEffect(permissions) { onDispose { permissions.release() } }
    SideEffect { permissions.launch = { launcher.launch(it) } }
    if (permissions.explaining) AlertDialog(
        onDismissRequest = permissions::cancel,
        icon = {
            Icon(if (permissions.explainingVideo) Icons.Outlined.Videocam else Icons.Outlined.Mic, null)
        },
        text = {
            Text(
                stringResource(
                    if (permissions.explainingVideo) R.string.call_permissions_why
                    else R.string.ui_microphone_permission_required
                )
            )
        },
        confirmButton = {
            OliveButton(onClick = permissions::askAndroid) { Text(stringResource(R.string.next)) }
        },
        dismissButton = {
            OliveTextButton(onClick = permissions::cancel) { Text(stringResource(R.string.cancel)) }
        },
    )
    return permissions
}

/**
 * Shows the voice and video call buttons for a chat that is allowed to call.
 *
 * @param session Active session that owns the call controls.
 * @param conversation Chat whose other members are called.
 * @param currentUid Signed in person starting the call.
 * @param enabled Whether the buttons respond. They also wait while another call is open.
 * @param modifier Modifier applied to the button row.
 */
@Composable
internal fun ConversationCallButtons(
    session: SessionViewModel,
    conversation: ChatConversation,
    currentUid: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    // Availability is checked on tap, so the buttons stay visible and explain why a call cannot start.
    if (!canCallFromConversation(session.accountRole, conversation, currentUid, featureAvailable = true)) return
    val callState by session.calls.state.collectAsState()
    val permissions = rememberCallPermissions(session)
    val ready = enabled && callState == VoipSessionState.Idle
    val unavailableMessage = stringResource(R.string.ui_calls_unavailable_right_now)
    val start: (Boolean) -> Unit = { video ->
        if (!session.calls.available) {
            // Nothing is started and no permission is asked when calling is unavailable.
            session.calls.report(unavailableMessage)
        } else permissions.request(video) { cameraAllowed ->
            session.calls.start(conversation, currentUid, session.accountRole, video = cameraAllowed)
            if (video && !cameraAllowed) session.calls.reportCameraDenied()
        }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        CallActionButton(
            onClick = { start(false) },
            enabled = ready,
            tag = "start_voice_call",
            icon = Icons.Outlined.Call,
            label = stringResource(R.string.ui_start_voice_call),
        )
        CallActionButton(
            onClick = { start(true) },
            enabled = ready,
            tag = "start_video_call",
            icon = Icons.Outlined.Videocam,
            label = stringResource(R.string.call_start_video),
        )
    }
}

/**
 * A white call button with a green outline that matches the other chat actions.
 *
 * @param onClick Runs when the person taps the button.
 * @param enabled Whether the button responds to taps.
 * @param tag Test tag for the button.
 * @param icon Icon drawn inside the button.
 * @param label Accessibility label for the icon.
 */
@Composable
private fun CallActionButton(
    onClick: () -> Unit,
    enabled: Boolean,
    tag: String,
    icon: ImageVector,
    label: String,
) {
    val tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    OliveIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.padding(end = 4.dp)
            .clip(CircleShape)
            .background(ElevatedPaper)
            .border(1.5.dp, tint, CircleShape)
            .testTag(tag),
    ) {
        Icon(icon, label, Modifier.size(26.dp), tint = tint)
    }
}
