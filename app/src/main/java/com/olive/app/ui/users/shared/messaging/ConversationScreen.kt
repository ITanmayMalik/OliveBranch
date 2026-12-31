// All safe app roles, shows messages, attachments, and chat actions.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.FilledIconButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.core.content.ContextCompat
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.data.messaging.*
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.camera.AttachmentPicker
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.user.documents.SafetyDocumentViewer
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/**
 * The open chat: header, grouped timeline and composer. Bubbles cap at 320dp and sent bubbles use the olive primary.
 *
 * @param session Shared session view model owning application state and actions.
 * @param showBack Whether to show back.
 * @param exit Called to leave the chat pane.
 * @param modifier Compose modifier applied to the root layout.
 */
@Composable
internal fun ChatPane(
    session: SessionViewModel, currentUid: String, showBack: Boolean,
    exit: (() -> Unit)?, modifier: Modifier = Modifier
) {
    val uiText = rememberResourceText()
    val active = session.messages.activeConversation ?: return
    val callState by session.calls.state.collectAsState()
    // Eligibility only: the buttons stay visible and explain when calling is unavailable.
    val callEligible = canCallFromConversation(session.accountRole, active, currentUid, featureAvailable = true)
    val canAttachMedia = session.accountRole !in setOf(
        AccountRole.STAFF,
        AccountRole.ADMIN,
    )
    var draft by rememberSaveable(active.id) { mutableStateOf("") }
    var searching by remember(active.id) { mutableStateOf(false) }
    var messageSearch by remember(active.id) { mutableStateOf("") }
    val closeSearch = {
        searching = false
        messageSearch = ""
    }
    var latestIncomingId by remember(active.id) { mutableStateOf<String?>(null) }
    var observedIncoming by remember(active.id) { mutableStateOf(false) }
    var incomingAnnouncements by remember(active.id) { mutableIntStateOf(0) }
    val latestIncoming = session.messages.chatMessages.lastOrNull { it.senderUid != currentUid && !it.unsent }
    LaunchedEffect(latestIncoming?.id) {
        val incoming = latestIncoming ?: return@LaunchedEffect
        if (observedIncoming && latestIncomingId != incoming.id) incomingAnnouncements++
        observedIncoming = true
        latestIncomingId = incoming.id
    }
    var showAttachmentPicker by rememberSaveable(active.id) { mutableStateOf(false) }
    var showChatInfo by rememberSaveable(active.id) { mutableStateOf(false) }
    var openedMedia by remember { mutableStateOf<Pair<SafetyDocument, File>?>(null) }
    val chatHeaderFocus = rememberEntryFocus(active.id, ready = !session.messages.loadingConversation)
    val listState = rememberLazyListState()
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    val keyboardVisible = imeBottom > 0
    val context = LocalContext.current
    val callHistory = session.calls.historyFor(active.id, session.accountRole)
    var membershipEvents by remember(active.id, currentUid) { mutableStateOf(emptyList<ChatMembershipEvent>()) }
    DisposableEffect(active.id, currentUid) {
        val subscription = session.messages.observeMembershipEvents(active.id) { membershipEvents = it }
        onDispose { subscription?.close() }
    }
    val timeline = remember(session.messages.chatMessages, callHistory, membershipEvents, messageSearch) {
        (session.messages.chatMessages.map(ConversationTimelineItem::Message) +
            callHistory.map(ConversationTimelineItem::Call) +
            membershipEvents.map(ConversationTimelineItem::Membership))
            .sortedWith(compareBy(ConversationTimelineItem::timestamp, ConversationTimelineItem::key))
            .filter { item ->
                messageSearch.isBlank() || (item is ConversationTimelineItem.Message && !item.value.unsent &&
                    parseReply(item.value.body).text.contains(messageSearch.trim(), ignoreCase = true))
            }
    }
    var replyToId by rememberSaveable(active.id) { mutableStateOf("") }
    val replyTarget = session.messages.chatMessages.firstOrNull { it.id == replyToId && !it.unsent }
        ?.takeIf { active.closedAt == 0L }
    var readState by remember(active.id, currentUid) { mutableStateOf(emptyMap<String, Long>()) }
    DisposableEffect(active.id, currentUid) {
        val subscription = session.messages.observeReadState(active.id) { readState = it }
        onDispose { subscription?.close() }
    }
    // Seen only while the chat itself is in front of the person.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val seen = lifecycle.isAtLeast(Lifecycle.State.RESUMED) && !session.privacyBlackout && !showChatInfo &&
        openedMedia == null && !session.messages.loadingConversation
    LaunchedEffect(active.id, latestIncoming?.id, latestIncoming?.sentAt, seen) {
        val incoming = latestIncoming ?: return@LaunchedEffect
        if (seen) session.messages.markSeen(active.id, incoming.sentAt)
    }
    FollowSharingForRequests(session, currentUid)
    var permissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val microphonePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        session.endCallPermissionRequest()
        val action = permissionAction
        permissionAction = null
        if (session.screen == SessionScreen.Safe &&
            session.messages.activeConversation?.id == active.id
        ) {
            if (granted) action?.invoke()
            else session.calls.report(uiText(R.string.ui_microphone_permission_required))
        }
    }
    // A chat closed while Android is asking never gets the answer, so the lock on leaving must work again.
    DisposableEffect(Unit) {
        onDispose { if (permissionAction != null) session.endCallPermissionRequest() }
    }
    val withMicrophonePermission: (() -> Unit) -> Unit = { action ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) action() else {
            permissionAction = action
        }
    }
    if (permissionAction != null && !session.callPermissionRequestOpen) {
        AlertDialog(
            onDismissRequest = { permissionAction = null },
            text = { Text(uiText(R.string.ui_microphone_permission_required)) },
            confirmButton = {
                TextButton(onClick = {
                    session.beginCallPermissionRequest()
                    microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text(uiText(R.string.next)) }
            },
            dismissButton = {
                TextButton(onClick = { permissionAction = null }) { Text(uiText(R.string.cancel)) }
            },
        )
    }
    LaunchedEffect(currentUid, session.coverUsername, session.localMode) {
        session.documents.load(currentUid, session.coverUsername, session.localMode)
    }
    LaunchedEffect(timeline.lastOrNull()?.key, session.messages.chatMessages.lastOrNull()?.body) {
        if (timeline.isNotEmpty() && messageSearch.isBlank()) listState.animateScrollToItem(timeline.lastIndex)
    }
    // Keep the newest message visible when the chat grows.
    LaunchedEffect(keyboardVisible) {
        if (keyboardVisible && timeline.isNotEmpty()) {
            delay(120.milliseconds)
            listState.animateScrollToItem(timeline.lastIndex)
        }
    }
    openedMedia?.let { (document, file) ->
        Box(modifier.background(ChatPageBackground).windowInsetsPadding(WindowInsets.safeDrawing)) {
            // The viewer's bars keep this width free, so nothing sits under Quick Exit.
            CompositionLocalProvider(
                LocalTopEndReserve provides if (exit != null) 72.dp else LocalTopEndReserve.current,
            ) {
                SafetyDocumentViewer(document, file) {
                    file.delete()
                    openedMedia = null
                }
            }
            if (exit != null) FloatingQuickExit(
                exit, Modifier.align(Alignment.TopEnd).padding(horizontal = 12.dp, vertical = 2.dp), compact = true,
            )
        }
        return
    }
    Box(modifier.background(ChatPageBackground)) {
        val conversationAccessibility = if (showChatInfo) Modifier.semantics { hideFromAccessibility() } else Modifier
        Column(Modifier.fillMaxSize().then(conversationAccessibility)) {
            ConversationHeader(
                session, active, currentUid, chatHeaderFocus,
                showBack = showBack,
                showCall = callEligible,
                callState = callState,
                exit = exit,
                onOpenInfo = { showChatInfo = true },
                onSearch = { if (searching) closeSearch() else searching = true },
            )
            HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
            if (session.accountRole in setOf(AccountRole.STAFF, AccountRole.ADMIN) &&
                active.type == "SUPPORT" && active.closedAt == 0L) {
                val showAdminHelp = session.accountRole == AccountRole.STAFF && active.adminUid.isBlank()
                val actions: @Composable (Modifier) -> Unit = { actionModifier ->
                    if (showAdminHelp) OutlinedButton(
                        onClick = { session.messages.requestAdminHelp(active.id) },
                        enabled = session.staffSupport.saving == 0,
                        modifier = actionModifier.testTag("request_admin_help"),
                    ) { Text(stringResource(R.string.request_admin_help)) }
                    OutlinedButton(
                        onClick = { session.messages.closeSupportChat(active.id) },
                        enabled = session.staffSupport.saving == 0,
                        modifier = actionModifier.testTag("close_support_chat"),
                    ) { Text(stringResource(R.string.support_close_chat)) }
                }
                val actionsPadding = Modifier.fillMaxWidth()
                    .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm)
                // Side by side would truncate the labels once text is enlarged.
                if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) Column(
                    actionsPadding, verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) { actions(Modifier.fillMaxWidth()) }
                else Row(actionsPadding, horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    actions(Modifier.weight(1f))
                }
            }
            session.staffSupport.error?.let { message ->
                Text(
                    stringResource(message),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs),
                )
            }
            Column(Modifier.weight(1f).fillMaxWidth().imePadding()) {
                listOfNotNull(
                    R.string.chat_keys_changed_warning.takeIf { session.messages.chatKeyWarning },
                    R.string.chat_new_device_warning.takeIf { session.messages.chatDeviceWarning },
                ).forEach { warning ->
                    Text(
                        uiText(warning),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer)
                            .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs),
                    )
                }
                if (incomingAnnouncements > 0) {
                    AccessibleMessage(
                        uiText(R.string.chat_incoming_announcement, incomingAnnouncements),
                        showText = false,
                    )
                }
                if (searching) {
                    OutlinedTextField(
                        value = messageSearch,
                        onValueChange = { messageSearch = it.take(120) },
                        label = { Text(uiText(R.string.chat_search_messages)) },
                        singleLine = true,
                        shape = OlivePill,
                        colors = oliveTextFieldColors(),
                        leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Muted) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                        trailingIcon = {
                            IconButton(onClick = closeSearch) {
                                Icon(Icons.Outlined.Close, uiText(R.string.clear_search))
                            }
                        },
                    )
                }
                ConversationTimeline(
                    session, active, currentUid, listState, timeline,
                    formerStaff = formerStaffUids(membershipEvents),
                    hasSearch = messageSearch.isNotBlank(),
                    callState = callState,
                    withMicrophonePermission = withMicrophonePermission,
                    modifier = Modifier.weight(1f),
                    readUpTo = readState.filterKeys { it != currentUid }.values.maxOrNull() ?: 0L,
                    onReply = if (active.closedAt == 0L) { { message -> replyToId = message.id } } else null,
                ) { document, file -> openedMedia = document to file }
                val transfers = session.media
                val pendingVoice = transfers?.uploads?.firstOrNull {
                    it.ownerUid == currentUid && it.voiceConversationId == active.id
                }
                if (pendingVoice != null) {
                    VoiceMessageUploadStatus(pendingVoice) { transfers.retryUpload(pendingVoice.jobId) }
                } else if (session.preparingVoiceConversationId == active.id) {
                    VoiceMessageUploadStatus()
                }
                Status(session)
                // At most half of the room left, so the message box below always stays on screen.
                val halfHeight = Modifier.layout { measurable, constraints ->
                    val half = if (constraints.hasBoundedHeight) constraints.maxHeight / 2 else constraints.maxHeight
                    val bar = measurable.measure(
                        constraints.copy(minHeight = 0, maxHeight = maxOf(half, 0)),
                    )
                    layout(bar.width, bar.height) { bar.place(0, 0) }
                }
                StaffHandoverBar(session, active, halfHeight)
                if (active.ownerUid == currentUid && !keyboardVisible) StaffWaitNotice(
                    session,
                    unansweredSince(active, session.messages.chatMessages.map { it.senderUid to it.sentAt }),
                    halfHeight.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                    scrolls = true,
                )
                val header = replyTarget?.let { target ->
                    val label = quoteLabel(target)
                    ReplyBanner(
                        author = if (target.senderUid == currentUid) stringResource(R.string.chat_you)
                            else timelineSenderName(
                                active, formerStaffUids(membershipEvents), currentUid, session.accountRole,
                                target.senderUid, session.knownName(target.senderUid, target.senderUsername), uiText,
                            ),
                        quote = label,
                    ) { replyToId = "" }
                    replyHeader(target.id, label)
                }.orEmpty()
                if (active.closedAt == 0L) ConversationComposer(
                    session, active, currentUid, callState, draft,
                    replyHeader = header,
                    onReplySent = { replyToId = "" },
                    canAttachMedia = canAttachMedia,
                    withMicrophonePermission = withMicrophonePermission,
                    onDraftChange = { draft = it },
                    onAttach = { showAttachmentPicker = true },
                )
            }
        }
        if (showAttachmentPicker && canAttachMedia) {
            AttachmentPicker(session) { showAttachmentPicker = false }
        }
        if (showChatInfo) ChatInfoDialog(
            session = session,
            currentUid = currentUid,
            onClose = { showChatInfo = false },
            onOpenMedia = { document, file -> showChatInfo = false; openedMedia = document to file },
        )
        session.calls.message?.takeIf {
            callEligible && callState == VoipSessionState.Idle
        }?.let { message ->
            AlertDialog(
                onDismissRequest = session.calls::clearMessage,
                title = { Text(stringResource(R.string.ui_voice_call)) },
                text = { Text(message) },
                confirmButton = {
                    TextButton(onClick = session.calls::clearMessage) { Text(stringResource(R.string.ui_okay)) }
                },
            )
        }
    }
}

/**
 * Displays the chat identity and its call, back, and search actions. Actions wrap to a
 * second line when the name would otherwise be squeezed, including at large font sizes.
 *
 * @param session The active session supplying the role and chat actions.
 * @param active The chat displayed in the header.
 * @param currentUid The account viewing the chat.
 * @param focus The focus requester used when the chat opens.
 * @param showBack Whether to show the back button.
 * @param showCall Whether this chat can show call buttons.
 * @param callState The current voice call state, which disables the call buttons while a call is open.
 * @param exit Leaves the private area. Only the User role gets it, so other roles pass null.
 * @param onOpenInfo Opens the chat details.
 * @param onSearch Toggles the message search field.
 */
@Composable
private fun ConversationHeader(
    session: SessionViewModel, active: ChatConversation, currentUid: String, focus: FocusRequester,
    showBack: Boolean, showCall: Boolean, callState: VoipSessionState, exit: (() -> Unit)?,
    onOpenInfo: () -> Unit, onSearch: () -> Unit,
) {
    val uiText = rememberResourceText()
    val title = conversationTitle(active, currentUid, session.accountRole, uiText)
    ConversationHeaderContent(
        title = title,
        subtitle = if (active.type == "SUPPORT") {
            stringResource(R.string.support_conversation)
        } else {
            pluralStringResource(R.plurals.chat_header_member_count, active.participantIds.size, active.participantIds.size)
        },
        focus = focus, showBack = showBack, exit = exit,
        onBack = session.messages::closeConversation, onOpenInfo = onOpenInfo, onSearch = onSearch,
        avatar = {
            ChatAvatar(active, pictureUid(active, currentUid), OliveSpace.chapter) {
                OliveAvatar(title, size = OliveSpace.chapter, symbol = conversationSymbol(active))
            }
        },
        calls = {
            if (showCall) ConversationCallButtons(session, active, currentUid, enabled = callState == VoipSessionState.Idle)
        },
        badge = {
            if (active.type == "SUPPORT" && session.accountRole in setOf(
                    AccountRole.STAFF,
                    AccountRole.ADMIN,
                )
            ) OliveChip(
                text = stringResource(
                    when (active.supportTag) {
                        SUPPORT_TAG_PLAN_CONSULT -> R.string.support_filter_plan_consults
                        SUPPORT_TAG_NEEDS_ADMIN -> R.string.support_filter_needs_admin
                        else -> R.string.support_filter_support
                    },
                ),
                tint = when (active.supportTag) {
                    SUPPORT_TAG_NEEDS_ADMIN -> OliveTileColor.Rose
                    SUPPORT_TAG_PLAN_CONSULT -> OliveTileColor.Teal
                    else -> OliveTileColor.Sky
                },
                modifier = Modifier.padding(top = 2.dp),
            )
        },
    )
}

@Composable
internal fun ConversationHeaderContent(
    title: String, subtitle: String, focus: FocusRequester, showBack: Boolean, exit: (() -> Unit)?,
    onBack: () -> Unit, onOpenInfo: () -> Unit, onSearch: () -> Unit,
    avatar: @Composable () -> Unit, calls: @Composable () -> Unit, badge: @Composable () -> Unit = {},
    example: Boolean = false,
) {
    val uiText = rememberResourceText()
    val titleTaps = remember { MutableInteractionSource() }
    // Opening a chat focuses its title for screen readers. Only keyboard users need to see that focus.
    val titleIndication = LocalIndication.current
        .takeIf { LocalInputModeManager.current.inputMode == InputMode.Keyboard }
    Row(
        Modifier.fillMaxWidth().background(ElevatedPaper)
            .then(if (LocalPrivateFrame.current) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)) else Modifier)
            .heightIn(min = 72.dp)
            .padding(
                start = 4.dp,
                // The chat draws its own Quick Exit. Without one, room is left for the frame's button.
                end = 8.dp + if (exit == null) LocalTopEndReserve.current else 0.dp,
                top = 8.dp, bottom = 8.dp,
            ),
    ) {
        // Only the title and chat actions may wrap, so Quick Exit always stays in the top corner.
        val actions: @Composable (Modifier) -> Unit = { modifier ->
            FlowRow(
                modifier.heightIn(min = 56.dp),
                horizontalArrangement = Arrangement.End,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    Modifier.weight(1f).widthIn(min = 160.dp).align(Alignment.CenterVertically),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showBack) IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("messages_conversation_back")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiText(R.string.all_conversations))
                    } else Spacer(Modifier.width(OliveSpace.md))
                    avatar()
                    Column(
                        Modifier.weight(1f).padding(start = OliveSpace.sm).heightIn(min = 48.dp)
                            .focusProperties { canFocus = !example }.focusRequester(focus)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(
                                interactionSource = titleTaps,
                                indication = titleIndication,
                                onClickLabel = uiText(R.string.chat_open_info),
                                role = Role.Button,
                                onClick = onOpenInfo,
                            )
                            .testTag("open_chat_info"),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() })
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                        badge()
                    }
                }
                Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
                    calls()
                    IconButton(
                        onClick = onSearch,
                        modifier = Modifier.testTag("chat_search_toggle"),
                    ) {
                        Icon(Icons.Outlined.Search, uiText(R.string.chat_search_messages), Modifier.size(OliveSpace.xl))
                    }
                }
            }
        }
        if (example) DemoLayer(Modifier.weight(1f).walkthroughTarget("demo_chat_header"), subtitle) {
            actions(Modifier.fillMaxWidth())
        } else actions(Modifier.weight(1f))
        if (exit != null) ChatQuickExitButton(exit)
    }
}

/**
 * Quick Exit in the top corner of the chat header.
 *
 * @param exit Leaves the private area at once.
 */
@Composable
private fun ChatQuickExitButton(exit: () -> Unit) {
    FloatingQuickExit(exit, Modifier.padding(start = 4.dp), compact = true)
}

/**
 * Shows the text composer and its attachment and voice controls.
 *
 * @param session The active session supplying message actions and privacy state.
 * @param active The open chat.
 * @param currentUid The account authoring the message.
 * @param callState The current voice call state.
 * @param draft The unsent text owned by the conversation screen.
 * @param canAttachMedia Whether the current account can attach files.
 * @param withMicrophonePermission Runs recording actions after microphone access is available.
 * @param onDraftChange Updates the draft in the conversation screen.
 * @param onAttach Opens the attachment picker.
 */
@Composable
private fun ConversationComposer(
    session: SessionViewModel, active: ChatConversation, currentUid: String, callState: VoipSessionState,
    draft: String, replyHeader: String, onReplySent: () -> Unit, canAttachMedia: Boolean, withMicrophonePermission: (() -> Unit) -> Unit,
    onDraftChange: (String) -> Unit, onAttach: () -> Unit,
) {
    // A clean row on the page: one pill field and a round send button, no glass or shadow.
    Box(Modifier.fillMaxWidth().background(ChatPageBackground)) {
        val composer: @Composable (Boolean, (@Composable () -> Unit)?) -> Unit = { voiceOpen, mic ->
            ConversationComposerContent(
                draft, replyHeader, canAttachMedia, voiceOpen, mic, session.messages.loadingConversation,
                onDraftChange, onAttach,
                onSend = {
                    val body = if (replyHeader.isEmpty()) draft else
                        replyHeader + draft.trim().take(MAX_MESSAGE_LENGTH - replyHeader.length)
                    session.messages.sendMessage(body) {
                        onDraftChange("")
                        onReplySent()
                    }
                },
            )
        }
        if (!session.localMode && !session.privacyBlackout && callState == VoipSessionState.Idle) {
            key(currentUid, active.id) {
                VoiceMessageComposer(
                    enabled = session.preparingVoiceConversationId == null && active.participantIds.size >= 2,
                    withMicrophonePermission = withMicrophonePermission,
                    onSend = session::sendVoiceMessage,
                    content = composer,
                )
            }
        // Offline or during a call nothing can be recorded, but the mic stays in its place, switched off.
        } else composer(false) { VoiceMessageButtonUnavailable() }
    }
}

@Composable
internal fun ConversationComposerContent(
    draft: String, replyHeader: String, canAttachMedia: Boolean, voiceOpen: Boolean,
    mic: (@Composable () -> Unit)?, loading: Boolean, onDraftChange: (String) -> Unit,
    onAttach: () -> Unit, onSend: () -> Unit, example: Boolean = false,
) {
    val navPad = if (LocalPrivateFrame.current) Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) else Modifier
    Row(
        Modifier.fillMaxWidth().then(navPad).padding(horizontal = OliveSpace.sm, vertical = OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        // Plain buttons while off, so a loading chat never shows stacked grey circles.
        if (canAttachMedia) {
            IconButton(
                onClick = onAttach,
                enabled = !voiceOpen,
                modifier = Modifier.size(48.dp).then(
                    if (voiceOpen) Modifier else Modifier.oliveLayer(OliveLevel.Group, CircleShape)
                        .background(ElevatedPaper, CircleShape),
                ).testTag("attach_private_entry"),
            ) {
                Icon(
                    Icons.Outlined.AttachFile,
                    stringResource(R.string.attach_secure_entry),
                    Modifier.size(OliveSpace.xl),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Box(Modifier.weight(1f)) {
            OutlinedTextField(
                draft,
                { if (it.length <= MAX_MESSAGE_LENGTH - replyHeader.length) onDraftChange(it) },
                placeholder = { Text(stringResource(R.string.message), color = Muted) },
                modifier = Modifier.fillMaxWidth().testTag("message_body")
                    .then(if (example) Modifier else Modifier.keepVisibleWhileTyping()),
                readOnly = voiceOpen || example,
                maxLines = 4,
                shape = OlivePill,
                colors = oliveTextFieldColors(),
                trailingIcon = if (mic != null) { { Spacer(Modifier.size(48.dp)) } } else null,
            )
            if (mic != null) Box(
                Modifier.matchParentSize(),
                contentAlignment = Alignment.CenterEnd,
            ) { mic() }
        }
        // Ready as soon as there is text. A chat without its key yet keeps the message queued.
        val ready = !voiceOpen && draft.isNotBlank()
        val sendSource = rememberOliveInteraction()
        val motion = rememberMessagingMotion()
        val morph by animateFloatAsState(
            if (ready) 1f else 0f,
            if (motion) spring(dampingRatio = .55f, stiffness = 500f) else snap(),
            label = "Send button",
        )
        val fill by animateColorAsState(
            when {
                ready -> MaterialTheme.colorScheme.primary
                loading -> Color.Transparent
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
            if (motion) tween(200) else snap(),
            label = "Send colour",
        )
        val ink = if (ready) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
        FilledIconButton(
            onClick = onSend,
            enabled = ready,
            interactionSource = sendSource,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = fill,
                contentColor = ink,
                disabledContainerColor = fill,
                disabledContentColor = ink,
            ),
            modifier = Modifier.size(48.dp)
                .olivePress(sendSource, ready, depth = .08f)
                .then(if (ready) Modifier.oliveLayer(OliveLevel.Group, CircleShape) else Modifier)
                .testTag("send_message"),
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.Send, stringResource(R.string.send),
                Modifier.size(OliveSpace.xl).graphicsLayer {
                    scaleX = .8f + .2f * morph
                    scaleY = scaleX
                    rotationZ = -35f * (1f - morph)
                },
                tint = LocalContentColor.current,
            )
        }
    }
}
