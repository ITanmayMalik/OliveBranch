// All safe app roles, shows the grouped message timeline with day separators.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.*
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.io.File
import kotlinx.coroutines.launch

/** One entry in the chat timeline, ordered by time. */
internal sealed interface ConversationTimelineItem {
    val key: String
    val timestamp: Long

    /** A sent or received message. */
    data class Message(val value: ChatMessage) : ConversationTimelineItem {
        override val key = "message-${value.id}"
        override val timestamp = value.sentAt
    }

    /** A voice or video call record. */
    data class Call(val value: VoipCall) : ConversationTimelineItem {
        override val key = "call-${value.callId}"
        override val timestamp = value.endedAt.takeIf { it > 0 } ?: value.createdAt
    }

    /** A change to who is in the chat. */
    data class Membership(val value: ChatMembershipEvent) : ConversationTimelineItem {
        override val key = "membership-${value.id}"
        override val timestamp = value.createdAt
    }
}

/** Messages this close together from one sender share a bubble group. */
private const val GROUP_GAP_MILLIS = 5 * 60 * 1000L

/** Whether [next] continues the bubble group that [first] belongs to. */
private fun continuesGroup(first: ConversationTimelineItem?, next: ConversationTimelineItem?): Boolean =
    first is ConversationTimelineItem.Message && next is ConversationTimelineItem.Message &&
        first.value.senderUid == next.value.senderUid &&
        next.timestamp - first.timestamp <= GROUP_GAP_MILLIS &&
        isSameChatDay(first.timestamp, next.timestamp)

/**
 * The name shown above a message. Former staff keep the anonymous staff label after a handover,
 * and a support sender who is no longer known gets a neutral label, never a username or uid.
 *
 * @param formerStaff Staff who were replaced in this chat.
 */
internal fun timelineSenderName(
    active: ChatConversation, formerStaff: Set<String>, currentUid: String, viewerRole: AccountRole,
    senderUid: String, senderUsername: String, text: ResourceText,
): String {
    val staffName = text(R.string.support_chat_name)
    val adminName = text(R.string.support_admin_chat_name)
    val neutralName = text(R.string.chat_former_member)
    if (active.isChatAdmin(senderUid)) return adminName
    if (senderUid in formerStaff) return staffName
    // Organization viewers already get "Friend" for anyone outside the organization.
    val unknown = active.type == "SUPPORT" && viewerRole !in setOf(AccountRole.STAFF, AccountRole.ADMIN) &&
        senderUid != currentUid && senderUid != active.staffUid && senderUid !in active.participantIds
    if (unknown) return neutralName
    return active.senderDisplayName(senderUid, senderUsername, viewerRole, staffName, adminName)
        .ifBlank { neutralName }
}

/**
 * Shows messages, membership changes and calls in timeline order, with a jump to the latest entry.
 *
 * @param session The active session supplying loading state and message actions.
 * @param active The chat displayed in the timeline.
 * @param currentUid The account viewing the messages.
 * @param listState The scroll state shared with the screen.
 * @param timeline The entries to display, including any search filter.
 * @param formerStaff Staff who were replaced in this chat.
 * @param hasSearch Whether a message search query is active.
 * @param callState The current voice call state.
 * @param withMicrophonePermission Runs an action after microphone access is available.
 * @param modifier The layout modifier for the timeline.
 * @param onOpenMedia Opens a document preview in the conversation.
 */
@Composable
internal fun ConversationTimeline(
    session: SessionViewModel, active: ChatConversation, currentUid: String, listState: LazyListState,
    timeline: List<ConversationTimelineItem>, formerStaff: Set<String>, hasSearch: Boolean,
    callState: VoipSessionState, withMicrophonePermission: (() -> Unit) -> Unit, modifier: Modifier,
    readUpTo: Long = 0L,
    onReply: ((ChatMessage) -> Unit)? = null,
    onOpenMedia: (SafetyDocument, File) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val awayFromLatest by remember(listState) { derivedStateOf { listState.canScrollForward } }
    // Only the newest message of your own says "Sent" or "Read".
    val latestOwnKey = timeline.lastOrNull {
        it is ConversationTimelineItem.Message && it.value.senderUid == currentUid
    }?.key
    val motion = rememberMessagingMotion()
    val arrivals = remember(active.id) { MessageArrivals() }
    remember(arrivals, timeline, session.messages.loadingConversation) {
        arrivals.update(timeline, session.messages.loadingConversation)
    }
    Box(modifier.fillMaxWidth()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            // Anything already typed shows at once instead of waiting behind the placeholder.
            if (session.messages.loadingConversation && session.messages.chatMessages.isEmpty()) {
                item { LoadingSkeleton(SkeletonLayout.Conversation, modifier = Modifier.fillMaxWidth().clearAndSetSemantics { }, rows = 3) }
                return@LazyColumn
            }
            if (timeline.isEmpty() && session.message == null) item {
                OliveEmptyState(
                    icon = Icons.Outlined.Forum,
                    title = stringResource(
                        if (!hasSearch) R.string.no_messages_yet_say_hello_when_you_are_ready
                        else R.string.chat_no_matching_messages
                    ),
                    message = stringResource(
                        if (!hasSearch) R.string.chat_empty_timeline_message
                        else R.string.chat_no_message_results_message
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            itemsIndexed(timeline, key = { _, it -> it.key }) { index, entry ->
                val previous = timeline.getOrNull(index - 1)
                val next = timeline.getOrNull(index + 1)
                val startsGroup = !continuesGroup(previous, entry)
                val newDay = entry.timestamp > 0 &&
                    (previous == null || !isSameChatDay(previous.timestamp, entry.timestamp))
                val fresh = remember(entry.key) { arrivals.claim(entry.key) }
                Column(Modifier.animateItem().fillMaxWidth().padding(top = if (startsGroup) OliveSpace.sm else 0.dp)) {
                    if (newDay) ChatDayMarker(entry.timestamp)
                    when (entry) {
                        is ConversationTimelineItem.Membership ->
                            MembershipLine(session, active, formerStaff, entry.value)
                        is ConversationTimelineItem.Call -> CallHistoryRow(
                            call = entry.value,
                            canJoin = callState == VoipSessionState.Idle && entry.value.canBeJoinedBy(currentUid),
                            onJoin = {
                                withMicrophonePermission {
                                    session.calls.joinActive(entry.value, currentUid, session.accountRole)
                                }
                            },
                        )
                        is ConversationTimelineItem.Message -> {
                            val chat = entry.value
                            val mine = chat.senderUid == currentUid
                            val uiText = rememberResourceText()
                            val reply = remember(chat.body) { parseReply(chat.body) }
                            val quoted = reply.replyToId.takeIf { it.isNotEmpty() }
                                ?.let { id -> session.messages.chatMessages.firstOrNull { it.id == id } }
                            val quote: (@Composable () -> Unit)? = if (chat.unsent || reply.quote.isEmpty()) null else {
                                {
                                    QuoteBlock(
                                        author = quoted?.let {
                                            if (it.senderUid == currentUid) stringResource(R.string.chat_you)
                                            else timelineSenderName(
                                                active, formerStaff, currentUid, session.accountRole,
                                                it.senderUid, session.knownName(it.senderUid, it.senderUsername), uiText,
                                            )
                                        },
                                        // An unsent message must not live on inside a reply to it.
                                        quote = when {
                                            quoted == null -> reply.quote
                                            quoted.unsent -> stringResource(R.string.message_unsent)
                                            else -> quoteLabel(quoted)
                                        },
                                    ) {
                                        val target = timeline.indexOfFirst { it.key == "message-${reply.replyToId}" }
                                        if (target >= 0) scope.launch { listState.animateScrollToItem(target) }
                                    }
                                }
                            }
                            val replyAction = if (onReply != null && !chat.unsent &&
                                chat.deliveryStatus == MessageDeliveryStatus.SENT
                            ) { { onReply(chat) } } else null
                            Box(Modifier.oliveMessageArrive(fresh, mine)) { SwipeToReply(chat.id, replyAction) {
                                MessageBubbleRow(
                                    session, chat, mine,
                                    sender = if (mine && !active.isChatAdmin(chat.senderUid)) session.coverUsername
                                        else timelineSenderName(
                                            active, formerStaff, currentUid, session.accountRole,
                                            chat.senderUid, session.knownName(chat.senderUid, chat.senderUsername), uiText,
                                        ),
                                    startsGroup = startsGroup,
                                    endsGroup = !continuesGroup(entry, next),
                                    latestOwn = entry.key == latestOwnKey,
                                    read = chat.sentAt <= readUpTo,
                                    currentUid = currentUid,
                                    canReact = active.closedAt == 0L && !session.localMode &&
                                        chat.deliveryStatus == MessageDeliveryStatus.SENT,
                                    shownBody = reply.text,
                                    quote = quote,
                                    onReply = replyAction,
                                    onOpenMedia = onOpenMedia,
                                )
                            } }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = awayFromLatest && timeline.isNotEmpty(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(OliveSpace.md),
            enter = if (motion) fadeIn(tween(180)) + scaleIn(spring(dampingRatio = .6f, stiffness = 500f), initialScale = .5f)
                else EnterTransition.None,
            exit = if (motion) fadeOut(tween(150)) + scaleOut(tween(150), targetScale = .5f) else ExitTransition.None,
        ) {
            OliveActionSurface(
                onClick = { scope.launch { listState.animateScrollToItem(timeline.lastIndex) } },
                shape = CircleShape,
                color = ElevatedPaper,
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp).testTag("chat_scroll_latest"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.chat_scroll_latest))
                }
            }
        }
    }
}

/** A quiet centred line describing a membership or staff shift change. */
@Composable
private fun MembershipLine(
    session: SessionViewModel, active: ChatConversation, formerStaff: Set<String>, event: ChatMembershipEvent,
) {
    val uiText = rememberResourceText()
    val label = when (event.action) {
        ChatMembershipAction.ADMIN_HELP_REQUESTED -> stringResource(R.string.chat_admin_help_requested)
        ChatMembershipAction.STAFF_CLOCKED_OUT -> stringResource(R.string.chat_staff_clocked_out)
        ChatMembershipAction.STAFF_RETURNED -> stringResource(R.string.chat_staff_returned)
        ChatMembershipAction.STAFF_REPLACED -> stringResource(R.string.chat_staff_replaced)
        ChatMembershipAction.ADDED, ChatMembershipAction.REMOVED -> {
            val added = event.action == ChatMembershipAction.ADDED
            val organizationViewer = session.accountRole in setOf(AccountRole.STAFF, AccountRole.ADMIN)
            if (active.type == "SUPPORT" && organizationViewer) {
                stringResource(
                    if (added) R.string.ticket_added_friend else R.string.ticket_removed_friend,
                    active.ticketNumber(),
                )
            } else {
                val staffName = uiText(R.string.support_chat_name)
                val adminName = uiText(R.string.support_admin_chat_name)
                val accountName = uiText(R.string.account)
                // Event names are kept for people who left, but former staff stay anonymous.
                fun name(uid: String, recorded: String) = if (uid in formerStaff) staffName
                    else active.senderDisplayName(
                        uid, session.knownName(uid, recorded).ifBlank { accountName }, session.accountRole, staffName, adminName,
                    )
                val actor = name(event.actorUid, event.actorName)
                val participant = name(event.participantUid, event.participantName)
                if (!added && event.actorUid == event.participantUid) {
                    stringResource(R.string.chat_member_left, participant)
                } else stringResource(
                    if (added) R.string.chat_member_added else R.string.chat_member_removed,
                    actor, participant,
                )
            }
        }
    }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = OlivePill,
            color = OliveTrack,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = OliveSpace.md, vertical = 4.dp),
            )
        }
    }
}

/**
 * One bubble with its sender name, time and delivery state. Press and hold a message for its actions.
 *
 * @param sender The already anonymized name of the author.
 * @param startsGroup Whether the sender name should be shown above.
 * @param endsGroup Whether this bubble carries the time and the pointed corner.
 * @param latestOwn Whether this is the newest message you sent.
 * @param read Whether someone else has opened it.
 * @param shownBody The typed text without any reply header.
 * @param quote The quoted message of a reply.
 */
@Composable
private fun MessageBubbleRow(
    session: SessionViewModel, chat: ChatMessage, mine: Boolean, sender: String,
    startsGroup: Boolean, endsGroup: Boolean, latestOwn: Boolean, read: Boolean, currentUid: String,
    canReact: Boolean, shownBody: String, quote: (@Composable () -> Unit)?, onReply: (() -> Unit)?,
    onOpenMedia: (SafetyDocument, File) -> Unit,
) {
    val uiText = rememberResourceText()
    var menuOpen by remember(chat.id) { mutableStateOf(false) }
    val actionable = !chat.unsent && chat.deliveryStatus == MessageDeliveryStatus.SENT
    val replyLabel = stringResource(R.string.chat_reply)
    val motion = rememberMessagingMotion()
    // The held bubble lifts a little while its menu is open.
    val lift by animateFloatAsState(
        if (menuOpen) 1.04f else 1f,
        if (motion) spring(dampingRatio = .6f, stiffness = 500f) else snap(),
        label = "Held bubble",
    )
    val firstReactions = remember(chat.id) { chat.reactions.values.toSet() }
    val wasPending = remember(chat.id) { chat.deliveryStatus != MessageDeliveryStatus.SENT }
    val senderDescription = stringResource(R.string.chat_attachment_sender, sender)
    ChatBubble(
        mine, sender, startsGroup, endsGroup,
        modifier = Modifier.semantics {
            if (onReply != null) customActions = listOf(CustomAccessibilityAction(replyLabel) { onReply(); true })
        },
        lift = lift, menuOpen = menuOpen,
        interaction = { shape ->
            if (actionable) Modifier.heightIn(min = 48.dp).clip(shape)
                .oliveHold(uiText(R.string.a11y_message_actions)) { menuOpen = true }
                .semantics(mergeDescendants = !chat.body.startsWith("SHARED_") && !isLocationRequest(chat.body)) { stateDescription = senderDescription } else Modifier
        },
        picture = {
            // Pictures that have loaded show beside the name. Staff and admins never load any.
            if (chat.senderUid in ChatPictures.byUid) ChatAvatar(null, chat.senderUid, OliveSpace.xl) {}
        },
        menu = {
            if (actionable) MessageActionsMenu(
                menuOpen, chat, chat.reactions[currentUid], onDismiss = { menuOpen = false },
                onReply = onReply,
                onReact = if (canReact) { { session.messages.react(chat.id, it) } } else null,
                onUnsend = if (mine) { { session.messages.unsendMessage(chat) } } else null,
            )
        },
        footer = {
            if (!chat.unsent && chat.reactions.isNotEmpty()) ReactionChips(
                chat.reactions, currentUid,
                onRemove = if (canReact) { { session.messages.react(chat.id, null) } } else null,
                initial = firstReactions,
            )
            if (mine && chat.deliveryStatus != MessageDeliveryStatus.SENT) Column(Modifier.oliveSwap(chat.deliveryStatus)) {
                DeliveryState(session, chat)
            }
            ChatBubbleFooter(
                chat.sentAt, endsGroup,
                mine && latestOwn && !chat.unsent && chat.deliveryStatus == MessageDeliveryStatus.SENT,
                read, wasPending,
            )
        },
    ) {
        quote?.invoke()
        ChatMessageBody(
            if (chat.unsent) chat else chat.copy(body = shownBody),
            session, mine, sender, onOpenMedia,
        )
    }
}

/** Queued, sending or failed state under your own message, with retry and delete when allowed. */
@Composable
private fun DeliveryState(session: SessionViewModel, chat: ChatMessage) {
    val retryable = canManuallyRetryMessage(chat.deliveryStatus)
    val discardable = canDiscardFailedMessage(chat.deliveryStatus)
    val label = stringResource(
        when (chat.deliveryStatus) {
            MessageDeliveryStatus.QUEUED -> R.string.message_delivery_queued_retry
            MessageDeliveryStatus.SENDING -> R.string.message_delivery_sending
            MessageDeliveryStatus.FAILED_RETRYABLE -> when (chat.deliveryFailureCode) {
                "ACCOUNT_UNAVAILABLE", "UNAUTHENTICATED" -> R.string.fb_errchat_sent_account
                "RESOURCE_EXHAUSTED" -> R.string.fb_errchat_sent_limit
                else -> R.string.fb_errchat_sent_offline
            }
            MessageDeliveryStatus.FAILED_PERMANENT ->
                if (chat.deliveryFailureCode in setOf(
                        "ATTACHMENT_ACCESS_REVOKED",
                        "ATTACHMENT_KEY_UNAVAILABLE",
                    )
                ) R.string.message_delivery_attachment_access_revoked
                else when (chat.deliveryFailureCode) {
                    "PERMISSION_DENIED" -> R.string.fb_errchat_sent_denied
                    "NOT_FOUND", "CONVERSATION_NOT_FOUND" -> R.string.fb_errchat_sent_gone
                    "RECIPIENT_UNAVAILABLE" -> R.string.fb_errchat_sent_recipient
                    "INVALID_ARGUMENT", "OUT_OF_RANGE", "FAILED_PRECONDITION" -> R.string.fb_errchat_sent_rejected
                    else -> R.string.message_delivery_failed_permanent
                }
            MessageDeliveryStatus.SENT -> R.string.message_delivery_sent
        }
    )
    val statusModifier = Modifier.testTag("message_status_${chat.id}")
    if (retryable || discardable) {
        val tint = if (chat.deliveryStatus == MessageDeliveryStatus.QUEUED) {
            MaterialTheme.colorScheme.primary
        } else ChatDangerRed
        OutlinedButton(
            onClick = {
                if (retryable) session.messages.retryMessage(chat)
                else session.messages.discardFailedMessage(chat)
            },
            border = BorderStroke(1.dp, tint),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = ElevatedPaper, contentColor = tint),
            contentPadding = PaddingValues(horizontal = OliveSpace.md, vertical = OliveSpace.sm),
            modifier = statusModifier.padding(top = 4.dp).widthIn(max = 320.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) { Text(label, style = MaterialTheme.typography.labelMedium) }
        if (retryable && discardable) {
            TextButton(
                onClick = { session.messages.discardFailedMessage(chat) },
                modifier = Modifier.testTag("message_delete_${chat.id}"),
            ) { Text(stringResource(R.string.ui_delete), color = ChatDangerRed, style = MaterialTheme.typography.labelMedium) }
        }
    } else {
        AccessibleMessage(
            label,
            modifier = statusModifier.padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
            color = Muted,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
internal fun ChatDayMarker(timestamp: Long) {
    Box(
        Modifier.fillMaxWidth().padding(top = OliveSpace.xs, bottom = OliveSpace.md),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.oliveAppear(0),
            shape = OlivePill,
            color = OliveTrack,
        ) {
            Text(
                chatDayLabel(timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = OliveSpace.md, vertical = 4.dp),
            )
        }
    }
}

@Composable
internal fun ChatBubble(
    mine: Boolean, sender: String, startsGroup: Boolean, endsGroup: Boolean,
    modifier: Modifier = Modifier, lift: Float = 1f, menuOpen: Boolean = false,
    interaction: @Composable (RoundedCornerShape) -> Modifier = { Modifier.heightIn(min = 48.dp) },
    picture: @Composable () -> Unit = {}, menu: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {}, body: @Composable () -> Unit,
) {
    // Very round bubbles with one tighter corner on the end of each group, like the website.
    val shape = RoundedCornerShape(
        topStart = 28.dp,
        topEnd = 28.dp,
        bottomStart = if (!mine && endsGroup) 8.dp else 28.dp,
        bottomEnd = if (mine && endsGroup) 8.dp else 28.dp,
    )
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        if (!mine && startsGroup) Row(
            Modifier.padding(start = OliveSpace.lg, bottom = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            picture()
            Text(sender, style = MaterialTheme.typography.labelMedium, color = Muted)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false)) {
                val dark = LocalOliveDark.current
                val bubbleColor = when {
                    mine && dark -> OliveDepth.chatSentDark
                    mine -> OliveDepth.petrol
                    dark -> OliveDepth.slate
                    else -> ChatIncomingBubble
                }
                Surface(
                    color = bubbleColor,
                    contentColor = if (mine) Paper else Ink,
                    shape = shape,
                    // Grey already stands out on the light page. The dark page needs a thin edge.
                    border = if (dark && !mine) BorderStroke(1.dp, OliveHairline) else null,
                    shadowElevation = if (menuOpen) 8.dp else 0.dp,
                    modifier = Modifier.graphicsLayer {
                        scaleX = lift
                        scaleY = lift
                    }.widthIn(max = 320.dp).then(
                        interaction(shape),
                    ),
                ) {
                    Column(
                        Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        body()
                    }
                }
                menu()
            }
        }
        footer()
    }
}

@Composable
internal fun ChatBubbleFooter(
    sentAt: Long, endsGroup: Boolean, latestSent: Boolean, read: Boolean, wasPending: Boolean = false,
) {
    val time = if (endsGroup && sentAt > 0) chatClockTime(sentAt) else null
    val sent = if (latestSent) {
        stringResource(if (read) R.string.chat_read else R.string.message_delivery_sent)
    } else null
    val footer = listOfNotNull(time, sent).joinToString(" · ")
    if (footer.isNotEmpty()) Text(
        footer,
        style = MaterialTheme.typography.labelSmall,
        color = Muted,
        modifier = Modifier.oliveSwap(footer, onEntry = wasPending).padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
    )
}
