// All safe app roles, shows friends, direct messages, and staff support chats.
package com.olive.app.ui.users.shared.messaging

import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import androidx.compose.ui.res.stringResource
import com.olive.app.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.SUPPORT_TAG_NEEDS_ADMIN
import com.olive.app.data.messaging.SUPPORT_TAG_PLAN_CONSULT
import com.olive.app.data.messaging.SUPPORT_TAG_SUPPORT

/**
 * Completed tickets stay archived unless this account manually restores them to the regular list.
 *
 * @param conversation Conversation metadata including participants and ticket status.
 * @return True when is conversation archived.
 */
internal fun isConversationArchived(
    conversation: ChatConversation,
    archivedIds: Set<String>,
    restoredClosedIds: Set<String>,
): Boolean = conversation.id in archivedIds ||
    (conversation.closedAt > 0L && conversation.id !in restoredClosedIds)

/**
 * Staff sort every assigned ticket type, while admins work only with escalated tickets.
 *
 * @param role Account role determining workspace permissions.
 */
internal fun visibleSupportTags(role: AccountRole): List<String> = when (role) {
    AccountRole.ADMIN -> listOf(SUPPORT_TAG_NEEDS_ADMIN)
    AccountRole.STAFF -> listOf(
        SUPPORT_TAG_PLAN_CONSULT,
        SUPPORT_TAG_SUPPORT,
        SUPPORT_TAG_NEEDS_ADMIN,
    )
    else -> emptyList()
}

/**
 * Friends and DMs share this adaptive screen, one pane on phones and a sidebar plus chat on wider devices. UI sizing, messaging switches to two panes at 720dp. The sidebar is 340dp wide and the list scrolls past the floating controls.
 *
 * @param session Shared session view model owning application state and actions.
 * @param exit Called to leave the messages screen.
 */
@Composable
internal fun MessagesScreen(
    session: SessionViewModel,
    exit: (() -> Unit)? = null,
    initialSupportFilter: String? = null,
) {
    val wtDirective = LocalWalkthroughDirective.current
    val chatExit = exit.takeIf { session.accountRole == AccountRole.USER }
    if (wtDirective?.action?.startsWith("messages_demo_chat") == true) {
        WalkthroughDemoChat(inCall = wtDirective.action == "messages_demo_chat_call", exit = chatExit)
        return
    }
    val currentUid = session.coverAccountId.orEmpty()
    val active = session.messages.activeConversation?.takeIf { currentUid in it.participantIds }
    // Keep the chosen list visible while a phone opens a chat and returns from it.
    var showingArchived by rememberSaveable(currentUid) { mutableStateOf(false) }
    val allowedSupportTags = visibleSupportTags(session.accountRole)
    var supportFilter by rememberSaveable(initialSupportFilter, session.accountRole) {
        mutableStateOf(initialSupportFilter?.takeIf { it in allowedSupportTags }
            ?: allowedSupportTags.firstOrNull() ?: SUPPORT_TAG_SUPPORT)
    }
    var ticketChats by rememberSaveable(currentUid, session.accountRole) { mutableStateOf(false) }
    var requestsOpen by rememberSaveable(currentUid) { mutableStateOf(false) }
    LaunchedEffect(active?.id) {
        if (allowedSupportTags.isEmpty() && active != null && ticketChats != (active.type == "SUPPORT")) {
            ticketChats = active.type == "SUPPORT"
            showingArchived = isConversationArchived(
                active, session.messages.archivedConversationIds, session.messages.restoredClosedConversationIds,
            )
        }
    }
    val changeChatTab: (Boolean) -> Unit = { tickets ->
        requestsOpen = false
        if (ticketChats != tickets) {
            if (active != null) session.messages.closeConversation()
            ticketChats = tickets
            showingArchived = false
        }
    }
    val showRequests = {
        changeChatTab(false)
        showingArchived = false
        requestsOpen = true
    }
    val changeArchive: (Boolean) -> Unit = {
        showingArchived = it
        if (it) requestsOpen = false
    }
    val listState = rememberLazyListState()
    val invites = session.runtime.messaging.friendInvites
    LaunchedEffect(currentUid, session.localMode, session.accountRole) {
        if (!session.localMode && session.accountRole in setOf(AccountRole.USER, AccountRole.SAFE_CONTACT)) {
            invites.lookUp(currentUid)
        }
    }
    var wtInviteOpen by remember(currentUid) { mutableStateOf(false) }
    var wtClaimOpen by remember(currentUid) { mutableStateOf(false) }
    LaunchedEffect(wtDirective?.stepId, wtDirective?.action) {
        wtClaimOpen = wtDirective?.action == "messages_enter_invite"
        when (wtDirective?.action) {
            "messages_tab_dms", "messages_enter_invite" -> {
                changeChatTab(false)
                wtInviteOpen = false
            }
            "messages_open_invite" -> {
                changeChatTab(false)
                wtInviteOpen = true
            }
            "messages_tab_tickets" -> {
                changeChatTab(true)
                wtInviteOpen = false
            }
            else -> wtInviteOpen = false
        }
    }
    SyncChatPictures(session, currentUid)
    CompositionLocalProvider(LocalInboxQuickExit provides chatExit, LocalChatViewer provides session.accountRole) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            // Wide screens place the conversation list and open chat beside each other.
            if (wide) Row(Modifier.fillMaxSize()) {
                MessagingSidebar(
                    session, currentUid, portalExit(session, exit), showingArchived,
                    ticketChats = ticketChats, onChatTabChange = changeChatTab,
                    supportFilter = supportFilter,
                    onSupportFilterChange = { supportFilter = it },
                    onShowingArchivedChange = changeArchive,
                    showingRequests = requestsOpen && !ticketChats, onShowRequests = showRequests,
                    // The frame drops its bar while a chat is open, so the list clears the status bar itself.
                    modifier = Modifier.width(340.dp).fillMaxHeight().then(
                        if (session.accountRole == AccountRole.USER) Modifier.windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start),
                        ) else Modifier,
                    ),
                    listState = listState,
                )
                VerticalDivider(color = OliveHairline)
                if (active == null) Box(
                    Modifier.weight(1f).fillMaxHeight().padding(horizontal = OliveSpace.lg)
                        .padding(bottom = OlivePrivateLayout.FloatingActionClearance),
                    contentAlignment = Alignment.Center
                ) {
                    InboxEmptyBlock(
                        icon = Icons.Outlined.Forum,
                        title = stringResource(R.string.friends_messages),
                        message = stringResource(R.string.select_a_friend_or_conversation_to_start_messaging),
                        tint = OliveTint.Plum,
                    )
                } else ChatPane(session, currentUid, session.accountRole == AccountRole.USER, chatExit, Modifier.weight(1f).fillMaxHeight())
            } else if (active == null) MessagingSidebar(
                session, currentUid, portalExit(session, exit), showingArchived,
                ticketChats = ticketChats, onChatTabChange = changeChatTab,
                supportFilter = supportFilter,
                onSupportFilterChange = { supportFilter = it },
                onShowingArchivedChange = changeArchive,
                showingRequests = requestsOpen && !ticketChats, onShowRequests = showRequests,
                modifier = Modifier.fillMaxSize(),
                listState = listState,
            )
            else {
                val back = rememberOliveBack(onBack = session.messages::closeConversation)
                OliveRouteEntrance(active.id, back) {
                    ChatPane(session, currentUid, true, chatExit, Modifier.fillMaxSize())
                }
            }
            if (wtInviteOpen) {
                FriendInviteDialog(
                    uid = currentUid,
                    createInvite = { refresh -> invites.get(currentUid, refresh) },
                    observeUnavailable = { code, onUnavailable ->
                        session.messages.observeFriendInviteUnavailable(currentUid, code, onUnavailable)
                    },
                    inWindow = true,
                    cachedInvite = invites.cached(currentUid),
                    onDismiss = { wtInviteOpen = false },
                )
            }
            if (wtClaimOpen) WalkthroughInviteClaim(session, onDismiss = { wtClaimOpen = false })
        }
    }
}

/**
 * Chooses whether Back returns to the dashboard or closes the organization portal.
 *
 * @param session Shared session view model owning application state and actions.
 * @param exit Callback to run when leaving the portal, or null when none is supplied.
 */
private fun portalExit(session: SessionViewModel, exit: (() -> Unit)?) =
    if (session.screen == SessionScreen.Portal) exit else null
