package com.olive.app.ui.users.shared.messaging

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.DirectoryUser
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel

@Composable
internal fun MessagingSidebar(
    session: SessionViewModel,
    currentUid: String,
    exit: (() -> Unit)?,
    showingArchived: Boolean,
    onShowingArchivedChange: (Boolean) -> Unit,
    supportFilter: String,
    ticketChats: Boolean,
    onChatTabChange: (Boolean) -> Unit,
    onSupportFilterChange: (String) -> Unit,
    showingRequests: Boolean,
    onShowRequests: () -> Unit,
    modifier: Modifier,
    listState: LazyListState,
) {
    val uiText = rememberResourceText()
    val offerUndo = LocalOliveUndo.current
    val messaging by session.messages.state.collectAsState()
    val role = session.accountRole
    val organizationAccount = role == AccountRole.STAFF || role == AccountRole.ADMIN
    val roleConversations = messaging.conversations.filter {
        currentUid in it.participantIds && if (organizationAccount) it.type == "SUPPORT" && it.supportTag == supportFilter
        else (it.type == "SUPPORT") == ticketChats
    }
    val (archived, open) = roleConversations.partition {
        isConversationArchived(it, messaging.archivedConversationIds, messaging.restoredClosedConversationIds)
    }
    val list = if (showingArchived) archived else open
    var unreadOnly by rememberSaveable(currentUid) { mutableStateOf(false) }
    var query by rememberSaveable(currentUid, ticketChats) { mutableStateOf("") }
    val visibleConversations = list.filter {
        (!unreadOnly || session.messages.isUnread(it)) &&
            (query.isBlank() || conversationTitle(it, currentUid, role, uiText).contains(query.trim(), ignoreCase = true))
    }
    var overlay by remember(currentUid) { mutableStateOf<InboxOverlay?>(null) }
    var friendsExpanded by rememberSaveable(currentUid) { mutableStateOf(false) }
    var pendingExpanded by rememberSaveable(currentUid) { mutableStateOf(false) }
    var outgoingExpanded by rememberSaveable(currentUid) { mutableStateOf(false) }
    var lastListFilter by remember { mutableStateOf(listOf(ticketChats, showingArchived, supportFilter, showingRequests)) }
    LaunchedEffect(ticketChats, showingArchived, supportFilter, showingRequests) {
        val current = listOf(ticketChats, showingArchived, supportFilter, showingRequests)
        if (current != lastListFilter) {
            lastListFilter = current
            listState.scrollToItem(0)
        }
    }
    BackHandler(enabled = showingArchived && messaging.activeConversation == null) {
        onShowingArchivedChange(false)
    }
    BackHandler(enabled = showingRequests && messaging.activeConversation == null) { onChatTabChange(false) }
    val directSide = !organizationAccount && !ticketChats && !showingArchived
    val showPeople = directSide && !showingRequests
    val requestStaff = role == AccountRole.USER && ticketChats && !showingArchived
    val title: (ChatConversation) -> String = { conversationTitle(it, currentUid, role, uiText) }
    val railEntries = when {
        showingArchived -> emptyList()
        directSide -> contactRailEntries(open, messaging.friends, session.messages::isUnread, title)
        else -> ticketRailEntries(
            // Staff see every category here, so a waiting ticket is not hidden behind another filter.
            if (organizationAccount) messaging.conversations.filter {
                currentUid in it.participantIds && it.type == "SUPPORT" && it.supportTag in visibleSupportTags(role) &&
                    !isConversationArchived(it, messaging.archivedConversationIds, messaging.restoredClosedConversationIds)
            } else open,
            session.messages::isUnread,
            title,
        )
    }
    val requestCount = session.messages.incomingFriendRequests.size
    val addSomeone = { overlay = InboxOverlay.Invite }
    val loading = messaging.conversations.isEmpty() && session.messages.loadingIndex
    val archiveError = stringResource(R.string.fb_errchat_archive)
    val reconnectPrompt = stringResource(R.string.ui_enter_your_account_password_to_reconnect_friends_and_messages)
    val unavailable = stringResource(R.string.messaging_needs_a_firebase_connected_build)
    val message = session.message
    val dismissMessage: () -> Unit = { session.runtime.state.message = null }

    // The list below settles in again when the tab, filter or folder changes.
    val swap = Modifier.oliveSwap(listOf(ticketChats, showingArchived, supportFilter, showingRequests, unreadOnly))

    Column(modifier.background(MaterialTheme.colorScheme.background)) {
        if (!LocalPrivateFrame.current || role != AccountRole.USER) InboxStandaloneHeader(session, organizationAccount, exit)
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            state = listState,
            // The last row clears the Quick Exit button that floats at the bottom end.
            contentPadding = PaddingValues(
                start = OliveSpace.lg, end = OliveSpace.lg, top = OliveSpace.md,
                bottom = LocalPrivateBottomClearance.current,
            ),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            item("inbox_header") {
                InboxHeader(
                    onRequestStaff = if (requestStaff) {
                        { session.navigation.openSafePage(SafePage.StaffHelp) }
                    } else null,
                ) {
                    InboxContactRail(
                        entries = railEntries,
                        enabled = !session.messages.busy,
                        onOpen = { entry ->
                            if (entry.conversation != null) session.messages.openConversation(entry.conversation)
                            else entry.friend?.let(session.messages::startConversation)
                        },
                        onAdd = addSomeone.takeIf { directSide },
                    )
                }
            }
            if (!organizationAccount) item("chat_tabs") {
                ChatTabSegments(
                    ticketChats = ticketChats,
                    showingRequests = showingRequests,
                    // The shared count includes friend requests, which have their own pill here.
                    directUnread = (session.messages.unreadCountForChatTab(false) - requestCount).coerceAtLeast(0),
                    requestCount = requestCount,
                    ticketUnread = session.messages.unreadCountForChatTab(true),
                    onChange = onChatTabChange,
                    onRequests = onShowRequests,
                )
            } else if (role != AccountRole.ADMIN) item("ticket_categories") {
                SupportInboxFilters(session, supportFilter, onSupportFilterChange)
            }
            if (messaging.messagingNeedsReconnect) item("reconnect") {
                InboxReconnect(session, message?.takeIf { it != reconnectPrompt })
            }
            if (showingRequests) {
                if (message != null && message != unavailable && !messaging.messagingNeedsReconnect) item("request_error") {
                    InboxFailure(message, onDismiss = dismissMessage)
                }
                friendRequestLists(session)
                return@LazyColumn
            }
            item("inbox_tools") {
                InboxListTools(
                    modifier = Modifier.padding(top = OliveSpace.lg),
                    showingArchived = showingArchived,
                    onCloseArchive = { onShowingArchivedChange(false) },
                    unreadOnly = unreadOnly,
                    onUnreadToggle = { unreadOnly = !unreadOnly },
                    query = query,
                    onQueryChange = { query = it },
                    searchAvailable = roleConversations.isNotEmpty(),
                    archivedCount = archived.size,
                    onOpenArchive = if (showingArchived) null else {
                        { onShowingArchivedChange(true) }
                    },
                )
            }
            if (message == archiveError) item("archive_error") {
                InboxFailure(archiveError, onDismiss = dismissMessage)
            }
            if (organizationAccount) session.staffSupport.error?.let { error ->
                item("close_ticket_error") {
                    InboxFailure(stringResource(error))
                }
            }
            if (loading) item("chat_loading") {
                LoadingSkeleton(if (organizationAccount || ticketChats) SkeletonLayout.TicketList else SkeletonLayout.ChatList, rows = 3)
            }
            if (messaging.conversationLoadFailed) item("chat_load_failure") {
                InboxFailure(
                    message ?: stringResource(R.string.inbox_load_failed),
                    onRetry = { session.runtime.messaging.startMessaging() },
                )
            }
            if (!loading && !messaging.conversationLoadFailed && visibleConversations.isEmpty()) item("chat_empty") {
                Box(swap) { InboxEmpty(
                    queryActive = query.isNotBlank(),
                    unreadFiltered = unreadOnly && list.isNotEmpty(),
                    archived = showingArchived,
                    tickets = ticketChats,
                    organization = organizationAccount,
                    clearQuery = { query = "" },
                    clearUnread = { unreadOnly = false },
                    hasContacts = messaging.friends.isNotEmpty(),
                    onAdd = addSomeone,
                ) }
            }
            items(visibleConversations, key = { "conversation-${it.id}" }) { conversation ->
                ConversationRow(
                    conversation, currentUid, role, Modifier.animateItem().then(swap).fillMaxWidth(),
                    unread = session.messages.isUnread(conversation),
                    onOpen = { session.messages.openConversation(conversation) },
                    onActions = { overlay = InboxOverlay.Conversation(conversation) },
                    selected = messaging.activeConversation?.id == conversation.id,
                )
            }
            if (showPeople) {
                item("people_heading") {
                    InboxHeading(stringResource(R.string.inbox_people), Modifier.padding(top = OliveSpace.lg))
                }
                if (message != null && message != archiveError && message != unavailable &&
                    !messaging.conversationLoadFailed && !messaging.messagingNeedsReconnect &&
                    overlay !is InboxOverlay.Note
                ) item("people_error") {
                    InboxFailure(message, onDismiss = dismissMessage)
                }
                friendLists(
                    session = session,
                    pendingExpanded = pendingExpanded,
                    onPendingExpandedChange = { pendingExpanded = it },
                    outgoingExpanded = outgoingExpanded,
                    onOutgoingExpandedChange = { outgoingExpanded = it },
                    friendsExpanded = friendsExpanded,
                    onFriendsExpandedChange = { friendsExpanded = it },
                    onNoteTargets = {
                        dismissMessage()
                        overlay = InboxOverlay.Note(it)
                    },
                )
            }
        }
    }

    when (val selected = overlay) {
        InboxOverlay.Invite -> AddSomeoneSheet(session, onDismiss = { overlay = null })
        is InboxOverlay.Conversation -> {
            val conversation = selected.chat
            val isArchived = isConversationArchived(
                conversation, messaging.archivedConversationIds, messaging.restoredClosedConversationIds,
            )
            val closesTicket = organizationAccount && conversation.type == "SUPPORT" && conversation.closedAt == 0L
            ConversationActionsDialog(
                conversation = conversation,
                archived = isArchived,
                closed = conversation.closedAt > 0L,
                currentUid = currentUid,
                role = role,
                friendUids = messaging.friends.mapTo(mutableSetOf()) { it.uid },
                onArchive = {
                    dismissMessage()
                    if (closesTicket) {
                        overlay = InboxOverlay.CloseTicket(conversation)
                    } else {
                        val archive = !isArchived
                        session.messages.setConversationArchived(conversation, archive) {
                            val confirmation = if (archive) R.string.undo_chat_archived else R.string.undo_chat_restored
                            offerUndo(uiText(confirmation)) { session.messages.setConversationArchived(conversation, !archive) }
                        }
                        overlay = null
                    }
                },
                onNotes = {
                    dismissMessage()
                    overlay = InboxOverlay.Note(it)
                },
                onDismiss = { overlay = null },
            )
        }
        is InboxOverlay.Note -> PrivateContactNoteDialog(session, selected.people, onDismiss = {
            dismissMessage()
            overlay = null
        })
        is InboxOverlay.CloseTicket -> CloseTicketConfirmation(
            onDismiss = { overlay = null },
            onClose = {
                overlay = null
                session.messages.closeSupportChat(selected.chat.id)
            },
        )
        null -> Unit
    }
}

private sealed interface InboxOverlay {
    data object Invite : InboxOverlay
    data class Conversation(val chat: ChatConversation) : InboxOverlay
    data class Note(val people: List<DirectoryUser>) : InboxOverlay
    data class CloseTicket(val chat: ChatConversation) : InboxOverlay
}

@Composable
private fun InboxStandaloneHeader(session: SessionViewModel, organization: Boolean, exit: (() -> Unit)?) {
    OliveTopBar(
        title = {
            Text(
                stringResource(if (organization) R.string.support_conversations else R.string.friends_messages),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
            )
        },
        leading = {
            IconButton(onClick = exit ?: session.navigation::back, modifier = Modifier.testTag("safe_home")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ui_previous_safe_page))
            }
        },
    )
    if (session.localMode) OliveNotice(
        stringResource(R.string.inbox_offline),
        Modifier.padding(horizontal = OliveSpace.lg),
        icon = Icons.Outlined.CloudOff,
    )
}
