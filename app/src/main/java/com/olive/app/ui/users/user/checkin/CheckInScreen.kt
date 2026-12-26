// Sets up, follows and ends the check-in timer.
package com.olive.app.ui.users.user.checkin

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.olive.app.R
import com.olive.app.data.checkin.CHECK_IN_DURATIONS
import com.olive.app.data.checkin.CHECK_IN_EXTRA_MINUTES
import com.olive.app.data.checkin.CHECK_IN_MAX_NOTE
import com.olive.app.data.checkin.CHECK_IN_MAX_PEOPLE
import com.olive.app.data.checkin.CheckIn
import com.olive.app.data.checkin.CheckInReminders
import com.olive.app.data.checkin.CheckInState
import com.olive.app.data.checkin.CheckInStore
import com.olive.app.data.checkin.minutesUntil
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.oliveFilterChipBorder
import com.olive.app.ui.shared.oliveFilterChipColors
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.Heading
import com.olive.app.ui.users.shared.navigation.LocalSafeSystemLauncher
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.account.SettingsSwitchRow
import com.olive.app.ui.users.user.dashboard.LocalLocationPermissionRequest
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.delay

/** One page for the whole timer: setting it up, watching it run, and what happened after it ran out. */
@Composable
internal fun CheckInScreen(session: SessionViewModel) {
    FormColumn {
        IconButton(onClick = session.navigation::back, modifier = Modifier.testTag("check_in_back")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ui_previous_safe_page))
        }
        Heading(stringResource(R.string.fb_checkin_title), stringResource(R.string.fb_checkin_subtitle))
        if (session.localMode) OliveNotice(
            stringResource(R.string.fb_checkin_local_mode), Modifier.testTag("check_in_unavailable"),
            Icons.Outlined.CloudOff, OliveTileColor.Honey,
        ) else CheckInContent(session)
    }
}

@Composable
private fun CheckInContent(session: SessionViewModel) {
    val context = LocalContext.current
    val askForLocation = LocalLocationPermissionRequest.current
    val controller = remember(session) { CheckInController(session, context.applicationContext) }
    val changes by CheckInStore.changes.collectAsState()
    val saved = remember(changes) { CheckInStore.saved(context) }
    DisposableEffect(controller) {
        session.messages.ensureMessagingObservation()
        controller.observe()
        onDispose { controller.stopObserving() }
    }
    val server = controller.current
    // Offline after a restart, this phone still knows that a timer is running.
    val timer = server ?: saved?.takeIf { !controller.loaded && it.uid == session.coverAccountId }
        ?.let { CheckIn(it.id, CheckInState.ACTIVE, it.dueAt) }
    val seen = remember(changes, timer?.id) { timer != null && CheckInStore.hasSeen(context, timer.id) }

    controller.problem?.let {
        AccessibleMessage(it, modifier = Modifier.testTag("check_in_problem"), color = MaterialTheme.colorScheme.error)
    }
    controller.message?.let {
        OliveNotice(it, Modifier.testTag("check_in_message"), Icons.Outlined.CheckCircle)
    }
    when {
        timer != null && timer.state == CheckInState.ACTIVE -> CheckInRunning(
            dueText = controller.clock(timer.dueAt), dueAt = timer.dueAt,
            people = controller.names(timer.recipients), confirmed = controller.loaded,
            ending = saved != null && saved.ending && saved.id == timer.id, busy = controller.busy,
            onOk = { controller.end(timer, CheckInState.OK) },
            onExtend = { controller.extend(timer) },
            onCancel = { controller.end(timer, CheckInState.CANCELLED) },
        )
        timer != null && timer.state == CheckInState.SENT && !seen -> CheckInSent(
            sentTo = controller.names(timer.sentTo), missed = controller.names(timer.missed), busy = controller.busy,
            onTellOk = { controller.tellEveryoneOk(timer) }, onClose = { controller.close(timer) },
        )
        else -> CheckInSetup(
            people = checkInPeople(session.messages.friends, session.messages.conversations),
            liveMapActive = session.locationMap.state.liveActive, busy = controller.busy,
            clock = controller::clock, onProblem = { controller.problem = it },
            onContacts = { session.navigation.openSafePage(SafePage.Contacts) },
            onStart = { controller.start(it, askForLocation) },
        )
    }
    ReminderNote(context)
}

/** Shows exactly what the disguised reminder looks like, and warns when the phone would hide it. */
@Composable
private fun ReminderNote(context: Context) {
    val openSystem = LocalSafeSystemLauncher.current
    var allowed by remember { mutableStateOf(true) }
    LifecycleResumeEffect(context) {
        allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }
    if (allowed) OliveNotice(
        stringResource(
            R.string.fb_checkin_reminder_body, stringResource(CheckInReminders.reminderText(context)),
            stringResource(R.string.fb_checkin_cover_done), stringResource(R.string.fb_checkin_cover_later),
        ),
        Modifier.testTag("check_in_reminder_note"), Icons.Outlined.Info,
        title = stringResource(R.string.fb_checkin_reminder_title),
    ) else OliveNotice(
        stringResource(R.string.fb_checkin_notifications_off), Modifier.testTag("check_in_notifications_off"),
        Icons.Outlined.NotificationsOff, OliveTileColor.Rose,
    ) {
        OutlinedButton({
            openSystem(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }, Modifier.testTag("check_in_allow_notifications")) { Text(stringResource(R.string.fb_checkin_notifications_button)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CheckInSetup(
    people: List<CheckInPerson>,
    liveMapActive: Boolean,
    busy: Boolean,
    clock: (Long) -> String,
    onProblem: (String?) -> Unit,
    onContacts: () -> Unit,
    onStart: (CheckInRequest) -> Unit,
) {
    val context = LocalContext.current
    var minutes by remember { mutableStateOf<Int?>(CHECK_IN_DURATIONS[1]) }
    var time by remember { mutableStateOf<LocalTime?>(null) }
    var pickingTime by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var note by remember { mutableStateOf("") }
    var place by remember { mutableStateOf(false) }
    var liveMap by remember { mutableStateOf(false) }

    OliveSection(title = stringResource(R.string.fb_checkin_when)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            CHECK_IN_DURATIONS.forEach { choice ->
                TimeChip(durationText(choice), minutes == choice, "check_in_minutes_$choice") { minutes = choice; time = null }
            }
            val picked = time?.let { minutesUntil(it, System.currentTimeMillis(), ZoneId.systemDefault()) }
            TimeChip(
                picked?.let { stringResource(R.string.fb_checkin_at, clock(System.currentTimeMillis() + it * 60_000L)) }
                    ?: stringResource(R.string.fb_checkin_pick_time),
                time != null, "check_in_pick_time",
            ) { pickingTime = true }
        }
    }
    OliveSection(title = stringResource(R.string.fb_checkin_who)) {
        if (people.isEmpty()) OliveNotice(
            stringResource(R.string.fb_checkin_no_people), Modifier.testTag("check_in_no_people"), Icons.Outlined.People,
        ) {
            OutlinedButton(onContacts, Modifier.testTag("check_in_open_contacts")) { Text(stringResource(R.string.safe_contacts)) }
        }
        people.forEachIndexed { index, person ->
            val selected = person.friend.uid in chosen
            OliveRow(
                title = person.friend.username,
                modifier = Modifier.toggleable(selected, enabled = person.ready, role = Role.Checkbox) { add ->
                    chosen = if (add) chosen + person.friend.uid else chosen - person.friend.uid
                }.testTag("check_in_person_${person.friend.uid}"),
                subtitle = if (person.ready) null else stringResource(R.string.fb_checkin_reason_no_chat),
                icon = Icons.Outlined.Person, iconTint = OliveTileColor.Honey, enabled = person.ready,
                divider = index < people.lastIndex,
                trailing = { Checkbox(checked = selected, onCheckedChange = null, enabled = person.ready) },
            )
        }
    }
    OliveSection(title = stringResource(R.string.fb_checkin_what), footer = stringResource(R.string.fb_checkin_private)) {
        SettingsSwitchRow(
            stringResource(R.string.fb_checkin_place), Icons.Outlined.LocationOn, OliveTileColor.Teal, place,
            "check_in_place", stringResource(R.string.fb_checkin_place_info),
        ) { place = it }
        SettingsSwitchRow(
            stringResource(R.string.fb_checkin_live), Icons.Outlined.Map, OliveTileColor.Sky, liveMap && !liveMapActive,
            "check_in_live", stringResource(if (liveMapActive) R.string.fb_checkin_live_on else R.string.fb_checkin_live_info),
            enabled = !liveMapActive, divider = false,
        ) { liveMap = it }
    }
    OutlinedTextField(
        value = note, onValueChange = { note = it.take(CHECK_IN_MAX_NOTE) },
        modifier = Modifier.fillMaxWidth().testTag("check_in_note"),
        label = { Text(stringResource(R.string.fb_checkin_note)) }, minLines = 2, colors = oliveTextFieldColors(),
    )
    Button(
        {
            // The picked clock time is measured again now, because the page may have been open for a while.
            val length = time?.let { minutesUntil(it, System.currentTimeMillis(), ZoneId.systemDefault()) } ?: minutes.takeIf { time == null }
            val friends = people.filter { it.ready && it.friend.uid in chosen }.map { it.friend }
            when {
                length == null -> onProblem(context.getString(R.string.fb_checkin_reason_time))
                friends.isEmpty() -> onProblem(context.getString(R.string.fb_checkin_error_nobody))
                friends.size > CHECK_IN_MAX_PEOPLE -> onProblem(context.getString(R.string.fb_checkin_reason_people))
                else -> onStart(CheckInRequest(length, friends, note, place, liveMap && !liveMapActive))
            }
        },
        Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("check_in_start"), enabled = !busy,
    ) { Text(stringResource(if (busy) R.string.fb_checkin_starting else R.string.fb_checkin_start)) }
    if (pickingTime) TimeSheet(time, onDismiss = { pickingTime = false }) {
        time = it
        pickingTime = false
    }
}

@Composable
private fun TimeChip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) = FilterChip(
    selected = selected, onClick = onClick, label = { Text(label) },
    modifier = Modifier.heightIn(min = 48.dp).testTag(tag),
    shape = OlivePill, colors = oliveFilterChipColors(), border = oliveFilterChipBorder(selected),
)

@Composable
private fun durationText(minutes: Int): String =
    if (minutes < 60) stringResource(R.string.map_fb_duration_minutes, minutes)
    else stringResource(R.string.map_fb_duration_hours, minutes / 60)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeSheet(current: LocalTime?, onDismiss: () -> Unit, onChosen: (LocalTime) -> Unit) {
    val context = LocalContext.current
    val start = remember { current ?: LocalTime.now().plusHours(1) }
    val picker = rememberTimePickerState(start.hour, start.minute, DateFormat.is24HourFormat(context))
    val chosen = LocalTime.of(picker.hour, picker.minute)
    val valid = minutesUntil(chosen, System.currentTimeMillis(), ZoneId.systemDefault()) != null
    OliveSheet(onDismiss = onDismiss, title = stringResource(R.string.select_time)) {
        Column(
            Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            TimeInput(state = picker)
            if (!valid) AccessibleMessage(
                stringResource(R.string.fb_checkin_reason_time), modifier = Modifier.testTag("check_in_time_error"),
                color = MaterialTheme.colorScheme.error,
            )
            Button(
                { onChosen(chosen) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("check_in_time_apply"), enabled = valid,
            ) { Text(stringResource(R.string.apply)) }
        }
    }
}

@Composable
internal fun CheckInRunning(
    dueText: String,
    dueAt: Long,
    people: String,
    confirmed: Boolean,
    ending: Boolean,
    busy: Boolean,
    onOk: () -> Unit,
    onExtend: () -> Unit,
    onCancel: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(dueAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(15_000)
        }
    }
    val late = now >= dueAt
    OliveNotice(
        when {
            late -> stringResource(R.string.fb_checkin_running_late)
            people.isBlank() -> stringResource(R.string.fb_checkin_running_body_offline, dueText)
            else -> stringResource(R.string.fb_checkin_running_body, dueText, people)
        },
        Modifier.testTag("check_in_running"), Icons.Outlined.Timer, if (late) OliveTileColor.Rose else OliveTileColor.Sky,
        title = stringResource(R.string.fb_checkin_running_title),
    )
    if (ending) OliveNotice(
        stringResource(R.string.fb_checkin_ending), Modifier.testTag("check_in_ending"),
        Icons.Outlined.WarningAmber, OliveTileColor.Rose,
    ) else if (!confirmed) OliveNotice(
        stringResource(R.string.fb_checkin_unconfirmed), Modifier.testTag("check_in_offline"),
        Icons.Outlined.CloudOff, OliveTileColor.Honey,
    )
    Button(onOk, Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("check_in_ok"), enabled = !busy) {
        Text(stringResource(R.string.fb_checkin_ok), style = MaterialTheme.typography.titleLarge)
    }
    OutlinedButton(onExtend, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("check_in_extend"), enabled = !busy) {
        Text(stringResource(R.string.fb_checkin_extend, CHECK_IN_EXTRA_MINUTES))
    }
    TextButton(onCancel, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("check_in_cancel"), enabled = !busy) {
        Text(stringResource(R.string.fb_checkin_cancel))
    }
}

@Composable
internal fun CheckInSent(sentTo: String, missed: String, busy: Boolean, onTellOk: () -> Unit, onClose: () -> Unit) {
    OliveNotice(
        if (sentTo.isBlank()) stringResource(R.string.fb_checkin_sent_nobody) else stringResource(R.string.fb_checkin_sent_body, sentTo),
        Modifier.testTag("check_in_sent"), Icons.Outlined.WarningAmber, OliveTileColor.Rose,
        title = stringResource(R.string.fb_checkin_sent_title),
    )
    if (missed.isNotBlank()) OliveNotice(
        stringResource(R.string.fb_checkin_sent_missed, missed), Modifier.testTag("check_in_missed"),
        Icons.Outlined.Info, OliveTileColor.Honey,
    )
    if (sentTo.isNotBlank()) Button(
        onTellOk, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("check_in_tell_ok"), enabled = !busy,
    ) { Text(stringResource(R.string.fb_checkin_tell_ok)) }
    OutlinedButton(onClose, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("check_in_close"), enabled = !busy) {
        Text(stringResource(R.string.close))
    }
}
