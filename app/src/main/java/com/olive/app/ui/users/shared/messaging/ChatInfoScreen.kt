// Shows conversation members and shared items away from the message timeline.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.ui.graphics.vector.ImageVector
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatMembershipAction
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.io.File
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion

internal data class SharedChatItem(
    val key: String,
    val kind: String,
    val id: String,
    val title: String,
    val senderUid: String,
)

/**
 * Reads only the structured share messages so ordinary chat text stays out of the shared-items list.
 */
internal fun sharedChatItems(messages: List<ChatMessage>): List<SharedChatItem> = messages
    .asSequence()
    .filterNot(ChatMessage::unsent)
    .mapNotNull { message ->
        val parts = message.body.split(":", limit = 3)
        val kind = parts.firstOrNull().orEmpty()
        if (kind !in setOf(
                "SHARED_MEDIA", "SHARED_NOTE", "SHARED_INCIDENT", "SHARED_SAFETY_PLAN", "SHARED_LOCATION"
            )
        ) return@mapNotNull null
        val id = parts.getOrNull(1).orEmpty()
        SharedChatItem(
            key = "$kind:${id.ifBlank { message.id }}",
            kind = kind,
            id = id,
            title = parts.getOrNull(2).orEmpty(),
            senderUid = message.senderUid,
        )
    }
    .distinctBy(SharedChatItem::key)
    .toList()

/** A raised row with a shaped icon, used for the actions of the chat details. */
@Composable
internal fun ChatInfoAction(
    icon: ImageVector,
    label: String,
    tint: OliveTint,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    OliveBlock(onClick = onClick, modifier = modifier.fillMaxWidth(), enabled = enabled) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveShapeIcon(icon, tint, size = OliveSpace.chapter)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * Displays the chat info dialog overlay.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onClose Called when the screen or overlay is closed.
 * @param onOpenMedia Called when open media is triggered.
 */
@Composable
internal fun ChatInfoDialog(
    session: SessionViewModel,
    currentUid: String,
    onClose: () -> Unit,
    onOpenMedia: (SafetyDocument, File) -> Unit,
) {
    DisposableEffect(Unit) {
        session.staffSupport.clearChatInfoErrors()
        onDispose(session.staffSupport::clearChatInfoErrors)
    }
    val conversation = session.messages.activeConversation ?: return
    val quickExit = LocalQuickExit.current
    val sheet = rememberOliveSlideSheet(onClose)
    val personalViewer = session.accountRole in setOf(AccountRole.USER, AccountRole.SAFE_CONTACT)
    val sharedItems = sharedChatItems(session.messages.chatMessages)
    val canAddPeople = conversation.closedAt == 0L && when {
        conversation.type == "SUPPORT" -> session.accountRole == AccountRole.USER && conversation.ownerUid == currentUid
        else -> personalViewer
    }
    val ownsOpenTicket = conversation.type == "SUPPORT" && conversation.closedAt == 0L &&
        personalViewer && conversation.ownerUid == currentUid
    var ticketFriends by remember(conversation.id, currentUid, ownsOpenTicket) { mutableStateOf(emptySet<String>()) }
    DisposableEffect(conversation.id, currentUid, ownsOpenTicket) {
        val subscription = if (ownsOpenTicket) session.messages.observeMembershipEvents(conversation.id, currentUid) { events ->
            ticketFriends = events.sortedBy { it.createdAt }.associateBy { it.participantUid }.values
                .filter { it.action == ChatMembershipAction.ADDED }.map { it.participantUid }.toSet()
        } else null
        onDispose { subscription?.close() }
    }
    val candidates = if (canAddPeople) {
        session.messages.friends.filterNot { it.uid in conversation.participantIds }
    } else emptyList()
    val canRequestStaff = personalViewer && conversation.type != "SUPPORT" && conversation.closedAt == 0L
    var requestedConversationId by remember(conversation.id) { mutableStateOf("") }
    var showAddPeople by remember(conversation.id) { mutableStateOf(false) }
    var confirmLeave by remember(conversation.id) { mutableStateOf(false) }
    val canLeave = personalViewer && conversation.type == "GROUP" && conversation.closedAt == 0L &&
        currentUid in conversation.participantIds
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text(stringResource(R.string.chat_leave_group)) },
        text = { Text(stringResource(R.string.chat_leave_confirmation)) },
        confirmButton = {
            TextButton(onClick = {
                confirmLeave = false
                session.messages.leaveConversation(conversation.id) {
                    val call = when (val state = session.calls.state.value) {
                        is VoipSessionState.Active -> state.call
                        is VoipSessionState.Connecting -> state.call
                        else -> null
                    }
                    if (call?.conversationId == conversation.id) session.calls.finish(currentUid, call.callId)
                    onClose()
                }
            }, enabled = session.staffSupport.saving == 0) {
                Text(stringResource(R.string.chat_leave_group))
            }
        },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) } },
    )
    val chatInfoScroll = rememberLazyListState()

    // Opens the new support or group chat after the live conversation listener receives it from Firebase.
    LaunchedEffect(requestedConversationId, session.messages.conversations) {
        val created = session.messages.conversations.firstOrNull { it.id == requestedConversationId }
            ?: session.messages.findRequestedConversation(requestedConversationId)
        if (created != null) {
            session.messages.openConversation(created)
            onClose()
        }
    }

    val title = stringResource(if (showAddPeople) R.string.chat_add_people else R.string.chat_info)
    BackHandler { if (showAddPeople) showAddPeople = false else sheet.close() }
    OliveSlideSheet(sheet, title, "chat_info_screen", quickExit) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!showAddPeople) {
                        IconButton(onClick = sheet::close, modifier = Modifier.testTag("chat_info_back")) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.close))
                        }
                    }
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (showAddPeople) {
                        TextButton(onClick = { showAddPeople = false }) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                }
                if (!showAddPeople && canLeave) TextButton(
                    onClick = { confirmLeave = true }, enabled = session.staffSupport.saving == 0,
                    modifier = Modifier.fillMaxWidth().testTag("chat_leave_group"),
                ) { Text(stringResource(R.string.chat_leave_group), color = MaterialTheme.colorScheme.error) }
                if (session.staffSupport.saving > 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                session.staffSupport.addParticipantError?.let { message ->
                    Text(
                        message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm)
                            .testTag("chat_add_participant_error")
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (!showAddPeople) session.staffSupport.requestStaffError?.let { message ->
                    Text(
                        message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm)
                            .testTag("chat_request_staff_error")
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                val contentPadding = PaddingValues(
                    start = OliveSpace.lg, top = OliveSpace.lg, end = OliveSpace.lg, bottom = OliveSpace.xl,
                )
                val swap = Modifier.oliveSwap(showAddPeople)
                if (showAddPeople) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().then(swap).testTag("chat_add_people_list"),
                        contentPadding = contentPadding,
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        if (candidates.isNotEmpty()) item {
                            Text(
                                if (conversation.type == "DIRECT") stringResource(
                                    R.string.chat_add_starts_group,
                                    conversation.displayName(currentUid, session.accountRole),
                                ) else stringResource(R.string.chat_add_shows_history),
                                style = MaterialTheme.typography.bodyLarge,
                                color = Muted,
                                modifier = Modifier.padding(bottom = OliveSpace.sm).testTag("chat_add_people_note"),
                            )
                        }
                        if (candidates.isEmpty()) item {
                            Text(
                                stringResource(R.string.chat_no_contacts_to_add),
                                color = Muted,
                                modifier = Modifier.testTag("chat_add_people_empty"),
                            )
                        }
                        items(candidates, key = { it.uid }) { friend ->
                            ChatInfoAction(
                                Icons.Outlined.PersonAdd,
                                stringResource(R.string.chat_add_person, friend.username),
                                OliveTint.Olive,
                                enabled = session.staffSupport.saving == 0,
                                modifier = Modifier.testTag("chat_add_${friend.uid}"),
                            ) {
                                session.messages.addConversationParticipant(conversation.id, friend.uid) { chatId ->
                                    showAddPeople = false
                                    if (chatId != conversation.id) requestedConversationId = chatId
                                }
                            }
                        }
                    }
                    return@Column
                }
                LazyColumn(
                    Modifier.fillMaxWidth().then(swap),
                    state = chatInfoScroll,
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    item {
                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ChatAvatar(conversation, pictureUid(conversation, currentUid), 80.dp) {
                                OliveAvatar(
                                    conversation.displayName(currentUid, session.accountRole),
                                    size = 80.dp,
                                    symbol = conversationSymbol(conversation),
                                )
                            }
                            Spacer(Modifier.height(OliveSpace.sm))
                            Text(
                                conversation.displayName(currentUid, session.accountRole),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                pluralStringResource(R.plurals.chat_member_count, conversation.participantIds.size, conversation.participantIds.size),
                                color = Muted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    // One grouped section, so hairlines sit between people instead of around each of them.
                    item("members") {
                        OliveSection(
                            title = stringResource(R.string.chat_members),
                            modifier = Modifier.padding(top = OliveSpace.lg),
                        ) {
                            conversation.participantIds.forEachIndexed { index, uid ->
                                val organizationMember = conversation.type == "SUPPORT" && personalViewer &&
                                    uid in setOf(conversation.staffUid, conversation.adminUid).filter(String::isNotBlank)
                                val anonymousPersonalMember = conversation.type == "SUPPORT" &&
                                    session.accountRole in setOf(AccountRole.STAFF, AccountRole.ADMIN) &&
                                    uid !in setOf(conversation.staffUid, conversation.adminUid).filter(String::isNotBlank)
                                val name = when {
                                    conversation.isChatAdmin(uid) -> stringResource(R.string.support_admin_chat_name)
                                    organizationMember -> stringResource(R.string.chat_organization_member)
                                    anonymousPersonalMember -> if (uid == conversation.ownerUid) {
                                        "Ticket ${conversation.ticketNumber()}"
                                    } else {
                                        "Friend"
                                    }
                                    else -> session.knownName(uid, conversation.participantUsernames[uid].orEmpty())
                                        .ifBlank { stringResource(R.string.account) }
                                }
                                if (index > 0) HorizontalDivider(Modifier.padding(start = OliveSpace.lg * 2 + OliveSpace.chapter), color = OliveHairline)
                                ListItem(
                                    modifier = Modifier.fillMaxWidth().testTag("chat_member_$uid"),
                                    content = { Text(name, style = MaterialTheme.typography.titleMedium) },
                                    supportingContent = if (uid == currentUid) ({ Text(stringResource(R.string.you)) }) else null,
                                    leadingContent = {
                                        // In a ticket only its owner is shown as the ticket itself.
                                        ChatAvatar(
                                            conversation.takeIf { conversation.type != "SUPPORT" || uid == it.ownerUid },
                                            uid, OliveSpace.chapter,
                                        ) { OliveAvatar(name, size = OliveSpace.chapter) }
                                    },
                                    trailingContent = if (uid != currentUid && when {
                                        ownsOpenTicket -> uid in ticketFriends && uid != conversation.staffUid && uid != conversation.adminUid
                                        else -> conversation.type == "GROUP" && conversation.closedAt == 0L &&
                                            conversation.ownerUid == currentUid && conversation.participantIds.size > 2
                                    }) ({
                                        IconButton(
                                            onClick = {
                                                session.messages.removeConversationParticipant(conversation.id, uid)
                                            },
                                            enabled = session.staffSupport.saving == 0,
                                            modifier = Modifier.testTag("chat_remove_$uid"),
                                        ) {
                                            Icon(
                                                Icons.Outlined.PersonRemove,
                                                stringResource(R.string.chat_remove_person, name),
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }) else null,
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent,
                                    ),
                                )
                            }
                        }
                    }

                    if (canAddPeople) {
                        item {
                            ChatInfoAction(
                                Icons.Outlined.PersonAdd,
                                stringResource(R.string.chat_add_people),
                                OliveTint.Olive,
                                enabled = session.staffSupport.saving == 0,
                                modifier = Modifier.testTag("chat_add_people"),
                            ) { showAddPeople = true }
                        }
                    }

                    if (canRequestStaff) {
                        item {
                            Text(
                                stringResource(R.string.chat_request_staff_title),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(top = OliveSpace.lg, bottom = OliveSpace.sm).semantics { heading() },
                            )
                            Text(
                                stringResource(R.string.chat_request_staff_description),
                                style = MaterialTheme.typography.bodyLarge,
                                color = Muted,
                            )
                        }
                        item {
                            ChatInfoAction(
                                Icons.Outlined.SupportAgent,
                                stringResource(R.string.chat_request_staff_button),
                                OliveTint.Teal,
                                enabled = session.staffSupport.saving == 0,
                                modifier = Modifier.testTag("chat_request_staff"),
                            ) {
                                session.messages.requestStaffForConversation(conversation.id) {
                                    requestedConversationId = it
                                }
                            }
                        }
                    }

                    connectionOther(conversation, currentUid)?.takeIf { session.runtime.connections.available }?.let { person ->
                        item("connection_actions") {
                            ConnectionActions(person, removable = conversation.closedAt == 0L) { block ->
                                session.runtime.connections.ask(person, block)
                            }
                        }
                    }

                    item {
                        Text(
                            stringResource(R.string.chat_shared_items),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(top = OliveSpace.lg).semantics { heading() },
                        )
                    }
                    if (sharedItems.isEmpty()) item {
                        Text(stringResource(R.string.chat_no_shared_items), style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                    items(sharedItems, key = SharedChatItem::key) { item ->
                        when (item.kind) {
                            "SHARED_MEDIA", "SHARED_VOICE" -> SharedMediaMessage(
                                item.id,
                                item.title,
                                session,
                                item.senderUid == currentUid,
                                onOpenMedia,
                                onLightSurface = true,
                            )
                            "SHARED_NOTE", "SHARED_INCIDENT" -> ChatInfoAction(
                                icon = if (item.kind == "SHARED_INCIDENT") Icons.Outlined.Warning else Icons.Outlined.FolderShared,
                                label = item.title.ifBlank {
                                    stringResource(
                                        if (item.kind == "SHARED_INCIDENT") R.string.shared_incident_report
                                        else R.string.shared_private_note
                                    )
                                },
                                tint = if (item.kind == "SHARED_INCIDENT") OliveTint.Clay else OliveTint.Gold,
                                enabled = true,
                            ) {
                                onClose()
                                session.messages.openSharedPrivateEntry(item.id)
                            }
                            "SHARED_SAFETY_PLAN" -> ChatInfoAction(
                                icon = Icons.Outlined.HealthAndSafety,
                                label = stringResource(R.string.shared_safety_plan),
                                tint = OliveTint.Olive,
                                enabled = true,
                            ) {
                                onClose()
                                session.navigation.openSafePage(SafePage.SafetyPlan)
                            }
                            "SHARED_LOCATION" -> ChatInfoAction(
                                icon = Icons.Outlined.LocationOn,
                                label = stringResource(R.string.shared_live_location),
                                tint = OliveTint.Sky,
                                enabled = true,
                            ) {
                                onClose()
                                session.navigation.openSafePage(SafePage.Location)
                            }
                        }
                    }
                }
            }
        }
    }
}
