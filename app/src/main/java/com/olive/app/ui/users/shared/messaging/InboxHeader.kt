// All safe app roles, the quiet top of the inbox: the avatar rail, and the recent chats heading with search and options.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon

/**
 * The top of the inbox: the avatar rail, and the staff request button when it applies.
 *
 * @param onRequestStaff Shows the staff request button when set.
 * @param rail The row of round avatars.
 */
@Composable
internal fun InboxHeader(
    modifier: Modifier = Modifier,
    onRequestStaff: (() -> Unit)? = null,
    rail: @Composable () -> Unit = {},
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            rail()
            if (onRequestStaff != null) OliveButton(
                onClick = onRequestStaff,
                modifier = Modifier.fillMaxWidth().testTag("messages_request_staff"),
            ) {
                Icon(Icons.Outlined.SupportAgent, null, Modifier.size(20.dp))
                Spacer(Modifier.width(OliveSpace.sm))
                Text(stringResource(R.string.handover_request_staff))
            }
        }
    }
}

/**
 * Heading line of the chat list with a search toggle and the options menu. The search field opens under it,
 * and the way back is shown while the archive is open.
 *
 * @param onOpenArchive Opens the archive from the options menu, or null while the archive is already open.
 * @param searchAvailable Whether there is anything to search yet.
 */
@Composable
internal fun InboxListTools(
    showingArchived: Boolean,
    onCloseArchive: () -> Unit,
    unreadOnly: Boolean,
    onUnreadToggle: () -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    searchAvailable: Boolean,
    archivedCount: Int,
    onOpenArchive: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val searching = searchOpen || query.isNotBlank()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        if (showingArchived) OliveTextButton(
            onClick = onCloseArchive,
            modifier = Modifier.testTag("archived_chats"),
        ) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, null)
            Spacer(Modifier.width(OliveSpace.xs))
            Text(stringResource(R.string.back_to_messages))
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            InboxHeading(
                stringResource(
                    when {
                        showingArchived -> R.string.archived_chats
                        // The heading names the filter, so a shortened list is never a surprise.
                        unreadOnly -> R.string.chat_unread_only
                        else -> R.string.inbox_rail_recent
                    },
                ),
                Modifier.weight(1f).oliveSwap(showingArchived to unreadOnly),
            )
            if (searching || searchAvailable) OliveIconButton(
                onClick = {
                    if (searching) {
                        onQueryChange("")
                        searchOpen = false
                    } else searchOpen = true
                },
                modifier = Modifier.size(48.dp).testTag("inbox_search_toggle"),
            ) {
                Icon(
                    if (searching) Icons.Outlined.Close else Icons.Outlined.Search,
                    stringResource(if (searching) R.string.inbox_close_search else R.string.chat_search_conversations),
                )
            }
            InboxOptions(unreadOnly, onUnreadToggle, archivedCount, onOpenArchive)
        }
        if (searching) ChatListSearch(
            query,
            onQueryChange,
            modifier = Modifier.oliveSwap(Unit, onEntry = true),
            requestFocus = searchOpen,
        )
    }
}

/** Quiet options menu for the chat list: the unread filter, and the archive when it is not already open. */
@Composable
private fun InboxOptions(
    unreadOnly: Boolean,
    onUnreadToggle: () -> Unit,
    archivedCount: Int,
    onOpenArchive: (() -> Unit)?,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        OliveIconButton(
            onClick = { menu = true },
            modifier = Modifier.size(48.dp).testTag("inbox_options"),
        ) {
            Icon(Icons.Outlined.MoreVert, stringResource(R.string.inbox_options))
        }
        DropdownMenu(
            expanded = menu,
            onDismissRequest = { menu = false },
            shape = MaterialTheme.shapes.large,
            containerColor = RaisedPaper,
            properties = PopupProperties(focusable = true, securePolicy = SecureFlagPolicy.SecureOn),
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_unread_only)) },
                leadingIcon = if (unreadOnly) {
                    { Icon(Icons.Outlined.Check, null) }
                } else null,
                modifier = Modifier.testTag("inbox_unread_only").heightIn(min = 48.dp),
                onClick = {
                    menu = false
                    onUnreadToggle()
                },
            )
            if (onOpenArchive != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.archived_chats_count, archivedCount)) },
                leadingIcon = { Icon(Icons.Outlined.Archive, null) },
                modifier = Modifier.testTag("archived_chats").heightIn(min = 48.dp),
                onClick = {
                    menu = false
                    onOpenArchive()
                },
            )
        }
    }
}
