// Sets up, follows and ends the check-in timer.
package com.olive.app.ui.users.user.checkin

import androidx.compose.ui.platform.LocalResources
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.Icons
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
import com.olive.app.ui.shared.OliveFilterChip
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
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveArrive
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveProgressTrack
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.oliveAppear
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.shared.oliveFilterChipBorder
import com.olive.app.ui.shared.oliveFilterChipColors
import com.olive.app.ui.shared.oliveFreshen
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.shared.rememberOliveMotion
import com.olive.app.ui.users.user.dashboard.PrivateFormPage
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
    PrivateFormPage(
        stringResource(R.string.fb_checkin_title), session.navigation::back, "check_in_back",
        stringResource(R.string.fb_checkin_subtitle),
    ) {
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
        timer != null && timer.state == CheckInState.ACTIVE -> {
            if (timer.removed.isNotEmpty()) CheckInFewerPeople(controller.names(timer.recipients))
            CheckInRunning(
                dueText = controller.clock(timer.dueAt), dueAt = timer.dueAt,
                people = controller.names(timer.recipients), confirmed = controller.loaded,
                ending = saved != null && saved.ending && saved.id == timer.id, busy = controller.busy,
                onOk = { controller.end(timer, CheckInState.OK) },
                onExtend = { controller.extend(timer) },
                onCancel = { controller.end(timer, CheckInState.CANCELLED) },
            )
        }
        timer != null && timer.state == CheckInState.SENT && !seen -> CheckInSent(
            outcomes = controller.outcomes(timer), busy = controller.busy,
            onHotlines = { session.navigation.openSafePage(SafePage.Hotlines) }, onTellOk = { controller.tellEveryoneOk(timer) }, onClose = { controller.close(timer) },
        )
        else -> {
            if (timer != null && timer.nobodyLeft && !seen) CheckInNobodyLeft { controller.close(timer) }
            CheckInSetup(
                people = checkInPeople(session.messages.friends, session.messages.conversations),
                liveMapActive = session.locationMap.state.liveActive, busy = controller.busy,
                clock = controller::clock, onProblem = { controller.problem = it },
                onContacts = { session.navigation.openSafePage(SafePage.Contacts) },
                onStart = { controller.start(it, askForLocation) },
                reach = controller.reach, onChosen = controller::checkReach,
            )
        }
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
    reach: Map<String, Boolean?> = emptyMap(),
    onChosen: (String) -> Unit = {},
) {
    val resources = LocalResources.current
    var minutes by remember { mutableStateOf<Int?>(CHECK_IN_DURATIONS[1]) }
    var time by remember { mutableStateOf<LocalTime?>(null) }
    var pickingTime by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var note by remember { mutableStateOf("") }
    var place by remember { mutableStateOf(false) }
    var liveMap by remember { mutableStateOf(false) }

    OliveSection(Modifier.oliveAppear(0), title = stringResource(R.string.fb_checkin_when)) {
        FlowRow(
            Modifier.padding(OliveSpace.md),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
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
    OliveSection(Modifier.oliveAppear(1), title = stringResource(R.string.fb_checkin_who)) {
        if (people.isEmpty()) OliveNotice(
            stringResource(R.string.fb_checkin_no_people),
            Modifier.padding(OliveSpace.sm).testTag("check_in_no_people"),
            Icons.Outlined.People,
        ) {
            OutlinedButton(onContacts, Modifier.testTag("check_in_open_contacts")) { Text(stringResource(R.string.safe_contacts)) }
        }
        people.forEachIndexed { index, person ->
            val selected = person.friend.uid in chosen
            OliveRow(
                title = person.friend.username,
                modifier = Modifier.toggleable(selected, enabled = person.ready, role = Role.Checkbox) { add ->
                    chosen = if (add) chosen + person.friend.uid else chosen - person.friend.uid
                    if (add) onChosen(person.friend.uid)
                }.testTag("check_in_person_${person.friend.uid}"),
                subtitle = if (person.ready) null else stringResource(R.string.fb_checkin_reason_no_chat),
                icon = Icons.Outlined.Person, iconTint = OliveTileColor.Honey, enabled = person.ready,
                divider = index < people.lastIndex,
                trailing = { Checkbox(checked = selected, onCheckedChange = null, enabled = person.ready) },
            )
        }
        CheckInReachWarning(people.filter { it.friend.uid in chosen }.map { it.friend }, reach)
    }
    OliveSection(Modifier.oliveAppear(2), title = stringResource(R.string.fb_checkin_what), footer = stringResource(R.string.fb_checkin_private)) {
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
        modifier = Modifier.fillMaxWidth().oliveAppear(3).testTag("check_in_note"),
        label = { Text(stringResource(R.string.fb_checkin_note)) },
        minLines = 2,
        shape = MaterialTheme.shapes.large,
        colors = oliveTextFieldColors(),
    )
    Button(
        {
            // The picked clock time is measured again now, because the page may have been open for a while.
            val length = time?.let { minutesUntil(it, System.currentTimeMillis(), ZoneId.systemDefault()) } ?: minutes.takeIf { time == null }
            val friends = people.filter { it.ready && it.friend.uid in chosen }.map { it.friend }
            when {
                length == null -> onProblem(resources.getString(R.string.fb_checkin_reason_time))
                friends.isEmpty() -> onProblem(resources.getString(R.string.fb_checkin_error_nobody))
                friends.size > CHECK_IN_MAX_PEOPLE -> onProblem(resources.getString(R.string.fb_checkin_reason_people))
                else -> onStart(CheckInRequest(length, friends, note, place, liveMap && !liveMapActive))
            }
        },
        Modifier.fillMaxWidth().heightIn(min = 56.dp).oliveAppear(4).testTag("check_in_start"), enabled = !busy,
    ) { Text(stringResource(if (busy) R.string.fb_checkin_starting else R.string.fb_checkin_start), fontWeight = FontWeight.SemiBold) }
    if (pickingTime) TimeSheet(time, onDismiss = { pickingTime = false }) {
        time = it
        pickingTime = false
    }
}

@Composable
private fun TimeChip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) = OliveFilterChip(
    selected = selected, onClick = onClick, label = { Text(label) },
    modifier = Modifier.heightIn(min = 48.dp).testTag(tag),
    shape = OlivePill, colors = oliveFilterChipColors(selected), border = oliveFilterChipBorder(selected),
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
    OliveSheet(
        onDismiss = onDismiss, title = stringResource(R.string.select_time),
        quickExit = com.olive.app.ui.users.shared.navigation.LocalQuickExit.current,
    ) {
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
    CheckInRing(dueAt = dueAt, now = now, late = late)
    OliveNotice(
        when {
            late -> stringResource(R.string.fb_checkin_running_late)
            people.isBlank() -> stringResource(R.string.fb_checkin_running_body_offline, dueText)
            else -> stringResource(R.string.fb_checkin_running_body, dueText, people)
        },
        Modifier.oliveAppear(1).testTag("check_in_running"), Icons.Outlined.Timer, if (late) OliveTileColor.Rose else OliveTileColor.Sky,
        title = stringResource(R.string.fb_checkin_running_title),
    )
    if (ending) OliveNotice(
        stringResource(R.string.fb_checkin_ending), Modifier.testTag("check_in_ending"),
        Icons.Outlined.WarningAmber, OliveTileColor.Rose,
    ) else if (!confirmed) OliveNotice(
        stringResource(R.string.fb_checkin_unconfirmed), Modifier.testTag("check_in_offline"),
        Icons.Outlined.CloudOff, OliveTileColor.Honey,
    )
    Button(onOk, Modifier.fillMaxWidth().heightIn(min = 68.dp).oliveAppear(2).testTag("check_in_ok"), enabled = !busy) {
        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(24.dp))
        Spacer(Modifier.width(OliveSpace.sm))
        Text(stringResource(R.string.fb_checkin_ok), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
    OutlinedButton(onExtend, Modifier.fillMaxWidth().heightIn(min = 48.dp).oliveAppear(3).testTag("check_in_extend"), enabled = !busy) {
        Text(stringResource(R.string.fb_checkin_extend, CHECK_IN_EXTRA_MINUTES))
    }
    TextButton(onCancel, Modifier.fillMaxWidth().heightIn(min = 48.dp).oliveAppear(3).testTag("check_in_cancel"), enabled = !busy) {
        Text(stringResource(R.string.fb_checkin_cancel))
    }
}

/** A full ring is one hour. */
private const val RING_MILLIS = 3_600_000L

/**
 * Time left, inside a ring that empties during the last hour. It means the same whenever the page is opened.
 */
@Composable
private fun CheckInRing(dueAt: Long, now: Long, late: Boolean) {
    val motion = rememberOliveMotion()
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val left = ((dueAt - now).toFloat() / RING_MILLIS).coerceIn(0f, 1f)
    val minutes = ((dueAt - now + 59_999L) / 60_000L).toInt().coerceAtLeast(0)
    // The ring eases to each new value, and jumps when the phone has animations off.
    val fraction by animateFloatAsState(
        targetValue = left,
        animationSpec = if (motion) tween(600, easing = OliveArrive) else snap(),
        label = "Check-in ring",
    )
    val color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val track = OliveProgressTrack
    val shape = oliveBlockShape()
    val readout = listOfNotNull(
        durationText(minutes / 60 * 60).takeIf { minutes >= 60 },
        durationText(minutes % 60).takeIf { minutes % 60 > 0 },
    ).joinToString("\n")
    Surface(
        Modifier.fillMaxWidth().oliveAppear(0).oliveLayer(OliveLevel.Card, shape),
        shape = shape,
        color = ElevatedPaper,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Box(Modifier.size(if (largeText) 156.dp else 196.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                    val stroke = 14.dp.toPx()
                    val inset = stroke / 2f
                    val arc = Size(size.width - stroke, size.height - stroke)
                    val cap = Stroke(width = stroke, cap = StrokeCap.Round)
                    drawArc(track, -90f, 360f, false, Offset(inset, inset), arc, style = cap)
                    drawArc(color, -90f, 360f * fraction, false, Offset(inset, inset), arc, style = cap)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                    Icon(Icons.Outlined.Timer, null, Modifier.size(32.dp), color)
                    if (!late && !largeText && readout.isNotEmpty()) Text(
                        readout,
                        Modifier.oliveFreshen(minutes),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (!late && largeText && readout.isNotEmpty()) Text(
                readout,
                Modifier.oliveFreshen(minutes),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Said until it is read, because the person may still believe that someone will be alerted. */
@Composable
internal fun CheckInNobodyLeft(onClose: () -> Unit) {
    OliveNotice(
        stringResource(R.string.connection_checkin_nobody_body), Modifier.testTag("check_in_nobody_left"),
        Icons.Outlined.WarningAmber, OliveTileColor.Rose, title = stringResource(R.string.connection_checkin_nobody_title),
    ) {
        OutlinedButton(onClose, Modifier.heightIn(min = 48.dp).testTag("check_in_nobody_close")) { Text(stringResource(R.string.close)) }
    }
}

@Composable
internal fun CheckInFewerPeople(people: String) = OliveNotice(
    stringResource(R.string.connection_checkin_fewer_people, people), Modifier.testTag("check_in_fewer_people"),
    Icons.Outlined.WarningAmber, OliveTileColor.Honey,
)
