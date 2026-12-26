// Sets up a fake call that rings on the phone's own call screen, now or later.
package com.olive.app.ui.users.user.fakecall

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RingVolume
import androidx.compose.material3.ExperimentalMaterial3Api
import com.olive.app.ui.shared.OliveFilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.olive.app.R
import com.olive.app.data.fakecall.FAKE_CALL_MAX_NAME
import com.olive.app.data.fakecall.FakeCall
import com.olive.app.data.fakecall.FakeCallDelay
import com.olive.app.data.fakecall.FakeCallFailure
import com.olive.app.data.fakecall.FakeCallNumberProblem
import com.olive.app.data.fakecall.FakeCallScheduler
import com.olive.app.data.fakecall.FakeCallSetup
import com.olive.app.data.fakecall.FakeCallStore
import com.olive.app.data.fakecall.FakeCallTelecom
import com.olive.app.data.fakecall.cleanFakeCallName
import com.olive.app.data.fakecall.cleanFakeCallNumber
import com.olive.app.data.fakecall.fakeCallNumberProblem
import com.olive.app.data.fakecall.fakeCallRingAt
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.oliveAppear
import com.olive.app.ui.shared.oliveFilterChipBorder
import com.olive.app.ui.shared.oliveFilterChipColors
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.users.user.dashboard.PrivateFormPage
import com.olive.app.ui.users.shared.navigation.LocalSafeSystemLauncher
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.time.LocalTime
import java.time.ZoneId

/**
 * One page for the whole feature: the one-time switch, the number, the time and the waiting call.
 *
 * @param session Shared session view model, used only to go back.
 */
@Composable
internal fun FakeCallScreen(session: SessionViewModel) {
    val context = LocalContext.current
    val openSystem = LocalSafeSystemLauncher.current
    val changes by FakeCallStore.changes.collectAsState()
    var resumed by remember { mutableIntStateOf(0) }
    var setup by remember { mutableStateOf<FakeCallSetup?>(null) }
    var number by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var delay by remember { mutableStateOf(FakeCallDelay.Now) }
    var time by remember { mutableStateOf<LocalTime?>(null) }
    var pickingTime by remember { mutableStateOf(false) }
    var numberError by remember { mutableStateOf<Int?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val pending = remember(changes, resumed) { FakeCallStore.pending(context) }
    val lastFailure = remember(changes, resumed) { FakeCallStore.failure(context) }
    val exact = remember(resumed) { FakeCallScheduler.canBeExact(context) }
    // Both switches live in Android settings, so they are read again on every return.
    LifecycleResumeEffect(context) {
        FakeCallScheduler.restore(context)
        setup = FakeCallTelecom.setup(context)
        if (setup == FakeCallSetup.Ready) problem = null
        resumed++
        onPauseOrDispose { }
    }

    fun openCallingAccounts() {
        problem = when {
            !FakeCallTelecom.register(context) -> R.string.fb_fakecall_error_register
            FakeCallTelecom.settingsPages().none(openSystem) -> R.string.fb_fakecall_error_accounts_page
            else -> null
        }
    }

    fun start() {
        val invalid = fakeCallNumberProblem(number) { FakeCallTelecom.isEmergencyNumber(context, it) }
        numberError = invalid?.let(::numberProblemText)
        val now = System.currentTimeMillis()
        val ringAt = fakeCallRingAt(delay, now, time, ZoneId.systemDefault())
        problem = when {
            invalid != null -> null
            setup != FakeCallSetup.Ready -> setupFailure(setup)?.let(::failureText)
            ringAt == null -> R.string.fb_fakecall_error_time
            else -> {
                val call = FakeCall(cleanFakeCallNumber(number), cleanFakeCallName(name), ringAt)
                if (delay == FakeCallDelay.Now) {
                    FakeCallStore.saveFailure(context, null)
                    FakeCallTelecom.ring(context, call.number, call.name)?.let(::failureText)
                } else if (FakeCallScheduler.schedule(context, call)) null else R.string.fb_fakecall_error_save
            }
        }
    }

    PrivateFormPage(
        stringResource(R.string.fb_fakecall_title), session.navigation::back, "fake_call_back",
        stringResource(R.string.fb_fakecall_subtitle),
    ) {
        lastFailure?.let {
            OliveNotice(
                stringResource(failureText(it), FakeCallTelecom.accountLabel(context)),
                Modifier.testTag("fake_call_last_failure"), Icons.Outlined.Info, OliveTileColor.Rose,
                title = stringResource(R.string.fb_fakecall_last_title),
            )
        }
        when (setup) {
            FakeCallSetup.NoTelecom, FakeCallSetup.NoPhoneApp -> OliveNotice(
                stringResource(setupFailure(setup)?.let(::failureText) ?: R.string.fb_fakecall_error_no_telecom),
                Modifier.testTag("fake_call_unavailable"), Icons.Outlined.Info, OliveTileColor.Rose,
            )
            FakeCallSetup.NeedsEnabling -> OliveNotice(
                stringResource(R.string.fb_fakecall_setup_body, FakeCallTelecom.accountLabel(context)),
                Modifier.testTag("fake_call_setup"), Icons.Outlined.RingVolume, OliveTileColor.Honey,
                title = stringResource(R.string.fb_fakecall_setup_title),
            ) {
                Button(::openCallingAccounts, Modifier.testTag("fake_call_open_accounts")) {
                    Text(stringResource(R.string.fb_fakecall_setup_button))
                }
            }
            FakeCallSetup.Ready, null -> Unit
        }
        if (pending != null) PendingCall(context, pending) { FakeCallScheduler.cancel(context) }
        else CallForm(
            number, { number = it; numberError = null }, numberError, name, { name = it.take(FAKE_CALL_MAX_NAME) },
            delay, time,
            onDelay = { delay = it; problem = null; if (it == FakeCallDelay.AtTime) pickingTime = true },
        )
        if (!exact && (pending != null || delay != FakeCallDelay.Now)) OliveNotice(
            stringResource(R.string.fb_fakecall_exact_body), Modifier.testTag("fake_call_exact"),
            Icons.Outlined.Info, OliveTileColor.Honey,
        ) {
            OutlinedButton({
                val page = FakeCallScheduler.exactAlarmPage(context)
                problem = if (page != null && openSystem(page)) null else R.string.fb_fakecall_error_exact_page
            }, Modifier.testTag("fake_call_allow_exact")) { Text(stringResource(R.string.fb_fakecall_exact_button)) }
        }
        problem?.let {
            AccessibleMessage(
                stringResource(it, FakeCallTelecom.accountLabel(context)),
                modifier = Modifier.testTag("fake_call_problem"), color = MaterialTheme.colorScheme.error,
            )
        }
        if (pending == null) Button(
            ::start, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("fake_call_start"),
        ) {
            Text(
                stringResource(if (delay == FakeCallDelay.Now) R.string.fb_fakecall_ring else R.string.fb_fakecall_set),
                fontWeight = FontWeight.SemiBold,
            )
        }
        OliveNotice(
            stringResource(R.string.fb_fakecall_history_body), Modifier.testTag("fake_call_history_note"),
            Icons.Outlined.Info, title = stringResource(R.string.fb_fakecall_history_title),
        )
        Text(
            stringResource(R.string.fb_fakecall_silent),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (pickingTime) TimeSheet(time, onDismiss = { pickingTime = false }) {
        time = it
        pickingTime = false
    }
}

/** The waiting call and its cancel button. */
@Composable
private fun PendingCall(context: Context, call: FakeCall, onCancel: () -> Unit) {
    val late = call.ringAt < System.currentTimeMillis()
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val whenText = DateUtils.formatDateTime(
        context, call.ringAt, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY,
    )
    val body = if (late) stringResource(R.string.fb_fakecall_pending_late)
        else stringResource(R.string.fb_fakecall_pending_body, call.name.ifBlank { call.number }, whenText)
    OliveBlock(
        OliveTint.Sky, Modifier.oliveAppear(0).testTag("fake_call_pending"),
        title = stringResource(R.string.fb_fakecall_pending_title),
    ) {
        if (largeText) {
            Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                OliveShapeIcon(Icons.Outlined.RingVolume, OliveTint.Sky, size = 56.dp, solid = true)
                Text(body, style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                OliveShapeIcon(Icons.Outlined.RingVolume, OliveTint.Sky, size = 56.dp, solid = true)
                Text(body, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            }
        }
        OutlinedButton(onCancel, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("fake_call_cancel")) {
            Text(stringResource(R.string.fb_fakecall_cancel))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CallForm(
    number: String,
    onNumber: (String) -> Unit,
    @StringRes numberError: Int?,
    name: String,
    onName: (String) -> Unit,
    delay: FakeCallDelay,
    time: LocalTime?,
    onDelay: (FakeCallDelay) -> Unit,
) {
    val context = LocalContext.current
    val errorText = numberError?.let { stringResource(it) }
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        // Who is calling: the number and the name the phone shows.
        OliveBlock(OliveTint.Olive, Modifier.oliveAppear(0)) {
            OutlinedTextField(
                value = number, onValueChange = onNumber,
                modifier = Modifier.fillMaxWidth().testTag("fake_call_number")
                    .semantics { errorText?.let { error(it) } },
                label = { Text(stringResource(R.string.fb_fakecall_number)) },
                singleLine = true, isError = errorText != null,
                shape = MaterialTheme.shapes.large,
                colors = oliveTextFieldColors(),
                supportingText = errorText?.let { message ->
                    {
                        AccessibleMessage(
                            message, modifier = Modifier.testTag("fake_call_number_error"),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Phone),
            )
            OutlinedTextField(
                value = name, onValueChange = onName, modifier = Modifier.fillMaxWidth().testTag("fake_call_name"),
                label = { Text(stringResource(R.string.fb_fakecall_name)) },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                colors = oliveTextFieldColors(),
            )
        }
        // When it rings: one raised choice per time.
        OliveBlock(OliveTint.Gold, Modifier.oliveAppear(1), title = stringResource(R.string.fb_fakecall_when)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                FakeCallDelay.entries.forEach { choice ->
                    val selected = delay == choice
                    val label = when (choice) {
                        FakeCallDelay.Now -> stringResource(R.string.fb_fakecall_now)
                        FakeCallDelay.HalfMinute -> stringResource(R.string.fb_fakecall_seconds, 30)
                        FakeCallDelay.AtTime -> if (time == null) stringResource(R.string.fb_fakecall_pick_time)
                            else stringResource(R.string.fb_fakecall_at, clockText(context, time))
                        else -> stringResource(R.string.fb_fakecall_minutes, (choice.seconds / 60).toInt())
                    }
                    OliveFilterChip(
                        selected = selected, onClick = { onDelay(choice) }, label = { Text(label) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("fake_call_when_${choice.name}"),
                        shape = OlivePill, colors = oliveFilterChipColors(selected), border = oliveFilterChipBorder(selected),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeSheet(current: LocalTime?, onDismiss: () -> Unit, onChosen: (LocalTime) -> Unit) {
    val context = LocalContext.current
    val start = remember { current ?: LocalTime.now().plusMinutes(30) }
    val picker = rememberTimePickerState(start.hour, start.minute, DateFormat.is24HourFormat(context))
    OliveSheet(
        onDismiss = onDismiss, title = stringResource(R.string.select_time),
        quickExit = com.olive.app.ui.users.shared.navigation.LocalQuickExit.current,
    ) {
        Column(
            Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            TimeInput(state = picker)
            Button(
                { onChosen(LocalTime.of(picker.hour, picker.minute)) },
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("fake_call_time_apply"),
            ) { Text(stringResource(R.string.apply)) }
        }
    }
}

private fun clockText(context: Context, time: LocalTime): String {
    val moment = time.atDate(java.time.LocalDate.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    return DateFormat.getTimeFormat(context).format(java.util.Date(moment))
}

private fun setupFailure(setup: FakeCallSetup?): FakeCallFailure? = when (setup) {
    FakeCallSetup.NoTelecom -> FakeCallFailure.NoTelecom
    FakeCallSetup.NoPhoneApp -> FakeCallFailure.NoPhoneApp
    FakeCallSetup.NeedsEnabling, null -> FakeCallFailure.NotEnabled
    FakeCallSetup.Ready -> null
}

@StringRes
private fun numberProblemText(problem: FakeCallNumberProblem): Int = when (problem) {
    FakeCallNumberProblem.Empty -> R.string.fb_fakecall_error_empty
    FakeCallNumberProblem.BadCharacter -> R.string.fb_fakecall_error_characters
    FakeCallNumberProblem.TooShort -> R.string.fb_fakecall_error_short
    FakeCallNumberProblem.TooLong -> R.string.fb_fakecall_error_long
    FakeCallNumberProblem.Emergency -> R.string.fb_fakecall_error_emergency
}

@StringRes
private fun failureText(failure: FakeCallFailure): Int = when (failure) {
    FakeCallFailure.NoTelecom -> R.string.fb_fakecall_error_no_telecom
    FakeCallFailure.NoPhoneApp -> R.string.fb_fakecall_error_no_phone_app
    FakeCallFailure.NotEnabled -> R.string.fb_fakecall_error_not_enabled
    FakeCallFailure.OnAnotherCall -> R.string.fb_fakecall_error_on_call
    FakeCallFailure.Refused -> R.string.fb_fakecall_error_refused
    FakeCallFailure.PhoneWasOff -> R.string.fb_fakecall_error_phone_off
}
