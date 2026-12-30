// Users and safe contacts: the block list in the private settings.
package com.olive.app.ui.users.user.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.OliveSheetQuickExit
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.users.shared.messaging.BlockedPeopleList
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlinx.coroutines.launch

/** @param session Shared session view model owning the connections. */
@Composable
internal fun BlockedPeopleSection(session: SessionViewModel) {
    val state = session.runtime.connections
    val scope = rememberCoroutineScope()
    LaunchedEffect(session.coverAccountId) { state.refreshBlocked() }
    BlockedPeopleList(state.blocked, state.loadFailed, !state.working, { scope.launch { state.refreshBlocked() } }) {
        state.unblocking = it
    }
    val person = state.unblocking ?: return
    AlertDialog(
        onDismissRequest = { if (!state.working) state.unblocking = null },
        title = { Text(stringResource(R.string.connection_unblock_title, person.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                LocalQuickExit.current?.let { OliveSheetQuickExit(it) }
                Text(stringResource(R.string.connection_unblock_effect))
                if (state.unblockFailed) Text(
                    stringResource(R.string.connection_unblock_failed),
                    Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = MaterialTheme.colorScheme.error,
                )
            }
        },
        confirmButton = {
            Button({ state.unblock(person) }, Modifier.heightIn(min = 48.dp).testTag("unblock_confirm"), enabled = !state.working) {
                Text(stringResource(R.string.connection_unblock))
            }
        },
        dismissButton = {
            TextButton({ state.unblocking = null }, Modifier.heightIn(min = 48.dp), enabled = !state.working) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
