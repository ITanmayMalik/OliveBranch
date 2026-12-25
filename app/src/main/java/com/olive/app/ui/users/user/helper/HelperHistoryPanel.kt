// The side panel with the chats of this visit. They are held in memory only.
package com.olive.app.ui.users.user.helper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.olive.app.R
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFilledTonalIconButton as FilledTonalIconButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton

/** Always in the top bar, so the chats are one press away on any screen size. */
@Composable
internal fun HelperHistoryButton(open: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(48.dp).testTag("helper_history")) {
        Icon(
            Icons.Outlined.History,
            stringResource(if (open) R.string.helper_v4_hide_chats else R.string.helper_v4_show_chats),
        )
    }
}

/**
 * New chat, then the chats of this visit with the open one marked. Deleting asks first.
 *
 * @param bottomClearance Room for the buttons that float over the bottom corners.
 */
@Composable
internal fun HelperHistoryPanel(
    chat: HelperConversation,
    bottomClearance: Dp,
    onNew: () -> Unit,
    onOpen: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var deleting by remember { mutableStateOf<Int?>(null) }
    Column(
        modifier.testTag("helper_history_panel")
            .padding(start = OliveSpace.md, end = OliveSpace.md, top = OliveSpace.md, bottom = bottomClearance),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Text(
            stringResource(R.string.helper_v4_chats),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Button(onClick = onNew, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("helper_new_chat")) {
            Icon(Icons.Outlined.Add, null, Modifier.padding(end = OliveSpace.sm).size(24.dp))
            Text(stringResource(R.string.helper_v4_new_chat))
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = OliveSpace.xs),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            items(chat.chats, key = { it }) { id ->
                HelperChatRow(chat.title(id), open = id == chat.current, onOpen = { onOpen(id) }) { deleting = id }
            }
        }
        Text(
            stringResource(R.string.helper_v4_cleared_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    deleting?.let { id ->
        AlertDialog(
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.helper_v4_delete_title)) },
            text = { Text(stringResource(R.string.helper_v4_delete_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        chat.delete(id)
                    },
                    modifier = Modifier.testTag("helper_chat_delete_confirm"),
                ) { Text(stringResource(R.string.helper_v4_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun HelperChatRow(title: String, open: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        color = ElevatedPaper,
        border = if (open) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, OliveHairline),
        modifier = Modifier.fillMaxWidth().testTag("helper_chat_item").semantics { selected = open },
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(start = OliveSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            if (open) Icon(Icons.Outlined.Check, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val label = stringResource(R.string.helper_v4_delete_for, title)
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp).testTag("helper_chat_delete")) {
                Icon(Icons.Outlined.Delete, label)
            }
        }
    }
}
