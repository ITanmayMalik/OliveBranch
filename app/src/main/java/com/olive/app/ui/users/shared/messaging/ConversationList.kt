// All safe app roles, the pieces of the conversation list: tabs, search and rows.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.SUPPORT_TAG_NEEDS_ADMIN
import com.olive.app.data.messaging.SUPPORT_TAG_PLAN_CONSULT
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton

/** The name shown for a chat, with organization members kept anonymous. */
internal fun conversationTitle(
    conversation: ChatConversation,
    currentUid: String,
    viewerRole: AccountRole,
    text: ResourceText,
): String = conversation.displayName(
    currentUid,
    viewerRole,
    conversation.anonymousStaffDisplayName(
        text(R.string.support_chat_name),
        text(R.string.support_ticket_consultation),
        text(R.string.support_ticket_support),
        text(R.string.support_ticket_escalation),
    ),
)

/** Avatar symbol for support and group chats; direct chats show initials instead. */
internal fun conversationSymbol(conversation: ChatConversation): ImageVector? = when {
    conversation.type == "SUPPORT" -> Icons.Outlined.SupportAgent
    conversation.type == "GROUP" || conversation.participantIds.size > 2 -> Icons.Outlined.Group
    else -> null
}

/**
 * Compact switcher under the header. Friend requests are a view of the direct message side.
 *
 * @param requestCount Incoming friend requests still waiting for an answer.
 */
@Composable
internal fun ChatTabSegments(
    ticketChats: Boolean,
    showingRequests: Boolean,
    directUnread: Int,
    requestCount: Int,
    ticketUnread: Int,
    onChange: (Boolean) -> Unit,
    onRequests: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Pills wrap onto another line instead of squeezing long translations or enlarged text.
    FlowRow(
        modifier.fillMaxWidth().walkthroughTarget("messages_chat_tabs").selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        InboxPill(
            stringResource(R.string.chat_dms_tab), directUnread, !ticketChats && !showingRequests,
            Modifier.walkthroughTarget("messages_dms_tab").testTag("messages_dms_tab"),
        ) { onChange(false) }
        InboxPill(
            stringResource(R.string.inbox_rail_requests), requestCount, showingRequests,
            Modifier.testTag("messages_requests_tab"), onRequests,
        )
        InboxPill(
            stringResource(R.string.chat_tickets_tab), ticketUnread, ticketChats,
            Modifier.walkthroughTarget("messages_tickets_tab").testTag("messages_tickets_tab"),
        ) { onChange(true) }
    }
}

/** One switcher choice. The selected pill is solid green and the others are white with an outline. */
@Composable
internal fun InboxPill(
    label: String,
    count: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val finish = if (selected) Modifier.clip(OlivePill).background(scheme.primary)
    else Modifier.clip(OlivePill).background(ElevatedPaper).border(1.dp, scheme.outline, OlivePill)
    Row(
        finish.selectable(selected = selected, role = Role.Tab, onClick = onClick).then(modifier)
            .heightIn(min = 48.dp).padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Text(
            label,
            Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = if (selected) scheme.onPrimary else scheme.onSurface,
        )
        if (count > 0) InboxCount(count, inverted = selected)
    }
}

/** Green count that TalkBack reads as a number of new items. */
@Composable
internal fun InboxCount(count: Int, modifier: Modifier = Modifier, inverted: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val label = stringResource(R.string.kit_new_count, count)
    Box(
        modifier.clip(OlivePill).background(if (inverted) scheme.onPrimary else scheme.primary)
            .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp).padding(horizontal = 6.dp, vertical = 2.dp)
            .clearAndSetSemantics { text = AnnotatedString(label) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count > 99) "99+" else count.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (inverted) scheme.primary else scheme.onPrimary,
        )
    }
}

/** Filters the list by name. The query never inspects message text. */
@Composable
internal fun ChatListSearch(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    requestFocus: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(requestFocus) { if (requestFocus) focus.requestFocusSafely() }
    val label = stringResource(R.string.chat_search_conversations)
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val container = MaterialTheme.colorScheme.surfaceContainer
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
        if (large) Text(label, style = MaterialTheme.typography.bodyMedium)
        TextField(
            value = query,
            onValueChange = { onQueryChange(it.take(120)) },
            placeholder = if (large) null else { { Text(label, color = Muted) } },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = container,
                unfocusedContainerColor = container,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
                unfocusedLeadingIconColor = Muted,
            ),
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.clear_search))
                    }
                }
            } else null,
            modifier = Modifier.fillMaxWidth().testTag("conversation_search").focusRequester(focus)
                .keepVisibleWhileTyping().semantics { if (large) contentDescription = label },
        )
    }
}

/** Recent chat with a local display name, date and privacy-preserving preview. */
@Composable
internal fun ConversationRow(
    conversation: ChatConversation,
    currentUid: String,
    viewerRole: AccountRole,
    modifier: Modifier,
    unread: Boolean,
    onOpen: () -> Unit,
    onActions: () -> Unit,
    selected: Boolean = false,
) {
    val uiText = rememberResourceText()
    val organizationAccount = viewerRole in setOf(AccountRole.STAFF, AccountRole.ADMIN)
    val title = conversationTitle(conversation, currentUid, viewerRole, uiText)
    val unreadState = stringResource(R.string.chat_unread_state)
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val actionsLabel = stringResource(R.string.chat_conversation_options)
    val time = chatListTime(conversation.updatedAt)
    val interaction = remember { MutableInteractionSource() }
    val shape = MaterialTheme.shapes.large
    // Every chat is a white rounded row on the lavender page. The open chat gets a green outline.
    val surface = if (selected) Modifier.clip(shape).background(ElevatedPaper)
        .border(2.dp, MaterialTheme.colorScheme.primary, shape)
    else Modifier.clip(shape).background(ElevatedPaper)
    Box(modifier.olivePress(interaction, enabled = true, depth = .017f).then(surface)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    onClick = onOpen,
                    onLongClickLabel = actionsLabel,
                    onLongClick = onActions,
                )
                .testTag("conversation_${conversation.id}")
                .semantics { if (unread) stateDescription = unreadState }
                .padding(horizontal = OliveSpace.sm, vertical = OliveSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            // Unread chats get the strong colour, read ones a soft wash, so the unread state reads at a glance.
            ChatAvatar(conversation, directPeer(conversation), 56.dp) {
                InboxShapeAvatar(title, size = 56.dp, solid = unread, symbol = conversationSymbol(conversation))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (organizationAccount) OliveChip(
                    text = supportTagLabel(conversation.supportTag),
                    tint = when (conversation.supportTag) {
                        SUPPORT_TAG_NEEDS_ADMIN -> OliveTileColor.Rose
                        SUPPORT_TAG_PLAN_CONSULT -> OliveTileColor.Teal
                        else -> OliveTileColor.Sky
                    },
                )
                Text(
                    title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                )
                Text(
                    when {
                        conversation.lastMessage == "Message unsent" -> uiText(R.string.message_unsent)
                        conversation.lastMessageId.isNotBlank() -> uiText(R.string.secure_message)
                        else -> uiText(R.string.new_conversation)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal,
                    color = if (unread) Ink else Muted,
                )
                if (large) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    Text(
                        time,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (unread) MaterialTheme.colorScheme.primary else Muted,
                    )
                    if (unread) Box(
                        Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
            if (!large) Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Text(
                    time,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (unread) MaterialTheme.colorScheme.primary else Muted,
                )
                if (unread) Box(
                    Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
private fun supportTagLabel(tag: String) = stringResource(
    when (tag) {
        SUPPORT_TAG_PLAN_CONSULT -> R.string.support_filter_plan_consults
        SUPPORT_TAG_NEEDS_ADMIN -> R.string.support_filter_needs_admin
        else -> R.string.support_filter_support
    },
)
