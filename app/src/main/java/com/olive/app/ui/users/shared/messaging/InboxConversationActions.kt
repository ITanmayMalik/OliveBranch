package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.DirectoryUser
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.SessionViewModel

/** Lists only friends or supported people eligible for a private contact note. */
internal fun ChatConversation.privateNoteTargets(
    currentUid: String,
    role: AccountRole,
    friendUids: Set<String>,
): List<DirectoryUser> {
    val ids = if (type == "SUPPORT" && role in setOf(
            AccountRole.SAFE_CONTACT,
            AccountRole.STAFF,
            AccountRole.ADMIN,
        ) && ownerUid.isNotBlank()
    ) listOf(ownerUid) else participantIds.filter { it != currentUid }
    val allowedIds = if (role in setOf(AccountRole.STAFF, AccountRole.ADMIN)) ids
    else ids.filter(friendUids::contains)
    return allowedIds.distinct().map { uid ->
        DirectoryUser(uid, participantUsernames[uid].orEmpty().ifBlank { uid })
    }
}

@Composable
internal fun ConversationActionsDialog(
    conversation: ChatConversation,
    archived: Boolean,
    closed: Boolean = false,
    currentUid: String,
    role: AccountRole,
    friendUids: Set<String>,
    onArchive: () -> Unit,
    onNotes: (List<DirectoryUser>) -> Unit,
    onDismiss: () -> Unit,
) {
    val targets = conversation.privateNoteTargets(currentUid, role, friendUids)
    val title = conversationTitle(conversation, currentUid, role, rememberResourceText())
    val closesTicket = role in setOf(AccountRole.STAFF, AccountRole.ADMIN) && conversation.type == "SUPPORT" && !closed
    InboxSheet(title, onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            if (closed) Text(stringResource(R.string.support_chat_closed))
            OliveFilledTonalButton(onClick = onArchive, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Archive, null)
                Spacer(Modifier.width(OliveSpace.sm))
                Text(stringResource(when {
                    closesTicket -> R.string.support_close_chat
                    archived -> R.string.unarchive_chat
                    else -> R.string.archive_chat
                }))
            }
            if (targets.isNotEmpty()) OliveOutlinedButton(
                onClick = { onNotes(targets) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Notes, null)
                Spacer(Modifier.width(OliveSpace.sm))
                Text(stringResource(R.string.private_note))
            }
            OliveTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    }
}

@Composable
internal fun PrivateContactNoteDialog(
    session: SessionViewModel,
    targets: List<DirectoryUser>,
    onDismiss: () -> Unit,
) {
    var selected by remember(targets) { mutableStateOf(targets.singleOrNull()) }
    val existingBody = session.messages.privateContactNotes[selected?.uid]?.body.orEmpty()
    var body by remember(selected?.uid) { mutableStateOf(existingBody) }
    var triedSave by remember(selected?.uid) { mutableStateOf(false) }
    val target = selected
    InboxSheet(stringResource(R.string.private_contact_note), onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Text(stringResource(R.string.private_contact_note_explanation), color = Muted)
            if (target == null) {
                Text(stringResource(R.string.choose_person), style = MaterialTheme.typography.titleMedium)
                targets.forEach { person ->
                    OliveFilledTonalButton(
                        onClick = { selected = person },
                        modifier = Modifier.fillMaxWidth().testTag("private_note_person_${person.uid}"),
                    ) { Text(person.username) }
                }
            } else {
                Text(target.username, style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it.take(20_000) },
                    label = { Text(stringResource(R.string.private_note)) },
                    minLines = 3,
                    shape = MaterialTheme.shapes.medium,
                    colors = oliveTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("private_contact_note_text").keepVisibleWhileTyping(),
                )
                OliveButton(
                    onClick = {
                        triedSave = true
                        session.runtime.state.message = null
                        session.messages.savePrivateContactNote(target, body, onDismiss)
                    },
                    enabled = body.trim() != existingBody && !session.messages.busy,
                    modifier = Modifier.fillMaxWidth().testTag("save_private_contact_note"),
                ) { Text(stringResource(R.string.save)) }
                session.message?.takeIf { triedSave }?.let { message ->
                    InboxFailure(message, onDismiss = { triedSave = false })
                }
            }
            OliveTextButton(onClick = if (target != null && targets.size > 1) {
                { selected = null }
            } else onDismiss) {
                Text(stringResource(if (target != null && targets.size > 1) R.string.back else R.string.cancel))
            }
        }
    }
}

@Composable
internal fun CloseTicketConfirmation(onDismiss: () -> Unit, onClose: () -> Unit) {
    val label = stringResource(R.string.support_close_chat)
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = { Text(stringResource(R.string.inbox_close_ticket_description)) },
        confirmButton = { OliveButton(onClick = onClose) { Text(label) } },
        dismissButton = { OliveTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
