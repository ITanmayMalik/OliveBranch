// The one date picker: a sheet with a month calendar for a single day or a range, and an optional time step.
package com.olive.app.ui.shared

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle

/**
 * What a person picked. A single day uses only [start] and [startTime].
 *
 * @property startTime Exact time on the first day, or null for the start of that day.
 * @property endTime Exact time on the last day, or null for the end of that day.
 */
internal data class OliveDates(
    val start: LocalDate? = null,
    val end: LocalDate? = null,
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
)

/** The first tap starts a range and the second one closes it, in either order. A third tap starts again. */
internal fun OliveDates.withRangeTap(day: LocalDate): OliveDates {
    val first = start
    return when {
        first == null || end != null -> copy(start = day, end = null)
        day < first -> copy(start = day, end = first)
        else -> copy(end = day)
    }
}

/** First and last minute of the range in epoch milliseconds. Both are null when no day is picked. */
internal fun OliveDates.minuteBounds(zone: ZoneId): Pair<Long?, Long?> {
    val dates = inOrder()
    val first = dates.start ?: return null to null
    val opens = first.atTime(dates.startTime ?: LocalTime.MIDNIGHT).atZone(zone).withEarlierOffsetAtOverlap()
    // When the clocks go back an hour happens twice, and both count.
    val closes = (dates.end ?: first).atTime(dates.endTime ?: LAST_MINUTE).atZone(zone).withLaterOffsetAtOverlap()
    return opens.toInstant().toEpochMilli() to closes.toInstant().toEpochMilli()
}

/** Times on one day can be set the wrong way round. This puts them right, so the text says what the filter does. */
internal fun OliveDates.inOrder(): OliveDates {
    val opens = startTime ?: LocalTime.MIDNIGHT
    val closes = endTime ?: LAST_MINUTE
    return if (start != null && (end ?: start) == start && opens > closes) copy(startTime = closes, endTime = opens) else this
}

private val LAST_MINUTE: LocalTime = LocalTime.of(23, 59)

/** Date in the phone's language, with that language's digits. */
@Composable
internal fun rememberOliveDateFormat(style: FormatStyle = FormatStyle.MEDIUM): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale, style) {
        DateTimeFormatter.ofLocalizedDate(style).withLocale(locale).withDecimalStyle(DecimalStyle.of(locale))
    }
}

/** Clock time that follows the phone's 12 or 24 hour setting. */
@Composable
internal fun rememberOliveTimeFormat(): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    val use24Hour = DateFormat.is24HourFormat(LocalContext.current)
    return remember(locale, use24Hour) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (use24Hour) "Hm" else "hm"), locale)
            .withDecimalStyle(DecimalStyle.of(locale))
    }
}

/** Short text for a picked range, or an empty string when nothing is picked. */
@Composable
internal fun oliveRangeText(picked: OliveDates): String {
    val dates = picked.inOrder()
    val dateFormat = rememberOliveDateFormat()
    val timeFormat = rememberOliveTimeFormat()
    val first = dates.start ?: return ""
    val last = dates.end ?: first
    val timed = dates.startTime != null || dates.endTime != null
    if (first == last && !timed) return dateFormat.format(first)
    if (!timed) return stringResource(R.string.datepicker_range, dateFormat.format(first), dateFormat.format(last))
    val from = "${dateFormat.format(first)} · ${timeFormat.format(dates.startTime ?: LocalTime.MIDNIGHT)}"
    val time = timeFormat.format(dates.endTime ?: LAST_MINUTE)
    return stringResource(R.string.datepicker_range, from, if (first == last) time else "${dateFormat.format(last)} · $time")
}

/**
 * Field that shows a picked date or time and opens its sheet.
 *
 * @param value Picked value, or an empty string.
 * @param placeholder Shown while nothing is picked.
 * @param clearLabel What TalkBack says on the clear button.
 */
@Composable
internal fun OliveDateField(
    label: String,
    value: String,
    tag: String,
    icon: ImageVector,
    clearLabel: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String = stringResource(R.string.olive_not_selected),
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val fieldShape = MaterialTheme.shapes.medium
    Surface(
        modifier = modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, fieldShape, rim = false),
        shape = fieldShape,
        color = if (enabled) ElevatedPaper else scheme.surfaceVariant,
        contentColor = if (enabled) Ink else scheme.onSurfaceVariant,
        border = BorderStroke(1.dp, if (enabled) OliveOutline else OliveHairline),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f)
                    .heightIn(min = 64.dp)
                    .testTag(tag)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                    .padding(start = OliveSpace.lg, end = OliveSpace.sm, top = OliveSpace.sm, bottom = OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
            ) {
                Icon(icon, null, tint = if (enabled) scheme.primary else scheme.onSurfaceVariant)
                Column {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = Muted)
                    Text(
                        value.ifBlank { placeholder },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (value.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                        color = if (value.isNotBlank() && enabled) Ink else Muted,
                    )
                }
            }
            if (value.isNotBlank()) {
                OliveIconButton(
                    onClick = onClear,
                    enabled = enabled,
                    modifier = Modifier.padding(end = OliveSpace.xs).testTag("${tag}_clear"),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = scheme.error),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = clearLabel)
                }
            }
        }
    }
}

private enum class TimeEdge { Start, End }

/**
 * Sheet with the month calendar, quick choices and an optional time. Days after today cannot be picked.
 *
 * @param tag Start of every test tag in the sheet.
 * @param range True to pick a first and last day, false for a single day.
 * @param quickExit Leaves the private area, or null to hide the button.
 * @param onDone Receives the picked dates. They are empty after Clear.
 */
@Composable
internal fun OliveDateSheet(
    title: String,
    tag: String,
    range: Boolean,
    initial: OliveDates,
    quickExit: (() -> Unit)?,
    onDismiss: () -> Unit,
    onDone: (OliveDates) -> Unit,
) {
    val today = remember { LocalDate.now() }
    var dates by remember { mutableStateOf(initial) }
    var edge by remember { mutableStateOf<TimeEdge?>(null) }
    val calendar = rememberCalendarState(initial, today)
    val editing = edge
    val startLabel = stringResource(if (range) R.string.datepicker_start_time else R.string.select_time)
    val endLabel = stringResource(R.string.datepicker_end_time)
    OliveSheet(
        onDismiss = onDismiss,
        title = when (editing) {
            null -> title
            TimeEdge.Start -> startLabel
            TimeEdge.End -> endLabel
        },
        quickExit = quickExit,
    ) {
        if (editing != null) {
            TimeStep(
                initial = when {
                    editing == TimeEdge.End -> dates.endTime ?: LAST_MINUTE
                    range -> dates.startTime ?: LocalTime.MIDNIGHT
                    else -> dates.startTime ?: LocalTime.now()
                },
                clockTag = if (!range) "${tag}_clock" else if (editing == TimeEdge.Start) "${tag}_from_clock" else "${tag}_to_clock",
                applyTag = "${tag}_time_apply",
                leaveLabel = stringResource(R.string.datepicker_back),
                onLeave = { edge = null },
            ) { time ->
                // A whole day needs no exact time, so it stays equal to the quick choices.
                dates = when {
                    editing == TimeEdge.End -> dates.copy(endTime = time.takeIf { it != LAST_MINUTE })
                    range -> dates.copy(startTime = time.takeIf { it != LocalTime.MIDNIGHT })
                    else -> dates.copy(startTime = time)
                }
                edge = null
            }
            return@OliveSheet
        }
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            QuickDates(dates, range, today, tag) { picked ->
                dates = picked
                picked.start?.let { calendar.show(YearMonth.from(picked.end ?: it)) }
            }
            MonthCalendar(calendar, dates, today, tag) { day ->
                dates = if (range) dates.withRangeTap(day) else dates.copy(start = day)
            }
            TimeButtons(dates, range, tag, startLabel, endLabel) { edge = it }
        }
        SheetActions(
            leaveLabel = stringResource(R.string.datepicker_clear),
            leaveTag = "${tag}_date_reset",
            leaveEnabled = dates != OliveDates(),
            doneLabel = stringResource(R.string.datepicker_done),
            doneTag = "${tag}_date_apply",
            onLeave = { dates = OliveDates() },
            onDone = { onDone(if (range) dates.copy(end = dates.end ?: dates.start) else dates) },
        )
    }
}

/** Sheet with only the clock, for a time that has its own field. */
@Composable
internal fun OliveTimeSheet(
    tag: String,
    initial: LocalTime?,
    quickExit: (() -> Unit)?,
    onDismiss: () -> Unit,
    onDone: (LocalTime) -> Unit,
) {
    OliveSheet(onDismiss = onDismiss, title = stringResource(R.string.select_time), quickExit = quickExit) {
        TimeStep(
            initial = initial ?: LocalTime.now(),
            clockTag = "${tag}_clock",
            applyTag = "${tag}_time_apply",
            leaveLabel = stringResource(R.string.cancel),
            onLeave = onDismiss,
            onTime = onDone,
        )
    }
}

/** Clock that fills the sheet. The buttons stay below it while it scrolls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.TimeStep(
    initial: LocalTime,
    clockTag: String,
    applyTag: String,
    leaveLabel: String,
    onLeave: () -> Unit,
    onTime: (LocalTime) -> Unit,
) {
    val picker = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    )
    Column(
        Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TimePicker(state = picker, modifier = Modifier.testTag(clockTag), layoutType = TimePickerLayoutType.Vertical)
    }
    SheetActions(
        leaveLabel = leaveLabel,
        leaveTag = "${applyTag}_leave",
        doneLabel = stringResource(R.string.datepicker_set_time),
        doneTag = applyTag,
        onLeave = onLeave,
        onDone = { onTime(LocalTime.of(picker.hour, picker.minute)) },
    )
}

/** One quiet and one main button, side by side at the bottom of the sheet. */
@Composable
private fun SheetActions(
    leaveLabel: String,
    leaveTag: String,
    doneLabel: String,
    doneTag: String,
    onLeave: () -> Unit,
    onDone: () -> Unit,
    leaveEnabled: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        OliveTextButton(
            onClick = onLeave,
            enabled = leaveEnabled,
            modifier = Modifier.heightIn(min = 48.dp).testTag(leaveTag),
        ) { Text(leaveLabel) }
        OliveButton(
            onClick = onDone,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(doneTag),
        ) { Text(doneLabel) }
    }
}

/** Common choices on one scrollable row. */
@Composable
private fun QuickDates(dates: OliveDates, range: Boolean, today: LocalDate, tag: String, onPick: (OliveDates) -> Unit) {
    val choices: List<Pair<Int, OliveDates>> = remember(range, today) {
        if (range) listOf(
            R.string.datepicker_today to OliveDates(today, today),
            R.string.datepicker_last_7 to OliveDates(today.minusDays(6), today),
            R.string.datepicker_last_30 to OliveDates(today.minusDays(29), today),
            R.string.datepicker_this_month to OliveDates(today.withDayOfMonth(1), today),
            R.string.datepicker_all_time to OliveDates(),
        ) else listOf(
            R.string.datepicker_today to OliveDates(today),
            R.string.datepicker_yesterday to OliveDates(today.minusDays(1)),
        )
    }
    val shown = if (range) dates.copy(end = dates.end ?: dates.start) else dates.copy(startTime = null)
    // Early in a month two choices can mean the same days. Only the first one is marked.
    val active = choices.indexOfFirst { it.second == shown }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        choices.forEachIndexed { index, (label, choice) ->
            OliveFilterChip(
                selected = index == active,
                onClick = { onPick(if (range) choice else dates.copy(start = choice.start)) },
                label = { Text(stringResource(label), maxLines = 1, softWrap = false) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}_quick_$index"),
            )
        }
    }
}

/** Opens the time step. Two buttons stack when enlarged text would not fit side by side. */
@Composable
private fun TimeButtons(
    dates: OliveDates,
    range: Boolean,
    tag: String,
    startLabel: String,
    endLabel: String,
    onOpen: (TimeEdge) -> Unit,
) {
    val format = rememberOliveTimeFormat()
    if (!range) {
        TimeButton(
            stringResource(R.string.incident_time),
            dates.startTime?.let(format::format) ?: stringResource(R.string.olive_not_selected),
            "${tag}_sheet_time", true, Modifier.fillMaxWidth(),
        ) { onOpen(TimeEdge.Start) }
        return
    }
    val enabled = dates.start != null
    val from = format.format(dates.startTime ?: LocalTime.MIDNIGHT)
    val to = format.format(dates.endTime ?: LAST_MINUTE)
    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            TimeButton(startLabel, from, "${tag}_from", enabled, Modifier.fillMaxWidth()) { onOpen(TimeEdge.Start) }
            TimeButton(endLabel, to, "${tag}_to", enabled, Modifier.fillMaxWidth()) { onOpen(TimeEdge.End) }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            TimeButton(startLabel, from, "${tag}_from", enabled, Modifier.weight(1f)) { onOpen(TimeEdge.Start) }
            TimeButton(endLabel, to, "${tag}_to", enabled, Modifier.weight(1f)) { onOpen(TimeEdge.End) }
        }
    }
}

@Composable
private fun TimeButton(label: String, value: String, tag: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    OliveOutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 56.dp).testTag(tag),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            Text(value, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}
