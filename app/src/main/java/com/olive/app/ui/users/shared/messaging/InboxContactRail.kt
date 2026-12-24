// All safe app roles, the row of round avatars at the top of the inbox.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.Friend
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon

/** The list below still holds every ticket, so the rail only needs the newest ones. */
private const val MAX_TICKETS_IN_RAIL = 20

/** One avatar. It opens [conversation] when there is one, and otherwise starts a chat with [friend]. */
internal data class InboxRailEntry(
    val key: String,
    val name: String,
    val label: String,
    val unread: Boolean,
    val conversation: ChatConversation?,
    val friend: Friend? = null,
)

/** Unread chats first, newest at the start, then everyone else with the most recent chats leading. */
internal fun contactRailEntries(
    openChats: List<ChatConversation>,
    friends: List<Friend>,
    isUnread: (ChatConversation) -> Boolean,
    title: (ChatConversation) -> String,
): List<InboxRailEntry> {
    fun isDirect(chat: ChatConversation) = chat.type == "DIRECT" && chat.participantIds.size == 2
    val unread = openChats.filter(isUnread).sortedByDescending { it.updatedAt }
    val alreadyShown = unread.filter(::isDirect).flatMapTo(mutableSetOf()) { it.participantIds }
    val direct = openChats.filter(::isDirect)
    val contacts = friends.filter { it.uid !in alreadyShown }.map { friend ->
        val chat = direct.filter { friend.uid in it.participantIds }.maxByOrNull { it.updatedAt }
        InboxRailEntry("friend_${friend.uid}", friend.username, friend.username, false, chat, friend)
    }.sortedByDescending { it.conversation?.updatedAt ?: 0L }
    return unread.map { chat ->
        val name = title(chat)
        InboxRailEntry("chat_${chat.id}", name, name, true, chat)
    } + contacts
}

/** Tickets have no contacts, so only the unread ones appear. The short number fits under the avatar. */
internal fun ticketRailEntries(
    openTickets: List<ChatConversation>,
    isUnread: (ChatConversation) -> Boolean,
    title: (ChatConversation) -> String,
): List<InboxRailEntry> = openTickets.filter(isUnread).sortedByDescending { it.updatedAt }.take(MAX_TICKETS_IN_RAIL).map { chat ->
    val name = title(chat)
    InboxRailEntry("chat_${chat.id}", if (chat.ticketSequence >= 0L) chat.ticketNumber() else name, name, true, chat)
}

/**
 * Horizontal avatars. This is a plain scrolling row because the chat list around it is the only lazy list on the page.
 *
 * @param onAdd Shows the leading add item when set.
 */
@Composable
internal fun InboxContactRail(
    entries: List<InboxRailEntry>,
    enabled: Boolean,
    onOpen: (InboxRailEntry) -> Unit,
    modifier: Modifier = Modifier,
    onAdd: (() -> Unit)? = null,
) {
    if (entries.isEmpty() && onAdd == null) return
    Row(
        modifier.fillMaxWidth().testTag("inbox_contact_rail").horizontalScroll(rememberScrollState())
            .padding(horizontal = OliveSpace.sm),
        // Names sit under every avatar, so aligning to the bottom keeps the names in one line.
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        if (onAdd != null) RailItem(
            label = stringResource(R.string.inbox_rail_add),
            description = stringResource(R.string.inbox_add_someone),
            tag = "messages_add_someone",
            unread = false,
            enabled = true,
            onClick = onAdd,
        ) { AddAvatar() }
        entries.forEach { entry ->
            RailItem(
                label = entry.label,
                description = if (entry.unread) stringResource(R.string.inbox_rail_unread_description, entry.name) else entry.name,
                tag = "inbox_rail_${entry.key}",
                unread = entry.unread,
                enabled = enabled,
                onClick = { onOpen(entry) },
            ) {
                InboxRingAvatar(
                    entry.name,
                    size = RailAvatarSize,
                    highlighted = entry.unread,
                    symbol = entry.conversation?.let(::conversationSymbol),
                )
            }
        }
    }
}

private val RailAvatarSize = 64.dp

@Composable
private fun RailItem(
    label: String,
    description: String,
    tag: String,
    unread: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    avatar: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val textScale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
    Box(
        Modifier.width(80.dp * textScale).olivePress(interaction, enabled, depth = .05f)
            .clip(MaterialTheme.shapes.medium)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .testTag(tag)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.BottomCenter,
    ) {
        // The button already says the full name and state, so the shortened text stays silent.
        Column(
            Modifier.fillMaxWidth().padding(vertical = OliveSpace.xs).clearAndSetSemantics {},
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                avatar()
                if (unread) Box(
                    Modifier.align(Alignment.BottomEnd).size(24.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(2.dp, ElevatedPaper, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Forum, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Text(
                label,
                Modifier.fillMaxWidth().padding(top = OliveSpace.xs),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AddAvatar() {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(RailAvatarSize).clip(CircleShape).background(scheme.primaryContainer)
            .border(2.dp, scheme.primary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.Add, null, Modifier.size(30.dp), tint = scheme.primary)
    }
}

/** Avatar inside a green ring. The ring is bright and thick for unread chats and quiet for the rest. */
@Composable
internal fun InboxRingAvatar(
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    symbol: ImageVector? = null,
) {
    val primary = MaterialTheme.colorScheme.primary
    val ring = if (highlighted) Brush.linearGradient(listOf(OliveDepth.mint, primary, OliveTileColor.Sky))
    else SolidColor(primary.copy(alpha = .34f))
    Box(
        modifier.size(size).border(if (highlighted) 3.dp else 1.5.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        OliveAvatar(name, size = size - 10.dp, symbol = symbol)
    }
}
