// Lets staff start, extend, and finish a shift.
package com.olive.app.ui.users.staff

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFilledTonalButton as FilledTonalButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.session.CLOCK_OUT_WINDOW_MILLIS
import com.olive.app.ui.session.StaffShiftUiState
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import kotlin.math.ceil
import kotlinx.coroutines.delay

private const val HOUR_MILLIS = 60 * 60 * 1000L

/**
 * Keeps the current time fresh enough for the shift countdown.
 *
 * @param shiftEndsAt Planned end in epoch millis, or 0 when there is no shift.
 */
@Composable
internal fun rememberShiftClock(shiftEndsAt: Long): Long {
    val now by produceState(System.currentTimeMillis(), shiftEndsAt) {
        while (true) {
            value = System.currentTimeMillis()
            delay(shiftTickDelay(value, shiftEndsAt))
        }
    }
    return now
}

/**
 * Formats a time using the 12 or 24 hour setting on this device.
 *
 * @param millis Time in epoch millis.
 */
@Composable
internal fun staffClockTime(millis: Long): String =
    DateFormat.getTimeFormat(LocalContext.current).format(Date(millis))

/**
 * Turns a duration into short translated text.
 *
 * @param duration Rounded time to show.
 */
@Composable
internal fun staffDurationText(duration: StaffDuration): String = when {
    duration.days > 0 -> stringResource(R.string.staff_duration_days, duration.days)
    duration.hours > 0 && duration.minutes > 0 ->
        stringResource(R.string.staff_duration_hours_minutes, duration.hours, duration.minutes)
    duration.hours > 0 -> stringResource(R.string.staff_duration_hours, duration.hours)
    duration.minutes > 0 -> stringResource(R.string.staff_duration_minutes, duration.minutes)
    else -> stringResource(R.string.staff_duration_under_minute)
}

/**
 * Shows the shift state and the one action that fits it.
 *
 * @param state Shift details from the session.
 * @param now Current time in epoch millis.
 * @param waitingForReturn People who chose to wait for this staff member.
 * @param onStart Starts, resumes, or extends a shift with the given end time.
 * @param onClockOut Ends the shift after confirmation.
 * @param onRefresh Reads the shift again.
 * @param modifier Compose modifier applied to the root layout.
 * @param availability Optional control for accepting new consultations.
 */
@Composable
internal fun StaffShiftCard(
    state: StaffShiftUiState,
    now: Long,
    waitingForReturn: Int,
    onStart: (Long) -> Unit,
    onClockOut: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    availability: (@Composable () -> Unit)? = null,
) {
    var choosingTime by remember { mutableStateOf(false) }
    var extending by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val phase = staffShiftPhase(state.loaded, state.shiftEndsAt, state.clockedOutAt, now)
    val working = phase in setOf(StaffShiftPhase.OnShift, StaffShiftPhase.ClockOutOpen, StaffShiftPhase.Overtime)
    // The shift is one card whose colour follows its state.
    val onHero = Ink
    val mutedOnHero = Muted
    val tint = phase.tint()
    OliveBlock(
        tint = tint,
        modifier = modifier.testTag("staff_shift_card"),
    ) {
        ShiftStatusLine(phase, tint)
        ShiftSummary(phase, state, now, waitingForReturn)
        if (phase == StaffShiftPhase.OnShift || phase == StaffShiftPhase.ClockOutOpen) {
            ShiftHoursLeft(state.shiftEndsAt - now, tint)
        }
        when {
            phase == StaffShiftPhase.Loading -> if (state.error != null) {
                OutlinedButton(onClick = onRefresh, enabled = !state.saving) { Text(stringResource(R.string.retry)) }
            }
            working -> WorkingActions(
                clockOutIsPrimary = phase != StaffShiftPhase.OnShift,
                canClockOut = state.canClockOut(now) && !state.saving,
                saving = state.saving,
                onExtend = { extending = true },
                onClockOut = {
                    // The count in the confirmation should match who will actually be told.
                    onRefresh()
                    confirming = true
                },
            )
            // Clock-out is refused before a shift starts, so only starting is offered here.
            else -> StartActions(now, state.saving, onStart) { choosingTime = true }
        }
        if (working) Text(
            stringResource(R.string.staff_shift_clock_out_explained),
            style = MaterialTheme.typography.bodySmall,
            color = mutedOnHero,
        )
        state.error?.let {
            AccessibleMessage(
                reasonedText(it, state.errorReason),
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (availability != null && phase != StaffShiftPhase.ClockedOut) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = OliveHairline,
            )
            CompositionLocalProvider(LocalContentColor provides onHero) {
                availability()
            }
        }
    }
    if (choosingTime) ShiftTimeSheet(
        now = now,
        mustEndAfter = if (working) state.shiftEndsAt else 0L,
        onDismiss = { choosingTime = false },
    ) {
        choosingTime = false
        onStart(it)
    }
    if (extending) ExtendShiftSheet(
        now = now,
        shiftEndsAt = state.shiftEndsAt,
        onDismiss = { extending = false },
        onCustom = {
            extending = false
            choosingTime = true
        },
        onExtend = {
            extending = false
            onStart(it)
        },
    )
    if (confirming && working) ClockOutDialog(
        openChats = state.openChats,
        enabled = state.canClockOut(now) && !state.saving,
        onDismiss = { confirming = false },
        onConfirm = {
            confirming = false
            onClockOut()
        },
    )
}

/** The colour that stands for a shift state. The status words say the same. */
private fun StaffShiftPhase.tint(): OliveTint = when (this) {
    StaffShiftPhase.Loading, StaffShiftPhase.OnShift, StaffShiftPhase.ClockOutOpen -> OliveTint.Olive
    StaffShiftPhase.OffShift -> OliveTint.Sky
    StaffShiftPhase.Overtime -> OliveTint.Gold
    StaffShiftPhase.ClockedOut -> OliveTint.Plum
}

/** Shaped badge and the short status label at the top of the card. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShiftStatusLine(phase: StaffShiftPhase, tint: OliveTint) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        OliveShapeIcon(
            when (phase) {
                StaffShiftPhase.ClockOutOpen, StaffShiftPhase.Overtime -> Icons.Outlined.CheckCircle
                StaffShiftPhase.ClockedOut -> Icons.Outlined.PauseCircle
                else -> Icons.Outlined.Schedule
            },
            tint,
            size = 52.dp,
            solid = true,
        )
        staffShiftStatus(phase)?.let {
            Text(
                stringResource(it),
                Modifier.align(Alignment.CenterVertically).background(tint.soft, OlivePill)
                    .padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm).testTag("staff_shift_status"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = tint.solid,
            )
        }
    }
}

/** One block for each hour still to work, at least eight, emptying as the shift goes on. */
@Composable
private fun ShiftHoursLeft(leftMillis: Long, tint: OliveTint) {
    val hours = leftMillis.coerceAtLeast(0L) / HOUR_MILLIS.toFloat()
    val motion = staffMotion()
    val shown by animateFloatAsState(hours, if (motion) tween(450, easing = OliveArrive) else snap(), label = "Shift hours left")
    val blocks = maxOf(8, ceil(hours).toInt())
    val fill = tint.solid
    val track = OliveProgressTrack
    Canvas(Modifier.fillMaxWidth().height(10.dp).clearAndSetSemantics {}) {
        val gap = 3.dp.toPx()
        val width = (size.width - gap * (blocks - 1)) / blocks
        val corner = CornerRadius(size.height / 2)
        val rtl = layoutDirection == LayoutDirection.Rtl
        repeat(blocks) { index ->
            val start = index * (width + gap)
            val x = if (rtl) size.width - start - width else start
            drawRoundRect(track, Offset(x, 0f), Size(width, size.height), corner)
            val part = width * (shown - index).coerceIn(0f, 1f)
            if (part > 0f) drawRoundRect(fill, Offset(if (rtl) x + width - part else x, 0f), Size(part, size.height), corner)
        }
    }
}

/**
 * Explains the current shift state in a title and one short sentence.
 *
 * @param phase Current shift state.
 * @param state Shift details from the session.
 * @param now Current time in epoch millis.
 * @param waitingForReturn People who chose to wait for this staff member.
 */
@Composable
private fun ShiftSummary(phase: StaffShiftPhase, state: StaffShiftUiState, now: Long, waitingForReturn: Int) {
    val left = staffDurationText(timeLeft(state.shiftEndsAt - now))
    val title = when (phase) {
        StaffShiftPhase.Loading -> stringResource(
            if (state.error == null) R.string.staff_shift_loading else R.string.staff_shift_unavailable
        )
        StaffShiftPhase.OffShift -> stringResource(R.string.staff_shift_start_title)
        StaffShiftPhase.ClockedOut -> stringResource(R.string.staff_shift_welcome_back)
        StaffShiftPhase.Overtime -> stringResource(R.string.staff_shift_overtime_title)
        else -> stringResource(R.string.staff_shift_time_left, left)
    }
    val detail = when (phase) {
        StaffShiftPhase.Loading -> null
        StaffShiftPhase.OffShift -> stringResource(R.string.staff_shift_start_help)
        StaffShiftPhase.ClockedOut -> if (waitingForReturn > 0) {
            pluralStringResource(R.plurals.staff_shift_waiting_for_return, waitingForReturn, waitingForReturn)
        } else stringResource(R.string.staff_shift_clocked_out_help, staffClockTime(state.clockedOutAt))
        StaffShiftPhase.OnShift -> {
            val opensAt = state.shiftEndsAt - CLOCK_OUT_WINDOW_MILLIS
            stringResource(
                R.string.staff_shift_clock_out_later,
                staffClockTime(state.shiftEndsAt),
                staffClockTime(opensAt),
                staffDurationText(timeLeft(opensAt - now)),
            )
        }
        StaffShiftPhase.ClockOutOpen ->
            stringResource(R.string.staff_shift_clock_out_ready, staffClockTime(state.shiftEndsAt))
        StaffShiftPhase.Overtime ->
            stringResource(R.string.staff_shift_overtime_help, staffClockTime(state.shiftEndsAt))
    }
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { },
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        // Time left is the one number to read at a glance.
        val style = when (phase) {
            StaffShiftPhase.OnShift, StaffShiftPhase.ClockOutOpen -> MaterialTheme.typography.displaySmall
            StaffShiftPhase.Overtime -> MaterialTheme.typography.headlineMedium
            else -> MaterialTheme.typography.titleLarge
        }
        StaffNumber(
            title,
            if (phase == StaffShiftPhase.Loading || phase == StaffShiftPhase.OffShift) style
            else style.copy(fontWeight = FontWeight.Black),
        )
        detail?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
            )
        }
    }
}

/**
 * Offers the usual shift lengths and a way to pick another end time.
 *
 * @param now Current time in epoch millis.
 * @param saving Whether a shift change is being saved.
 * @param onStart Starts the shift with the given end time.
 * @param onCustom Opens the time picker.
 */
@Composable
private fun StartActions(now: Long, saving: Boolean, onStart: (Long) -> Unit, onCustom: () -> Unit) {
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val quickButtons: @Composable (Modifier) -> Unit = { widthModifier ->
        listOf(4L, 8L).forEach { hours ->
            val label = stringResource(R.string.staff_duration_hours, hours)
            val description = stringResource(
                R.string.staff_shift_start_until, label, staffClockTime(now + hours * HOUR_MILLIS),
            )
            // Read the clock at the tap so the shift lasts the full length on the button.
            val start = { onStart(System.currentTimeMillis() + hours * HOUR_MILLIS) }
            val button = widthModifier.heightIn(min = 56.dp).testTag("staff_shift_start_$hours")
                .semantics { contentDescription = description }
            val content: @Composable RowScope.() -> Unit = {
                Text(label, Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (hours == 8L) Button(onClick = start, enabled = !saving, modifier = button, content = content)
            else FilledTonalButton(onClick = start, enabled = !saving, modifier = button, content = content)
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        // The longer, usual shift is the one filled button. Side by side normally, stacked for enlarged text.
        if (stacked) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                quickButtons(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                quickButtons(Modifier.weight(1f))
            }
        }
        OutlinedButton(
            onClick = onCustom,
            enabled = !saving,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("staff_shift_custom"),
        ) { Text(stringResource(R.string.staff_shift_custom)) }
    }
}

/**
 * Stacks clock out and the option to stay longer, with the one that fits the moment filled and first.
 *
 * @param clockOutIsPrimary Whether the shift is close enough to its end for clock-out to lead.
 * @param canClockOut Whether clock-out is open and nothing is being saved.
 * @param saving Whether a shift change is being saved.
 * @param onExtend Opens the choices for staying longer.
 * @param onClockOut Opens the clock-out confirmation.
 */
@Composable
private fun WorkingActions(
    clockOutIsPrimary: Boolean,
    canClockOut: Boolean,
    saving: Boolean,
    onExtend: () -> Unit,
    onClockOut: () -> Unit,
) {
    val size = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    val clockOut: @Composable () -> Unit = {
        val modifier = size.testTag("staff_clock_out")
        val content: @Composable RowScope.() -> Unit = { Text(stringResource(R.string.staff_shift_clock_out)) }
        if (clockOutIsPrimary) {
            Button(onClick = onClockOut, enabled = canClockOut, modifier = modifier, content = content)
        } else OutlinedButton(onClick = onClockOut, enabled = canClockOut, modifier = modifier, content = content)
    }
    val extend: @Composable () -> Unit = {
        val modifier = size.testTag("staff_shift_extend")
        val content: @Composable RowScope.() -> Unit = { Text(stringResource(R.string.staff_shift_extend)) }
        if (clockOutIsPrimary) {
            OutlinedButton(onClick = onExtend, enabled = !saving, modifier = modifier, content = content)
        } else Button(onClick = onExtend, enabled = !saving, modifier = modifier, content = content)
    }
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        if (clockOutIsPrimary) {
            clockOut()
            extend()
        } else {
            extend()
            clockOut()
        }
    }
}

/**
 * Confirms clock-out and says how many people will be told.
 *
 * @param openChats Open chats counted by the server.
 * @param enabled Whether clock-out can be sent now.
 * @param onDismiss Closes the dialog without a change.
 * @param onConfirm Clocks out.
 */
@Composable
private fun ClockOutDialog(openChats: Int, enabled: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = oliveBlockShape(),
        containerColor = ElevatedPaper,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.staff_clock_out_title)) },
        text = {
            Text(
                if (openChats > 0) pluralStringResource(R.plurals.staff_clock_out_people, openChats, openChats)
                else stringResource(R.string.staff_clock_out_nobody)
            )
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = enabled, modifier = Modifier.testTag("staff_clock_out_confirm")) {
                Text(stringResource(R.string.staff_shift_clock_out))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.staff_clock_out_stay)) }
        },
    )
}

/**
 * Lists short extensions with the new end time beside each one.
 *
 * @param now Current time in epoch millis.
 * @param shiftEndsAt Planned end in epoch millis.
 * @param onDismiss Closes the sheet.
 * @param onCustom Opens the time picker instead.
 * @param onExtend Saves the new end time.
 */
@Composable
private fun ExtendShiftSheet(
    now: Long,
    shiftEndsAt: Long,
    onDismiss: () -> Unit,
    onCustom: () -> Unit,
    onExtend: (Long) -> Unit,
) {
    OliveSheet(
        onDismiss = onDismiss, title = stringResource(R.string.staff_shift_extend),
        quickExit = com.olive.app.ui.users.shared.navigation.LocalQuickExit.current,
    ) {
        OliveSection {
            listOf(30L, 60L, 120L).forEach { minutes ->
                val extra = minutes * 60_000L
                val end = extendedShiftEnd(now, shiftEndsAt, extra)
                OliveRow(
                    title = stringResource(R.string.staff_shift_extend_by, staffDurationText(timeLeft(extra))),
                    subtitle = end?.let { stringResource(R.string.staff_shift_ends_at, staffClockTime(it)) }
                        ?: stringResource(R.string.staff_shift_too_long),
                    enabled = end != null,
                    onClick = { end?.let(onExtend) },
                    modifier = Modifier.testTag("staff_shift_extend_$minutes"),
                )
            }
            OliveRow(
                title = stringResource(R.string.staff_shift_custom),
                divider = false,
                onClick = onCustom,
            )
        }
    }
}

/**
 * Lets staff type an exact end time.
 *
 * @param now Current time in epoch millis.
 * @param mustEndAfter Current planned end. A running shift can only get longer here.
 * @param onDismiss Closes the sheet.
 * @param onChosen Saves the chosen end time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShiftTimeSheet(now: Long, mustEndAfter: Long, onDismiss: () -> Unit, onChosen: (Long) -> Unit) {
    val context = LocalContext.current
    val suggested = remember { Instant.ofEpochMilli(now + 6 * HOUR_MILLIS).atZone(ZoneId.systemDefault()) }
    val picker = rememberTimePickerState(
        initialHour = suggested.hour,
        initialMinute = 0,
        is24Hour = DateFormat.is24HourFormat(context),
    )
    val chosen = nextShiftEnd(now, picker.hour, picker.minute)
    val end = chosen?.takeIf { it > mustEndAfter }
    OliveSheet(
        onDismiss = onDismiss, title = stringResource(R.string.staff_shift_custom_title),
        quickExit = com.olive.app.ui.users.shared.navigation.LocalQuickExit.current,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            TimeInput(state = picker)
            Text(
                end?.let {
                    stringResource(
                        R.string.staff_shift_custom_length, staffClockTime(it), staffDurationText(timeLeft(it - now)),
                    )
                } ?: if (chosen == null) stringResource(R.string.staff_shift_too_long)
                else stringResource(R.string.staff_shift_too_early, staffClockTime(mustEndAfter)),
                style = MaterialTheme.typography.bodyMedium,
                color = if (end == null) MaterialTheme.colorScheme.error else Muted,
            )
            Button(
                onClick = { end?.let(onChosen) },
                enabled = end != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("staff_shift_custom_save"),
            ) { Text(stringResource(R.string.staff_shift_custom_save)) }
        }
    }
}

/**
 * Switches whether this staff member is offered new consultations.
 *
 * @param session Shared session view model owning application state and actions.
 * @param modifier Compose modifier applied to the root layout.
 */
@Composable
internal fun StaffAvailabilityRow(session: SessionViewModel, modifier: Modifier = Modifier) {
    val controller = session.safetyPlans
    val label = stringResource(R.string.safety_available)
    Row(
        modifier.fillMaxWidth().testTag("safety_staff_available")
            .toggleable(
                value = controller.available,
                enabled = !controller.savingAvailability,
                role = Role.Switch,
                onValueChange = controller::changeAvailability,
            )
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            Modifier.weight(1f).clearAndSetSemantics { },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
        )
        OliveSwitch(
            checked = controller.available,
            onCheckedChange = null,
            enabled = !controller.savingAvailability,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/**
 * Names the shift state for the short label under the greeting.
 *
 * @param phase Current shift state.
 * @return Text resource, or null while the state is not known.
 */
@StringRes
internal fun staffShiftStatus(phase: StaffShiftPhase): Int? = when (phase) {
    StaffShiftPhase.Loading -> null
    StaffShiftPhase.OffShift -> R.string.staff_status_off
    StaffShiftPhase.ClockedOut -> R.string.staff_status_clocked_out
    StaffShiftPhase.Overtime -> R.string.staff_status_overtime
    StaffShiftPhase.OnShift, StaffShiftPhase.ClockOutOpen -> R.string.staff_status_on
}
