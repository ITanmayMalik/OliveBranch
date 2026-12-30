// The card for a location request in a chat, and the question before one is sent.
package com.olive.app.ui.users.shared.messaging

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.location.ServerClock
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.messaging.Friend
import com.olive.app.data.messaging.directFriend
import com.olive.app.data.messaging.locationRequestBody
import com.olive.app.data.messaging.openLocationRequest
import com.olive.app.data.messaging.withoutRequestMark
import com.olive.app.location.AlwaysLocationSharing
import com.olive.app.location.AlwaysStatus
import com.olive.app.location.LiveLocationController
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveSheetQuickExit
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.dashboard.LocalLocationPermissionRequest
import com.olive.app.ui.users.user.location.AlwaysShareDialog
import com.olive.app.ui.users.user.location.LocationMapConfiguration
import com.olive.app.ui.users.user.location.ShareDurationDialog
import com.olive.app.ui.users.user.location.turnedOn
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** What the card offers the person who was asked. */
internal enum class LocationRequestState { OPEN, STARTING, ALREADY_SHARING, ANSWERED, CLOSED }

/** Answers stay in this phone's private files. The person who asked can never see or work out one of them. */
internal object LocationRequestAnswers {
    private const val PREFS = "olive_location_requests"
    private const val KEPT = 100

    fun answered(context: Context, uid: String, messageId: String) = messageId in read(context, uid)

    fun remember(context: Context, uid: String, messageId: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            putString(uid, (read(context, uid) - messageId + messageId).takeLast(KEPT).joinToString("\n"))
        }

    private fun read(context: Context, uid: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(uid, null).orEmpty().split("\n").filter(String::isNotBlank)
}

/** Follows who already gets the location, while a chat with someone who asked for it is open. */
@Composable
internal fun FollowSharingForRequests(session: SessionViewModel, currentUid: String) {
    val chat = session.messages.activeConversation ?: return
    val friend = directFriend(chat, session.messages.friends, currentUid) ?: return
    if (session.accountRole != AccountRole.USER || session.localMode ||
        openLocationRequest(session.messages.chatMessages, friend.uid, ServerClock.now()) == null
    ) return
    val configuration = requestConfiguration(session, currentUid, friend) ?: return
    val viewer = remember { Any() }
    val always = session.locationMap.always
    LaunchedEffect(currentUid, friend.uid) { always.open(viewer, configuration) }
    DisposableEffect(always) { onDispose { always.close(viewer) } }
}

@Composable
private fun requestConfiguration(session: SessionViewModel, uid: String, friend: Friend): LocationMapConfiguration? {
    val profile = session.profile ?: return null
    return LocationMapConfiguration(
        AccountIdentity(uid, session.coverUsername), profile, listOf(friend), session.localMode,
        stringResource(R.string.you), stringResource(R.string.your_saved_location),
    )
}

/**
 * Shows a request to the person who sent it, to the user who was asked, or as plain text to anyone else.
 *
 * @param inWindow Whether the choice of time is drawn in the current window.
 */
@Composable
internal fun LocationRequestMessage(chat: ChatMessage, session: SessionViewModel, mine: Boolean, inWindow: Boolean = false) {
    if (mine) {
        SentLocationRequest { session.navigation.openSafePage(SafePage.Location) }
        return
    }
    val uid = session.coverAccountId
    val friend = session.messages.activeConversation?.let { directFriend(it, session.messages.friends, uid.orEmpty()) }
        ?.takeIf { it.uid == chat.senderUid }
    val configuration = if (uid == null || friend == null || session.accountRole != AccountRole.USER || session.localMode) null
        else requestConfiguration(session, uid, friend)
    if (uid == null || friend == null || configuration == null) {
        Text(withoutRequestMark(chat.body), style = MaterialTheme.typography.bodyLarge)
        return
    }
    val context = LocalContext.current
    val always = session.locationMap.always
    val share = always.shares.firstOrNull { it.contactUid == friend.uid }
    var answered by remember(chat.id) { mutableStateOf(LocationRequestAnswers.answered(context, uid, chat.id)) }
    var now by remember { mutableStateOf(ServerClock.now()) }
    // A request can become too old while it is on the screen.
    LaunchedEffect(chat.id) { while (true) { now = ServerClock.now(); delay(15.seconds) } }
    val inTimedShare = LiveLocationController.active(context) && friend.uid in LiveLocationController.selected(context)
    fun stillOpen() = openLocationRequest(session.messages.chatMessages, friend.uid, ServerClock.now())?.id == chat.id
    val state = when {
        always.working == friend.uid -> LocationRequestState.STARTING
        // A share left behind by a silent other phone does not count as sharing now.
        inTimedShare || (share?.turnedOn == true && share.status != AlwaysStatus.ELSEWHERE) -> LocationRequestState.ALREADY_SHARING
        share?.status == AlwaysStatus.ELSEWHERE &&
            now - share.updatedAt < AlwaysLocationSharing.SILENCE_MILLIS -> LocationRequestState.ALREADY_SHARING
        answered -> LocationRequestState.ANSWERED
        openLocationRequest(session.messages.chatMessages, friend.uid, now)?.id == chat.id -> LocationRequestState.OPEN
        else -> LocationRequestState.CLOSED
    }
    val requestPermission = LocalLocationPermissionRequest.current
    val permissionError = stringResource(R.string.location_permission_required)
    val startError = stringResource(R.string.location_start_failed)
    val name = configuration.profile.contacts.firstOrNull { it.linkedUid == friend.uid }?.name?.takeIf(String::isNotBlank)
        ?: friend.username
    ReceivedLocationRequest(
        name, state, always.error,
        onShare = { durationMillis ->
            // Checked again at the tap, because the dialog can stay open for a long time.
            if (stillOpen()) always.turnOn(configuration, friend, requestPermission, permissionError, startError, durationMillis) {
                LocationRequestAnswers.remember(context, uid, chat.id)
                answered = true
            }
        },
        onNotNow = {
            LocationRequestAnswers.remember(context, uid, chat.id)
            answered = true
        },
        onOpenMap = { session.navigation.openSafePage(SafePage.Location) },
        inWindow = inWindow,
    )
}

/** Looks the same whether the other person ignores the request, declines it or has not seen it. */
@Composable
internal fun SentLocationRequest(onOpenMap: () -> Unit) = RequestColumn(Modifier.testTag("location_request_sent")) {
    Text(stringResource(R.string.location_request_sent), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.location_request_sent_body), style = MaterialTheme.typography.bodyMedium)
    OliveFilledTonalButton(onClick = onOpenMap, border = null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.open_location_map))
    }
}

/**
 * The request as the user sees it. Nothing here shares or sends anything without a tap.
 *
 * @param onShare Starts sharing for the given time, or without an end for zero.
 * @param onNotNow Closes the card on this phone only.
 * @param inWindow Whether the choice of time is drawn in the current window.
 */
@Composable
internal fun ReceivedLocationRequest(
    name: String, state: LocationRequestState, error: String?,
    onShare: (Long) -> Unit, onNotNow: () -> Unit, onOpenMap: () -> Unit, inWindow: Boolean = false,
) {
    var choosingTime by remember { mutableStateOf(false) }
    var askingAlways by remember { mutableStateOf(false) }
    RequestColumn(Modifier.testTag("location_request_received")) {
        Text(stringResource(R.string.location_request_title, name), style = MaterialTheme.typography.titleMedium)
        Text(
            when (state) {
                LocationRequestState.OPEN -> stringResource(R.string.location_request_body)
                LocationRequestState.STARTING -> stringResource(R.string.location_request_starting)
                LocationRequestState.ALREADY_SHARING -> stringResource(R.string.location_request_already, name)
                LocationRequestState.ANSWERED -> stringResource(R.string.location_request_answered)
                LocationRequestState.CLOSED -> stringResource(R.string.location_request_closed)
            },
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
        val wide = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        if (state == LocationRequestState.OPEN) {
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            // Equal weight for every answer, so none of them pushes the person.
            OliveFilledTonalButton(
                onClick = { choosingTime = true }, border = null, modifier = wide.testTag("location_request_timed"),
            ) { Text(stringResource(R.string.location_request_timed)) }
            OliveFilledTonalButton(
                onClick = { askingAlways = true }, border = null, modifier = wide.testTag("location_request_always"),
            ) { Text(stringResource(R.string.location_always_confirm)) }
            OliveFilledTonalButton(
                onClick = onNotNow, border = null, modifier = wide.testTag("location_request_not_now"),
            ) { Text(stringResource(R.string.location_request_not_now)) }
        } else if (state != LocationRequestState.STARTING) OliveFilledTonalButton(onClick = onOpenMap, border = null, modifier = wide) {
            Text(stringResource(R.string.open_location_map))
        }
    }
    if (choosingTime && state == LocationRequestState.OPEN) ShareDurationDialog(onDismiss = { choosingTime = false }, inWindow = inWindow) {
        choosingTime = false
        onShare(it)
    }
    if (askingAlways && state == LocationRequestState.OPEN) AlwaysShareDialog(name, onDismiss = { askingAlways = false }) {
        askingAlways = false
        onShare(0L)
    }
}

@Composable
private fun RequestColumn(modifier: Modifier, content: @Composable () -> Unit) =
    Column(modifier.padding(vertical = OliveSpace.xs), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) { content() }

/** The connected person who can be asked in the open chat, or null when this account cannot ask here. */
internal fun requestableFriend(session: SessionViewModel): Friend? {
    val uid = session.coverAccountId ?: return null
    if (session.accountRole != AccountRole.SAFE_CONTACT || session.localMode) return null
    return session.messages.activeConversation?.let { directFriend(it, session.messages.friends, uid) }
}

/** Explains what the other person sees before anything is sent. A second request waits until the first one is a day old. */
@Composable
internal fun LocationRequestDialog(session: SessionViewModel, friend: Friend, onDismiss: () -> Unit) {
    val open = openLocationRequest(session.messages.chatMessages, session.coverAccountId.orEmpty(), ServerClock.now()) != null
    val text = stringResource(R.string.location_request_message)
    LocationRequestDialog(friend.username, open, onDismiss) {
        onDismiss()
        session.messages.sendMessage(locationRequestBody(text))
    }
}

@Composable
internal fun LocationRequestDialog(name: String, alreadyOpen: Boolean, onDismiss: () -> Unit, onSend: () -> Unit) {
    val quickExit = LocalQuickExit.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = oliveBlockShape(),
        containerColor = RaisedPaper,
        title = { Text(stringResource(R.string.location_request_ask, name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                Text(stringResource(if (alreadyOpen) R.string.location_request_already_asked else R.string.location_request_ask_body))
                quickExit?.let { OliveSheetQuickExit(it) }
            }
        },
        confirmButton = {
            if (!alreadyOpen) OliveButton(onClick = onSend, modifier = Modifier.testTag("location_request_send")) {
                Text(stringResource(R.string.location_request_send))
            }
        },
        dismissButton = { OliveTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
