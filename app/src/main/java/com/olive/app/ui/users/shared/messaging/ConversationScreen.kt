// All safe app roles, shows messages, attachments, and chat actions.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFilledIconButton as FilledIconButton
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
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
 * The open chat: header, grouped timeline and composer. Bubbles cap at 320dp and sent bubbles use OliveGreen.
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
                    item.value.body.contains(messageSearch.trim(), ignoreCase = true))
            }
    }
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
            SafetyDocumentViewer(document, file) {
                file.delete()
                openedMedia = null
            }
            if (exit != null) FloatingQuickExit(exit, Modifier.align(Alignment.BottomEnd).padding(12.dp))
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
                        border = BorderStroke(0.5.dp, OliveHairline),
                        modifier = actionModifier.testTag("request_admin_help"),
                    ) { Text(stringResource(R.string.request_admin_help)) }
                    OutlinedButton(
                        onClick = { session.messages.closeSupportChat(active.id) },
                        enabled = session.staffSupport.saving == 0,
                        border = BorderStroke(0.5.dp, OliveHairline),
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
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            Column(Modifier.weight(1f).fillMaxWidth().imePadding()) {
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
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = OliveTrack,
                            unfocusedContainerColor = OliveTrack,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = OliveHairline,
                        ),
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
                StaffHandoverBar(session, active, Modifier.layout { measurable, constraints ->
                    val half = if (constraints.hasBoundedHeight) constraints.maxHeight / 2 else constraints.maxHeight
                    val bar = measurable.measure(
                        constraints.copy(minHeight = 0, maxHeight = maxOf(half, 0)),
                    )
                    layout(bar.width, bar.height) { bar.place(0, 0) }
                })
                if (active.closedAt == 0L) ConversationComposer(
                    session, active, currentUid, callState, draft,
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
 * Shows the first-use hint under Quick Exit. The hint points up at the button in the header corner.
 *
 * @param session The active session, which remembers whether the first-use hint was shown.
 */
@Composable
private fun ChatQuickExitHint(session: SessionViewModel) {
    val uiText = rememberResourceText()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Popup(
        alignment = Alignment.TopEnd,
        // Starts just below the 56dp button it explains.
        offset = IntOffset(0, with(LocalDensity.current) { 64.dp.roundToPx() }),
        onDismissRequest = session.messages::dismissChatQuickExitHint,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
    ) {
        val hintColors = com.olive.app.ui.users.shared.walkthrough.walkthroughCoachmarkColors(
            MaterialTheme.colorScheme, com.olive.app.ui.shared.LocalOliveDark.current,
        )
        Surface(
            shape = MaterialTheme.shapes.large,
            color = hintColors.container,
            contentColor = hintColors.content,
            shadowElevation = 14.dp,
            border = BorderStroke(1.dp, hintColors.outline),
            modifier = Modifier.widthIn(min = 280.dp, max = 340.dp)
                .testTag("chat_quick_exit_hint").semantics {
                    paneTitle = uiText(R.string.ui_quick_exit_moved_here)
                }) {
            Column(
                Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        uiText(R.string.ui_quick_exit_moved_here),
                        fontSize = 20.sp,
                        lineHeight = 25.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = hintColors.content,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        Icons.Outlined.NorthEast,
                        null,
                        tint = hintColors.content,
                        modifier = Modifier.size(30.dp).graphicsLayer { scaleX = if (rtl) -1f else 1f }
                    )
                }
                Text(
                    uiText(R.string.ui_while_you_are_in_a_chat_use_exit_in_the_top_right_corner),
                    fontSize = 16.sp, lineHeight = 22.sp, color = hintColors.content
                )
                Button(
                    onClick = session.messages::dismissChatQuickExitHint,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = hintColors.action,
                        contentColor = hintColors.onAction
                    ),
                    modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)
                        .testTag("dismiss_chat_quick_exit_hint")
                ) {
                    Text(uiText(R.string.ui_okay), fontSize = 16.sp)
                }
            }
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
    val titleTaps = remember { MutableInteractionSource() }
    // Opening a chat focuses its title for screen readers. Only keyboard users need to see that focus.
    val titleIndication = LocalIndication.current
        .takeIf { LocalInputModeManager.current.inputMode == InputMode.Keyboard }
    FlowRow(
        Modifier.fillMaxWidth().background(ElevatedPaper)
            .then(if (LocalPrivateFrame.current) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)) else Modifier)
            .heightIn(min = 72.dp)
            .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.End,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            Modifier.weight(1f).widthIn(min = 160.dp).align(Alignment.CenterVertically),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBack) IconButton(
                onClick = session.messages::closeConversation,
                modifier = Modifier.testTag("messages_conversation_back")
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiText(R.string.all_conversations))
            } else Spacer(Modifier.width(12.dp))
            OliveAvatar(title, size = 40.dp, symbol = conversationSymbol(active))
            Column(
                Modifier.weight(1f).padding(start = 10.dp).heightIn(min = 48.dp)
                    .focusProperties { canFocus = true }.focusRequester(focus)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(interactionSource = titleTaps, indication = titleIndication, onClick = onOpenInfo)
                    .testTag("open_chat_info")
                    .semantics { contentDescription = uiText(R.string.chat_open_info) },
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() })
                Text(
                    if (active.type == "SUPPORT") {
                        stringResource(R.string.support_conversation)
                    } else {
                        pluralStringResource(R.plurals.chat_header_member_count, active.participantIds.size, active.participantIds.size)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Muted,
                )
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
            }
        }
        Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
            if (showCall) ConversationCallButtons(session, active, currentUid, enabled = callState == VoipSessionState.Idle)
            IconButton(
                onClick = onSearch,
                modifier = Modifier.testTag("chat_search_toggle"),
            ) {
                Icon(Icons.Outlined.Search, uiText(R.string.chat_search_messages))
            }
            if (exit != null) ChatQuickExitButton(session, exit)
        }
    }
}

/**
 * Quick Exit in the top corner of the chat header, with the first-use hint anchored beneath it.
 *
 * @param session The active session, which remembers whether the first-use hint was shown.
 * @param exit Leaves the private area at once.
 */
@Composable
private fun ChatQuickExitButton(session: SessionViewModel, exit: () -> Unit) {
    Box {
        FloatingQuickExit(exit, Modifier.padding(start = 4.dp), compact = true)
        if (session.messages.chatQuickExitHintVisible && session.screen == SessionScreen.Safe && !session.privacyBlackout) {
            ChatQuickExitHint(session)
        }
    }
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
    draft: String, canAttachMedia: Boolean, withMicrophonePermission: (() -> Unit) -> Unit,
    onDraftChange: (String) -> Unit, onAttach: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().oliveGlass(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))) {
        val navPad = if (LocalPrivateFrame.current) Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) else Modifier
        val composer: @Composable (Boolean, (@Composable () -> Unit)?) -> Unit = { voiceOpen, mic ->
            Row(
                Modifier.fillMaxWidth().then(navPad).padding(horizontal = OliveSpace.sm, vertical = OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                if (canAttachMedia) {
                    IconButton(
                        onClick = onAttach,
                        enabled = !voiceOpen && !session.messages.busy,
                        modifier = Modifier.size(48.dp).testTag("attach_private_entry"),
                    ) {
                        Icon(
                            Icons.Outlined.AttachFile,
                            stringResource(R.string.attach_secure_entry),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Box(Modifier.weight(1f)) {
                    OutlinedTextField(
                        draft,
                        { if (it.length <= 2_000) onDraftChange(it) },
                        placeholder = { Text(stringResource(R.string.message), color = Muted) },
                        modifier = Modifier.fillMaxWidth().testTag("message_body")
                            .keepVisibleWhileTyping(),
                        readOnly = voiceOpen,
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = ElevatedPaper,
                            unfocusedContainerColor = ElevatedPaper,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = OliveOutline,
                        ),
                        trailingIcon = if (mic != null) { { Spacer(Modifier.size(48.dp)) } } else null,
                    )
                    if (mic != null) Box(
                        Modifier.matchParentSize(),
                        contentAlignment = Alignment.CenterEnd,
                    ) { mic() }
                }
                FilledIconButton(
                    onClick = { session.messages.sendMessage(draft) { onDraftChange("") } },
                    enabled = !voiceOpen && draft.isNotBlank() && !session.messages.busy &&
                        (active.type != "SUPPORT" || active.participantIds.size >= 2),
                    modifier = Modifier.size(48.dp).testTag("send_message"),
                ) { Icon(Icons.AutoMirrored.Outlined.Send, stringResource(R.string.send)) }
            }
        }
        if (!session.localMode && !session.privacyBlackout && callState == VoipSessionState.Idle) {
            key(currentUid, active.id) {
                VoiceMessageComposer(
                    enabled = session.preparingVoiceConversationId == null && !session.messages.busy &&
                        active.participantIds.size >= 2,
                    withMicrophonePermission = withMicrophonePermission,
                    onSend = session::sendVoiceMessage,
                    content = composer,
                )
            }
        } else composer(false, null)
    }
}
