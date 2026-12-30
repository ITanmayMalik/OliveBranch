// Users and safe contacts: the choices, questions and results for removing or blocking someone.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.CheckInAfterRemoval
import com.olive.app.data.messaging.ConnectionPerson
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.ui.session.ConnectionRequest
import com.olive.app.ui.session.ConnectionResult
import com.olive.app.ui.shared.OliveSheetQuickExit
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.SessionViewModel

/** The other person in a private chat between two people, or null for groups and tickets. */
internal fun connectionOther(conversation: ChatConversation, currentUid: String): ConnectionPerson? =
    pictureUid(conversation, currentUid)?.takeIf { conversation.type != "GROUP" && currentUid in conversation.participantIds }
        ?.let { ConnectionPerson(it, conversation.participantUsernames[it].orEmpty()) }

/** @param removable False once the chat has ended. Blocking stays possible. */
@Composable
internal fun ConnectionActions(person: ConnectionPerson, removable: Boolean, onChoose: (block: Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        if (removable) ChatInfoAction(
            Icons.Outlined.PersonRemove, stringResource(R.string.connection_remove_named, person.name), OliveTint.Clay,
            enabled = true, modifier = Modifier.testTag("connection_remove"),
        ) { onChoose(false) }
        ChatInfoAction(
            Icons.Outlined.Block, stringResource(R.string.connection_block_named, person.name), OliveTint.Clay,
            enabled = true, modifier = Modifier.testTag("connection_block"),
        ) { onChoose(true) }
    }
}

/**
 * Asks before a removal and says how it ended. It draws nothing over a cover or a locked screen.
 *
 * @param session Shared session view model owning the connections.
 */
@Composable
internal fun ConnectionDialogs(session: SessionViewModel) {
    val state = session.runtime.connections
    if (!state.open) return
    val asking = state.asking
    val result = state.result
    val choosing = state.choosing
    when {
        asking != null -> ConnectionQuestion(
            asking, session.accountRole, state.working, state.unfinished, state::dismiss,
        ) { state.confirm { endCallWith(session, it.person.uid) } }
        result != null -> ConnectionDone(result, state::closeResult)
        choosing != null -> AlertDialog(
            onDismissRequest = { state.choosing = null },
            title = { Text(choosing.name) },
            text = { DialogText { ConnectionActions(choosing, removable = true) { state.ask(choosing, it) } } },
            confirmButton = {
                TextButton({ state.choosing = null }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private fun endCallWith(session: SessionViewModel, otherUid: String) {
    val uid = session.coverAccountId ?: return
    val call = when (val state = session.calls.state.value) {
        is VoipSessionState.Active -> state.call
        is VoipSessionState.Connecting -> state.call
        else -> null
    } ?: return
    if (call.conversationId in listOf("$uid--$otherUid", "$otherUid--$uid")) session.calls.finish(uid, call.callId)
}

@Composable
private fun DialogText(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
) {
    // A dialog covers the page's own Quick Exit. First, so that it is seen without scrolling.
    LocalQuickExit.current?.let { OliveSheetQuickExit(it) }
    content()
}

/** Says everything that ends, before it happens. */
@Composable
internal fun ConnectionQuestion(
    request: ConnectionRequest,
    role: AccountRole,
    working: Boolean,
    unfinished: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val name = request.person.name
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(if (request.block) R.string.connection_block_title else R.string.connection_remove_title, name)) },
        text = {
            DialogText {
                if (unfinished) Text(
                    stringResource(R.string.connection_unfinished),
                    Modifier.semantics { liveRegion = LiveRegionMode.Assertive }.testTag("connection_unfinished"),
                    color = MaterialTheme.colorScheme.error,
                )
                if (working) {
                    Text(stringResource(R.string.connection_working), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Text(stringResource(R.string.connection_ends_intro), style = MaterialTheme.typography.titleSmall)
                listOf(
                    R.string.connection_ends_location, R.string.connection_ends_chat, R.string.connection_ends_plan,
                    R.string.connection_ends_files, R.string.connection_ends_tickets, R.string.connection_ends_checkin,
                    R.string.connection_ends_invite,
                ).forEach { Text("\u2022 " + stringResource(it)) }
                if (request.block) Text(stringResource(R.string.connection_block_effect))
                Text(stringResource(R.string.connection_groups_stay))
                if (role == AccountRole.USER) Text(stringResource(R.string.connection_sos))
                Text(stringResource(R.string.connection_not_told))
                Text(stringResource(R.string.connection_safety), style = MaterialTheme.typography.titleSmall)
            }
        },
        confirmButton = {
            Button(onConfirm, Modifier.heightIn(min = 48.dp).testTag("connection_confirm"), enabled = !working) {
                Text(
                    stringResource(
                        when {
                            unfinished -> R.string.connection_try_again
                            request.block -> R.string.connection_block
                            else -> R.string.connection_remove
                        }
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onCancel, Modifier.heightIn(min = 48.dp).testTag("connection_cancel"), enabled = !working) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
internal fun ConnectionDone(result: ConnectionResult, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = {
        Text(
            stringResource(
                if (result.request.block) R.string.connection_blocked_done else R.string.connection_removed_done, result.request.person.name,
            )
        )
    },
    text = {
        DialogText {
            when (result.end.checkIn) {
                CheckInAfterRemoval.NOBODY_LEFT -> R.string.connection_done_nobody
                CheckInAfterRemoval.FEWER_PEOPLE -> R.string.connection_done_fewer
                CheckInAfterRemoval.UNCHANGED -> null
            }?.let { Text(stringResource(it), Modifier.testTag("connection_done_checkin"), color = MaterialTheme.colorScheme.error) }
            if (result.end.groups.isEmpty()) Text(stringResource(R.string.connection_done_no_groups)) else {
                Text(stringResource(R.string.connection_done_groups), style = MaterialTheme.typography.titleSmall)
                result.end.groups.forEach { Text("\u2022 " + it.joinToString(", ")) }
                Text(stringResource(R.string.connection_done_leave))
            }
        }
    },
    confirmButton = {
        Button(onClose, Modifier.heightIn(min = 48.dp).testTag("connection_done")) { Text(stringResource(android.R.string.ok)) }
    },
)

/** The people this account blocked, in the private settings. */
@Composable
internal fun BlockedPeopleList(
    people: List<ConnectionPerson>?, loadFailed: Boolean, enabled: Boolean, onRetry: () -> Unit, onUnblock: (ConnectionPerson) -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
    Text(stringResource(R.string.connection_blocked_help))
    if (loadFailed) {
        Text(
            stringResource(R.string.connection_blocked_load_failed), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
        OutlinedButton(onRetry, Modifier.heightIn(min = 48.dp).testTag("blocked_retry")) { Text(stringResource(R.string.retry)) }
    } else if (people == null) Text(stringResource(R.string.connection_blocked_loading))
    else if (people.isEmpty()) Text(stringResource(R.string.connection_blocked_empty))
    people?.forEach { person ->
        OutlinedButton(
            { onUnblock(person) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("unblock_${person.uid}"), enabled = enabled,
        ) { Text(stringResource(R.string.connection_unblock_named, person.name)) }
    }
}
