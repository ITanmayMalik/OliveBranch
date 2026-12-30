// Sharing without an end: the switch next to each name, the question before it, and what is shown while it is on.
package com.olive.app.ui.users.user.location

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.location.LocationSharingDataSource
import com.olive.app.data.location.ServerClock
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.messaging.Friend
import com.olive.app.location.AlwaysLocationSharing
import com.olive.app.location.AlwaysShare
import com.olive.app.location.AlwaysShareRow
import com.olive.app.location.AlwaysStatus
import com.olive.app.location.LiveLocationService
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveSheetQuickExit
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveSwitch
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.failureText
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/** Turns sharing without an end on and off, and keeps its real state for the location page. */
internal class AlwaysSharingController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: LocationSharingDataSource?,
) {
    var shares by mutableStateOf(emptyList<AlwaysShare>())
        private set

    /** The contact who is being turned on now. */
    var working by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var ownerUid = ""
    private var subscription: ChatSubscription? = null
    private var following: Job? = null

    fun open(configuration: LocationMapConfiguration) {
        close()
        if (configuration.localMode || configuration.profile.role != AccountRole.USER) return
        val uid = configuration.identity.uid
        ownerUid = uid
        val rows = MutableStateFlow<List<AlwaysShareRow>?>(null)
        subscription = repository?.observeAlwaysShares(uid) { rows.value = it }
        // Silence brings no event, so the state is also worked out again from time to time.
        val ticks = flow { while (true) { emit(Unit); delay(15.seconds) } }
        following = scope.launch {
            combine(
                AlwaysLocationSharing.changes, LiveLocationService.running, rows, ticks, snapshotFlow { working },
            ) { _, running, server, _, _ -> running to server }
                .collect { (running, server) -> show(uid, running, server) }
        }
    }

    private fun show(uid: String, running: Boolean, server: List<AlwaysShareRow>?) {
        val on = AlwaysLocationSharing.on(context, uid)
        shares = AlwaysLocationSharing.describe(on, AlwaysLocationSharing.removing(context, uid), server, running, ServerClock.now())
            // A contact who is still being turned on is not on, and not being turned off either.
            .filter { it.contactUid != working || it.contactUid in on }
        if (server == null || working != null) return
        // Turned off or taken over on another phone.
        on.filter { (contact, id) -> server.none { it.contactUid == contact && it.shareId == id } }
            .forEach { (contact, id) -> AlwaysLocationSharing.refused(context, uid, contact, id) }
    }

    fun close() {
        subscription?.close()
        subscription = null
        following?.cancel()
        following = null
        shares = emptyList()
        error = null
    }

    fun turnOn(
        configuration: LocationMapConfiguration, friend: Friend, requestPermission: suspend () -> Boolean,
        permissionError: String, startError: String,
    ) {
        if (working != null || configuration.localMode) return
        working = friend.uid
        error = null
        scope.launch {
            try {
                if (!requestPermission()) {
                    error = permissionError
                    return@launch
                }
                val uid = configuration.identity.uid
                AlwaysLocationSharing.start(context, uid, configuration.profile.fullName, friend.uid) { id ->
                    checkNotNull(repository).openAlwaysShare(uid, friend, id)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = if ("Contact encryption" in failure.message.orEmpty()) context.getString(R.string.ft_contact_not_ready)
                else context.failureText(startError, failure)
            } finally {
                working = null
            }
        }
    }

    fun turnOff(contacts: List<AlwaysShare>) {
        val uid = ownerUid.ifBlank { return }
        contacts.forEach { AlwaysLocationSharing.stop(context, uid, it.contactUid, it.shareId) }
    }
}

/** What the switches in the list of contacts need. */
internal class AlwaysToggles(
    val shares: Map<String, AlwaysShare>,
    val enabled: Boolean,
    val error: String?,
    val onTurnOn: (Friend) -> Unit,
    val onTurnOff: (AlwaysShare) -> Unit,
)

/** Contacts with the same state share one line. */
internal class AlwaysLine(val names: List<String>, val status: AlwaysStatus, val updatedAt: Long, val onStop: () -> Unit)

internal fun alwaysLines(shares: List<AlwaysShare>, nameOf: (String) -> String, onStop: (List<AlwaysShare>) -> Unit) =
    shares.groupBy { it.status }.toSortedMap().map { (status, group) ->
        // The oldest time, so the line never sounds better than it is for one of them.
        AlwaysLine(group.map { nameOf(it.contactUid) }, status, group.minOf { it.updatedAt }) { onStop(group) }
    }

/** True while the switch is on, which also means one tap turns it off. */
internal val AlwaysShare.turnedOn get() = status != AlwaysStatus.REMOVING

@get:StringRes
internal val AlwaysStatus.shortLabel get() = when (this) {
    AlwaysStatus.ON -> R.string.location_always_short_on
    AlwaysStatus.SILENT -> R.string.location_always_short_silent
    AlwaysStatus.PAUSED -> R.string.location_always_short_paused
    AlwaysStatus.ELSEWHERE -> R.string.location_always_short_elsewhere
    AlwaysStatus.REMOVING -> R.string.location_always_short_removing
}

@Composable
internal fun AlwaysSwitch(name: String, friend: Friend, share: AlwaysShare?, always: AlwaysToggles) {
    val label = stringResource(R.string.location_always_switch, name)
    if (LocalDensity.current.fontScale < LARGE_TEXT_SCALE) {
        Text(stringResource(R.string.location_always_label), style = MaterialTheme.typography.labelMedium, color = Muted)
    }
    OliveSwitch(
        checked = share?.turnedOn == true,
        onCheckedChange = { on ->
            if (on) always.onTurnOn(friend) else share?.let(always.onTurnOff)
        },
        // Turning off is always possible, also while something else is still starting.
        enabled = always.enabled || share?.turnedOn == true,
        modifier = Modifier.testTag("location_always_${friend.uid}").semantics { contentDescription = label },
    )
}

/** Says for one group of contacts what they can see now, with one tap to turn it off. */
@Composable
internal fun AlwaysSharingLine(line: AlwaysLine) {
    val names = line.names.joinToString(stringResource(R.string.maps_name_separator))
    val time = formatShareTime(ServerClock.toDevice(line.updatedAt).takeIf { line.updatedAt > 0L } ?: 0L)
    val title = when (line.status) {
        AlwaysStatus.ON -> R.string.location_always_on
        AlwaysStatus.SILENT -> R.string.location_always_silent
        AlwaysStatus.PAUSED -> R.string.location_always_paused
        AlwaysStatus.ELSEWHERE -> R.string.location_always_elsewhere
        AlwaysStatus.REMOVING -> R.string.location_always_removing
    }
    Column(Modifier.fillMaxWidth().testTag("location_always_line"), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
        Text(stringResource(title, names), style = MaterialTheme.typography.titleMedium)
        when (line.status) {
            AlwaysStatus.PAUSED -> AlwaysDetail(stringResource(R.string.location_always_paused_help))
            AlwaysStatus.REMOVING -> AlwaysDetail(stringResource(R.string.location_always_removing_help))
            else -> Unit
        }
        if (line.status != AlwaysStatus.REMOVING) AlwaysDetail(
            when {
                time.isEmpty() -> stringResource(R.string.location_always_nothing_sent)
                line.status == AlwaysStatus.ON -> stringResource(R.string.location_always_sent, time)
                else -> stringResource(R.string.location_always_last_known, time)
            },
        )
        if (line.status != AlwaysStatus.REMOVING) {
            val label = stringResource(R.string.location_always_turn_off_description, names)
            OliveButton(
                onClick = line.onStop,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("location_always_turn_off")
                    .semantics { contentDescription = label },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(stringResource(R.string.location_always_turn_off)) }
        }
    }
}

@Composable
private fun AlwaysDetail(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = Muted)

/** Asks before a contact gets the location without an end, and says honestly when Android interrupts it. */
@Composable
internal fun AlwaysShareDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val context = LocalContext.current
    val quickExit = LocalQuickExit.current
    val survivesRestart = remember { AlwaysLocationSharing.mayStart(context, inBackground = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = oliveBlockShape(),
        containerColor = RaisedPaper,
        title = { Text(stringResource(R.string.location_always_ask, name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                Text(stringResource(R.string.location_always_ask_see, name))
                Text(stringResource(R.string.location_always_ask_last))
                Text(
                    stringResource(
                        if (survivesRestart) R.string.location_always_ask_restart else R.string.location_always_ask_restart_stops,
                    ),
                    Modifier.testTag("location_always_restart"),
                )
                Text(stringResource(R.string.location_always_ask_version))
                quickExit?.let { OliveSheetQuickExit(it) }
            }
        },
        confirmButton = {
            OliveButton(onClick = onConfirm, modifier = Modifier.testTag("location_always_confirm")) {
                Text(stringResource(R.string.location_always_confirm))
            }
        },
        dismissButton = { OliveTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
