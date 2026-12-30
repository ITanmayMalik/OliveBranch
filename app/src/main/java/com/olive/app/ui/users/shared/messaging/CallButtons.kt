// The call start button and the one permission flow every voice and video call goes through.
package com.olive.app.ui.users.shared.messaging

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import com.olive.app.R
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.shared.oliveLayer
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
        // A call may be answered on the app lock, which only Safe Contacts can see with calls.
        permissions.onAnswered(session.screen in setOf(SessionScreen.Safe, SessionScreen.Locked) && valid()) {
            session.calls.report(uiText(R.string.ui_microphone_permission_required))
        }
    }
    DisposableEffect(permissions) { onDispose { permissions.release() } }
    SideEffect { permissions.launch = { launcher.launch(it) } }
    if (permissions.explaining) AlertDialog(
        onDismissRequest = permissions::cancel,
        shape = oliveBlockShape(),
        containerColor = ElevatedPaper,
        iconContentColor = MaterialTheme.colorScheme.primary,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        icon = {
            Icon(
                if (permissions.explainingVideo) Icons.Outlined.Videocam else Icons.Outlined.Mic,
                null,
                Modifier.size(28.dp),
            )
        },
        text = {
            Text(
                stringResource(
                    if (permissions.explainingVideo) R.string.call_permissions_why
                    else R.string.ui_microphone_permission_required
                ),
                style = MaterialTheme.typography.bodyLarge,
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
 * Shows one call button for a chat that is allowed to call. Tapping it asks voice or video.
 *
 * @param session Active session that owns the call controls.
 * @param conversation Chat whose other members are called.
 * @param currentUid Signed in person starting the call.
 * @param enabled Whether the button responds. It also waits while another call is open.
 * @param modifier Modifier applied to the button and its menu.
 */
@Composable
internal fun ConversationCallButtons(
    session: SessionViewModel,
    conversation: ChatConversation,
    currentUid: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    // Availability is checked on choice, so the button stays visible and explains why a call cannot start.
    if (!canCallFromConversation(session.accountRole, conversation, currentUid, featureAvailable = true)) return
    val callState by session.calls.state.collectAsState()
    val permissions = rememberCallPermissions(session)
    val ready = enabled && callState == VoipSessionState.Idle
    val unavailableMessage = stringResource(R.string.fb_errchat_call_unavailable)
    val start: (Boolean) -> Unit = { video ->
        if (!session.calls.available) {
            // Nothing is started and no permission is asked when calling is unavailable.
            session.calls.report(unavailableMessage)
        } else permissions.request(video) { cameraAllowed ->
            session.calls.start(conversation, currentUid, session.accountRole, video = cameraAllowed)
            if (video && !cameraAllowed) session.calls.reportCameraDenied()
        }
    }
    var choosing by remember(conversation.id) { mutableStateOf(false) }
    val tint = if (ready) OliveTint.Olive.solid else MaterialTheme.colorScheme.onSurfaceVariant
    val fill = if (ready) OliveTint.Olive.soft else RaisedPaper
    val edge = if (ready) MaterialTheme.colorScheme.primary.copy(alpha = .28f) else OliveHairline
    // One call button. The person picks voice or video before anything starts.
    Box(modifier) {
        OliveIconButton(
            onClick = { choosing = true },
            enabled = ready,
            modifier = Modifier
                .padding(end = OliveSpace.xs)
                .size(48.dp)
                .then(if (ready) Modifier.oliveLayer(OliveLevel.Group, CircleShape, rim = false) else Modifier)
                .clip(CircleShape)
                .background(fill)
                .border(1.dp, edge, CircleShape)
                .testTag("start_call"),
        ) {
            Icon(Icons.Outlined.Call, stringResource(R.string.chat_call), Modifier.size(24.dp), tint = tint)
        }
        DropdownMenu(
            expanded = choosing && ready,
            onDismissRequest = { choosing = false },
            shape = MaterialTheme.shapes.large,
            containerColor = ElevatedPaper,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, OliveHairline),
            properties = PopupProperties(focusable = true, securePolicy = SecureFlagPolicy.SecureOn),
        ) {
            listOf(false, true).forEach { video ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(if (video) R.string.chat_call_video else R.string.chat_call_voice),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            if (video) Icons.Outlined.Videocam else Icons.Outlined.Call,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    onClick = {
                        choosing = false
                        start(video)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(if (video) "start_video_call" else "start_voice_call"),
                )
            }
        }
    }
}
