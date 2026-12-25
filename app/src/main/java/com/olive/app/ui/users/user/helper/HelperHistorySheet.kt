// The history button and the sheet that lists earlier chats.
package com.olive.app.ui.users.user.helper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.ChatBubble
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.olive.app.R
import com.olive.app.data.helper.HelperChatRecord
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveShapes
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import java.text.DateFormat
import java.util.Date
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFilledTonalIconButton as FilledTonalIconButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton

private const val SEARCH_FROM = 5
private val ROW_TINTS = listOf(OliveTint.Mint, OliveTint.Sun, OliveTint.Rose, OliveTint.Sky)

/** Always in the top bar, so the chats are one press away on any screen size. */
@Composable
internal fun HelperHistoryButton(onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(48.dp).testTag("helper_history")) {
        Icon(Icons.Outlined.History, stringResource(R.string.helper_v4_show_chats))
    }
}

/**
 * New chat, then the earlier chats with their dates. Deleting asks first.
 *
 * @param saved Whether chats are kept after leaving.
 */
@Composable
internal fun HelperHistorySheet(chat: HelperConversation, saved: Boolean, onDismiss: () -> Unit) {
    var search by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<String?>(null) }
    var deletingAll by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val dates = remember(locale) { DateFormat.getDateInstance(DateFormat.MEDIUM, locale) }
    val shown = if (search.isBlank()) chat.chats.toList() else chat.chats.filter { record ->
        record.messages.any { it.text.contains(search.trim(), ignoreCase = true) } ||
            record.title.contains(search.trim(), ignoreCase = true)
    }
    OliveSheet(onDismiss = onDismiss, title = stringResource(R.string.helper_v4_chats), quickExit = LocalQuickExit.current) {
        Column(
            Modifier.weight(1f, fill = false).testTag("helper_history_panel"),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Button(
                onClick = {
                    chat.newChat()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("helper_new_chat"),
            ) {
                Icon(Icons.Outlined.Add, null, Modifier.padding(end = OliveSpace.sm).size(24.dp))
                Text(stringResource(R.string.helper_v4_new_chat))
            }
            if (chat.chats.size >= SEARCH_FROM || search.isNotEmpty()) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it.take(HELPER_QUESTION_LIMIT) },
                    placeholder = { Text(stringResource(R.string.helper_list_search)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth().testTag("helper_history_search"),
                )
            }
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                if (shown.isEmpty()) item(key = "empty") {
                    Text(stringResource(R.string.helper_list_empty), style = MaterialTheme.typography.bodyLarge)
                }
                items(shown, key = { it.id }) { record ->
                    HelperChatRow(
                        record,
                        date = dates.format(Date(record.updatedAt)),
                        tint = ROW_TINTS[Math.floorMod(record.id.hashCode(), ROW_TINTS.size)],
                        open = record.id == chat.current,
                        onOpen = {
                            chat.open(record.id)
                            onDismiss()
                        },
                        onDelete = { deleting = record.id },
                    )
                }
                if (chat.chats.isNotEmpty()) item(key = "delete_all") {
                    TextButton(onClick = { deletingAll = true }, modifier = Modifier.testTag("helper_delete_all")) {
                        Text(stringResource(R.string.helper_list_delete_all), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (!saved) {
                Text(
                    stringResource(R.string.helper_v4_cleared_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    deleting?.let { id ->
        HelperDeleteDialog(
            title = stringResource(R.string.helper_v4_delete_title),
            message = stringResource(R.string.helper_v4_delete_message),
            tag = "helper_chat_delete_confirm",
            onConfirm = {
                deleting = null
                chat.delete(id)
            },
            onDismiss = { deleting = null },
        )
    }
    if (deletingAll) {
        HelperDeleteDialog(
            title = stringResource(R.string.helper_list_delete_all_title),
            message = stringResource(R.string.helper_list_delete_all_message),
            tag = "helper_delete_all_confirm",
            onConfirm = {
                deletingAll = false
                chat.deleteAll()
            },
            onDismiss = { deletingAll = false },
        )
    }
}

@Composable
private fun HelperDeleteDialog(title: String, message: String, tag: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(tag)) {
                Text(stringResource(R.string.helper_v4_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun HelperChatRow(
    record: HelperChatRecord,
    date: String,
    tint: OliveTint,
    open: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(28.dp),
        color = tint.soft,
        modifier = Modifier.fillMaxWidth().testTag("helper_chat_item").semantics { selected = open },
    ) {
        Row(
            Modifier.heightIn(min = 64.dp).padding(start = OliveSpace.md, top = OliveSpace.xs, bottom = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveShapeIcon(Icons.Outlined.ChatBubble, tint, OliveShapes.Cookie, size = 40.dp, solid = true)
            Column(Modifier.weight(1f)) {
                Text(record.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(date, style = MaterialTheme.typography.bodySmall)
            }
            val label = stringResource(R.string.helper_v4_delete_for, record.title)
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp).testTag("helper_chat_delete")) {
                Icon(Icons.Outlined.Delete, label)
            }
        }
    }
}
