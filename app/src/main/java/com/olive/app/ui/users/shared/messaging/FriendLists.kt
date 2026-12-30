// User and safe contact accounts, shows friend search results, requests, and saved friends.
package com.olive.app.ui.users.shared.messaging

import com.olive.app.data.messaging.inviteClaimFailure
import androidx.compose.ui.platform.LocalContext
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.olive.app.ui.shared.OliveTextButton as TextButton
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.messaging.ConnectionPerson
import com.olive.app.data.messaging.DirectoryUser
import com.olive.app.data.messaging.Friend
import com.olive.app.data.messaging.FriendRequest
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.SessionMessages
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Keeps the four friend-related lists together while the parent screen handles chat lists.
 *
 * @receiver The lazy list scope that receives the item definitions.
 * @param session Shared session view model owning application state and actions.
 * @param onPendingExpandedChange Called when pending expanded change is triggered.
 * @param onOutgoingExpandedChange Called when outgoing expanded change is triggered.
 * @param onFriendsExpandedChange Called when friends expanded change is triggered.
 * @param onNoteTargets Called when note targets is triggered.
 */
internal fun LazyListScope.friendLists(
    session: SessionViewModel,
    pendingExpanded: Boolean,
    onPendingExpandedChange: (Boolean) -> Unit,
    outgoingExpanded: Boolean,
    onOutgoingExpandedChange: (Boolean) -> Unit,
    friendsExpanded: Boolean,
    onFriendsExpandedChange: (Boolean) -> Unit,
    onNoteTargets: (List<DirectoryUser>) -> Unit,
) {
    // Show incoming requests only when someone is waiting for an answer.
    if (session.messages.incomingFriendRequests.isNotEmpty()) {
        item {
            CollapsibleFriendHeader(
                label = stringResource(R.string.incoming_friend_requests),
                icon = Icons.Outlined.PersonAdd,
                expanded = pendingExpanded,
                count = session.messages.incomingFriendRequests.size,
                announcePolite = true,
                highlightCount = true,
                onClick = { onPendingExpandedChange(!pendingExpanded) },
            )
        }
        if (pendingExpanded) {
            items(session.messages.incomingFriendRequests, key = { "incoming-${it.id}" }) { request ->
                IncomingRequestRow(session, request)
            }
        }
    }

    item {
        CollapsibleFriendHeader(
            label = stringResource(R.string.outgoing_friend_requests),
            icon = Icons.Outlined.Schedule,
            expanded = outgoingExpanded,
            count = session.messages.outgoingFriendRequests.size,
            onClick = { onOutgoingExpandedChange(!outgoingExpanded) },
        )
    }
    // Expand or collapse the list of sent friend requests.
    if (outgoingExpanded) {
        if (session.messages.outgoingFriendRequests.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.no_outgoing_requests),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(start = OliveSpace.xl, bottom = OliveSpace.sm),
                )
            }
        }
        items(session.messages.outgoingFriendRequests, key = { "outgoing-${it.id}" }) { request ->
            OutgoingRequestRow(session, request)
        }
    }

    item {
        CollapsibleFriendHeader(
            label = stringResource(R.string.friends),
            icon = Icons.Outlined.Group,
            expanded = friendsExpanded,
            count = session.messages.friends.size,
            onClick = { onFriendsExpandedChange(!friendsExpanded) },
        )
    }
    // Expand or collapse the accepted-friends list.
    if (friendsExpanded) {
        if (session.messages.friends.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.no_friends_yet),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(start = OliveSpace.xl, bottom = OliveSpace.sm),
                )
            }
        }
        items(session.messages.friends, key = { "friend-${it.friendshipId}" }) { friend ->
            FriendRow(session, friend, onNoteTargets)
        }
    }
}

/** The Requests view: people waiting for an answer first, then the requests this account sent. */
internal fun LazyListScope.friendRequestLists(session: SessionViewModel) {
    val incoming = session.messages.incomingFriendRequests
    val outgoing = session.messages.outgoingFriendRequests
    if (incoming.isEmpty() && outgoing.isEmpty()) {
        item("requests_empty") {
            InboxEmptyBlock(
                icon = Icons.Outlined.PersonAdd,
                title = stringResource(R.string.inbox_rail_requests_empty_title),
                message = stringResource(R.string.inbox_rail_requests_empty_message),
                tint = OliveTint.Gold,
                modifier = Modifier.padding(bottom = OliveSpace.lg),
            )
        }
        return
    }
    if (incoming.isNotEmpty()) {
        item("requests_incoming_heading") { InboxHeading(stringResource(R.string.incoming_friend_requests)) }
        items(incoming, key = { "incoming-${it.id}" }) { request -> IncomingRequestRow(session, request) }
    }
    if (outgoing.isNotEmpty()) {
        item("requests_outgoing_heading") {
            InboxHeading(
                stringResource(R.string.outgoing_friend_requests),
                Modifier.padding(top = if (incoming.isEmpty()) 0.dp else OliveSpace.lg),
            )
        }
        items(outgoing, key = { "outgoing-${it.id}" }) { request -> OutgoingRequestRow(session, request) }
    }
}

/** Compact section toggle row for incoming requests, outgoing requests, and accepted friends. */
@Composable
private fun CollapsibleFriendHeader(
    label: String,
    icon: ImageVector,
    expanded: Boolean,
    count: Int,
    announcePolite: Boolean = false,
    highlightCount: Boolean = false,
    onClick: () -> Unit,
) {
    val description = stringResource(if (expanded) R.string.support_expanded else R.string.support_collapsed)
    OliveActionSurface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = ElevatedPaper,
        modifier = Modifier.fillMaxWidth()
            .semantics {
                stateDescription = description
                if (announcePolite) liveRegion = LiveRegionMode.Polite
            },
    ) {
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OliveIconBadge(icon, OliveTileColor.Leaf, OliveSpace.section, filled = highlightCount)
            Spacer(Modifier.width(OliveSpace.md))
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (count > 0) {
                Spacer(Modifier.width(OliveSpace.sm))
                if (highlightCount) InboxCount(count) else OliveChip(count.toString())
            }
            Icon(
                if (expanded) Icons.Outlined.KeyboardArrowDown
                else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.padding(start = OliveSpace.sm).size(OliveSpace.xl),
            )
        }
    }
}

/**
 * Shows one username result and the friend action currently allowed.
 *
 * @receiver The lazy list item scope that renders this row.
 * @param session Shared session view model owning application state and actions.
 */
@Composable
private fun LazyItemScope.IncomingRequestRow(session: SessionViewModel, request: FriendRequest) {
    OliveCard(
        modifier = Modifier.animateItem().fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            FriendIdentity(
                request.senderUsername,
                caption = stringResource(R.string.inbox_rail_request_caption),
                highlighted = true,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Button(
                    onClick = { session.messages.acceptFriendRequest(request) },
                    enabled = !session.messages.busy,
                    modifier = Modifier.testTag("accept_friend_" + request.id),
                ) { Text(stringResource(R.string.accept)) }
                OutlinedButton(
                    onClick = { session.messages.declineFriendRequest(request) },
                    enabled = !session.messages.busy,
                    modifier = Modifier.testTag("decline_friend_" + request.id),
                ) { Text(stringResource(R.string.decline)) }
            }
        }
    }
}

/** Avatar and username shown at the start of friend rows. */
@Composable
private fun FriendIdentity(
    username: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    highlighted: Boolean = false,
    uid: String? = null,
) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        ChatAvatar(null, uid, 48.dp) { InboxShapeAvatar(username, size = 48.dp, solid = highlighted) }
        Column(Modifier.weight(1f, fill = false)) {
            Text(username, style = MaterialTheme.typography.titleMedium)
            if (caption != null) Text(caption, style = MaterialTheme.typography.bodyMedium, color = Muted)
        }
    }
}

/**
 * Shows a sent friend request and lets the user cancel it.
 *
 * @receiver The lazy list item scope that renders this row.
 * @param session Shared session view model owning application state and actions.
 */
@Composable
private fun LazyItemScope.OutgoingRequestRow(session: SessionViewModel, request: FriendRequest) {
    OliveCard(
        modifier = Modifier.animateItem().fillMaxWidth().animateContentSize(),
    ) {
        // The button drops under the name when large text leaves no room beside it.
        FlowRow(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FriendIdentity(request.recipientUsername, Modifier.align(Alignment.CenterVertically))
            OutlinedButton(
                onClick = { session.messages.cancelFriendRequest(request) },
                enabled = !session.messages.busy,
                modifier = Modifier.testTag("cancel_friend_" + request.id),
            ) { Text(stringResource(R.string.cancel_request)) }
        }
    }
}

/**
 * Shared safe app friend lists shows this friend row view so the user can view its details and use its actions.
 *
 * @receiver The lazy list item scope that renders this row.
 * @param session Shared session view model owning application state and actions.
 * @param friend Friend relationship record.
 * @param onNoteTargets Called when note targets is triggered.
 */
@Composable
private fun LazyItemScope.FriendRow(
    session: SessionViewModel,
    friend: Friend,
    onNoteTargets: (List<DirectoryUser>) -> Unit,
) {
    val messageLabel = stringResource(R.string.message)
    val shape = MaterialTheme.shapes.large
    val rowSource = rememberOliveInteraction()
    // The friend row is one raised rounded card, with the note button inside it.
    Row(
        Modifier.animateItem().fillMaxWidth()
            .oliveLayer(OliveLevel.Card, shape)
            .clip(shape)
            .background(ElevatedPaper),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f)
                .olivePress(rowSource, enabled = !session.messages.busy, depth = .018f)
                .clip(shape)
                .clickable(
                    interactionSource = rowSource,
                    indication = LocalIndication.current,
                    enabled = !session.messages.busy,
                    onClickLabel = messageLabel,
                    role = Role.Button,
                ) {
                    session.messages.startConversation(friend)
                }
                .testTag("friend_" + friend.uid)
                .heightIn(min = 64.dp).padding(OliveSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            FriendIdentity(friend.username, Modifier.weight(1f), uid = friend.uid)
            // Enlarged names need this width, and the whole row already opens the chat.
            if (LocalDensity.current.fontScale < LARGE_TEXT_SCALE) OliveChip(messageLabel)
        }
        OliveIconButton(onClick = { onNoteTargets(listOf(DirectoryUser(friend.uid, friend.username))) }) {
            Icon(
                Icons.Outlined.EditNote,
                stringResource(R.string.inbox_rail_note_for, friend.username),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        if (session.runtime.connections.available) OliveIconButton(
            onClick = { session.runtime.connections.choosing = ConnectionPerson(friend.uid, friend.username) },
            modifier = Modifier.testTag("connection_menu_" + friend.uid),
        ) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.connection_menu, friend.username)) }
    }
}

@Composable
internal fun AddSomeoneSheet(session: SessionViewModel, onDismiss: () -> Unit) {
    AddSomeoneSheet(session, onDismiss, touring = LocalWalkthroughDirective.current != null)
}

@Composable
private fun AddSomeoneSheet(session: SessionViewModel, onDismiss: () -> Unit, touring: Boolean) {
    var sharing by remember { mutableStateOf(false) }
    val uid = session.coverAccountId.orEmpty()
    val invites = session.runtime.messaging.friendInvites
    // Opening Add shows intent, so the code is usually ready before Invite is tapped.
    LaunchedEffect(uid, session.localMode, touring) { if (!touring && !session.localMode) invites.prepare(uid) }
    InviteSheet(
        target = if (touring) "friend_invite_code_popup" else null,
        title = stringResource(if (sharing) R.string.friend_invite else R.string.inbox_add_someone),
        onDismiss = onDismiss,
    ) {
        if (sharing) {
            FriendInviteContent(
                uid,
                createInvite = { refresh -> invites.get(uid, refresh) },
                observeUnavailable = { code, onUnavailable ->
                    session.messages.observeFriendInviteUnavailable(uid, code, onUnavailable)
                },
                modifier = Modifier.weight(1f, fill = false),
                cachedInvite = if (touring) null else invites.cached(uid),
                sample = touring,
            )
            TextButton(onClick = { sharing = false }) { Text(stringResource(R.string.back)) }
        } else {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                if (session.localMode) OliveNotice(stringResource(R.string.inbox_offline), icon = Icons.Outlined.CloudOff)
                Button(
                    onClick = { sharing = true },
                    enabled = !session.localMode,
                    modifier = Modifier.fillMaxWidth().testTag("friend_invite").walkthroughTarget("friend_invite"),
                ) {
                    Icon(Icons.Outlined.PersonAdd, null, Modifier.size(24.dp))
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.friend_invite))
                }
                InviteCodeEntry(
                    messages = session.messages,
                    enabled = !session.localMode,
                    accountUid = session.coverAccountId,
                    inSheet = true,
                    sideBySide = true,
                    sample = touring,
                    onConnected = { session.messages.ensureMessagingObservation() },
                )
                TextButton(
                    onClick = onDismiss,
                    shape = OlivePill,
                    colors = ButtonDefaults.textButtonColors(contentColor = OliveTint.Gold.solid),
                    modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(min = 160.dp)
                        .testTag("add_someone_done"),
                ) { Text(stringResource(R.string.friend_invite_done)) }
            }
        }
    }
}

@Composable
internal fun WalkthroughInviteClaim(session: SessionViewModel, onDismiss: () -> Unit) {
    AddSomeoneSheet(session, onDismiss, touring = true)
}

/**
 * Lets the signed-in account claim an invite code.
 *
 * @param sideBySide Keeps the button beside the field inside a sheet, without a heading above them.
 */
@Composable
internal fun InviteCodeEntry(
    messages: SessionMessages,
    enabled: Boolean = true,
    accountUid: String? = null,
    inSheet: Boolean = false,
    sideBySide: Boolean = false,
    sample: Boolean = false,
    onConnected: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val stacked = (inSheet && !sideBySide) || LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val focus = remember { FocusRequester() }
    var code by remember(accountUid) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var fieldError by remember { mutableStateOf<Int?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var connected by remember { mutableStateOf<String?>(null) }
    var shakeAttempt by remember { mutableIntStateOf(0) }
    val fieldMessage = fieldError?.let { stringResource(it) }
    val effectiveShake = rememberFieldErrorShakeTrigger(fieldMessage, shakeAttempt)

    fun submit() {
        if (sample) return
        // A code that cannot be real is stopped here, so it does not use up a try on the server.
        if (!isInviteCode(code)) {
            fieldError = if (code.isBlank()) R.string.inbox_invite_required else R.string.messages_v4_code_incomplete
            shakeAttempt += 1
            focus.requestFocusSafely()
            return
        }
        busy = true
        actionError = null
        connected = null
        scope.launch {
            try {
                connected = messages.claimFriendInvite(accountUid, code)
                code = ""
                onConnected()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                actionError = context.inviteClaimFailure(error)
            } finally {
                busy = false
            }
        }
    }
    val content: @Composable () -> Unit = {
        Column(
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            modifier = Modifier.fillMaxWidth().walkthroughTarget("friend_invite_code_card"),
        ) {
            if (!sideBySide) Text(
                stringResource(if (inSheet) R.string.inbox_invite_prompt else R.string.friend_invite_question),
                style = MaterialTheme.typography.titleSmall,
            )
            val inputField: @Composable (Modifier) -> Unit = { fieldMod ->
                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = cleanInviteCode(it).take(32)
                        fieldError = null
                    },
                    label = { Text(stringResource(R.string.friend_invite_code)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                    visualTransformation = InviteCodeGrouping,
                    // Codes mix letters and digits and capitals matter, so nothing may be changed while typing.
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                    ),
                    enabled = enabled && !busy,
                    isError = fieldMessage != null,
                    supportingText = fieldMessage?.let { text ->
                        { AccessibleMessage(text, color = MaterialTheme.colorScheme.error) }
                    },
                    colors = oliveTextFieldColors(),
                    modifier = fieldMod.testTag("friend_invite_code")
                        .focusRequester(focus).oliveErrorShake(effectiveShake).keepVisibleWhileTyping(),
                )
            }
            val actionButton: @Composable () -> Unit = {
                val claim = Modifier.testTag("friend_invite_claim")
                val canSubmit = enabled && !busy
                val label: @Composable RowScope.() -> Unit = {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(OliveSpace.lg), strokeWidth = 2.dp)
                        Spacer(Modifier.width(OliveSpace.sm))
                    }
                    Text(stringResource(if (busy) R.string.friend_invite_connecting else R.string.friend_invite_connect))
                }
                if (sideBySide) OutlinedButton(::submit, modifier = claim, enabled = canSubmit, content = label)
                else Button(::submit, modifier = claim, enabled = canSubmit, content = label)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (stacked || maxWidth < 320.dp) Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    inputField(Modifier.fillMaxWidth())
                    actionButton()
                } else Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    inputField(Modifier.weight(1f))
                    actionButton()
                }
            }
            connected?.let {
                AccessibleMessage(
                    stringResource(R.string.friend_invite_connected, it),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            actionError?.let { InboxFailure(it, onDismiss = { actionError = null }) }
        }
    }
    if (inSheet) content()
    else OliveCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(OliveSpace.md)) { content() }
    }
}
