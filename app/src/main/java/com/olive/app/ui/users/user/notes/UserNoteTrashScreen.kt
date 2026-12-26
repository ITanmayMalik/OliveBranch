// Shows deleted notes that a user can restore.
package com.olive.app.ui.users.user.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import com.olive.app.ui.shared.OliveCard as Card
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.olive.app.R
import com.olive.app.data.account.PRIVATE_ENTRY_TRASH_RETENTION_MS
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.parseIncidentDate
import com.olive.app.data.account.trashDaysRemaining
import com.olive.app.data.account.trashSecondsRemaining
import com.olive.app.data.messaging.Friend
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.users.user.documents.NoteAttachmentPreviewStrip
import com.olive.app.ui.users.user.documents.SafetyDocumentsController
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/**
 * Shows trashed notes with restore and permanent-delete actions.
 *
 * @param restore Action or callback executed for restore.
 * @param close Action or callback executed for close.
 */
@Composable
internal fun Trash(
    entries: List<PrivateEntry>, formatter: DateTimeFormatter,
    restore: (String) -> Unit, close: () -> Unit,
    viewerUid: String? = null,
    documentsController: SafetyDocumentsController? = null,
) {
    val uiText = rememberResourceText()
    val motion = rememberOliveMotion()
    var now by remember(entries) { mutableLongStateOf(System.currentTimeMillis()) }
    // Update the countdown only while entries are waiting in the trash.
    LaunchedEffect(entries) {
        if (entries.isEmpty()) return@LaunchedEffect
        val tick = if (PRIVATE_ENTRY_TRASH_RETENTION_MS < 60_000L) 1_000.milliseconds else 60_000.milliseconds
        while (true) {
            delay(tick)
            now = System.currentTimeMillis()
        }
    }
    val listState = rememberLazyListState()
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    Column(Modifier.fillMaxSize()) {
        OliveTopBar(
            title = {},
            scrolled = scrolled,
            leading = {
                IconButton(onClick = close, modifier = Modifier.testTag("close_scratchpad")) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        uiText(R.string.all_notes),
                    )
                }
            },
        )
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().oliveScrollbar(listState),
            state = listState,
            contentPadding = PaddingValues(
                start = OliveSpace.lg, end = OliveSpace.lg, top = OliveSpace.xs,
                bottom = maxOf(OliveSpace.xxl, LocalPrivateBottomClearance.current),
            ),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            item {
                OliveLargeTitle(
                    uiText(R.string.ui_trash),
                    subtitle = if (PRIVATE_ENTRY_TRASH_RETENTION_MS < 60_000L)
                        uiText(R.string.ui_for_testing_deleted_notes_stay_here_for_10_seconds_before_their_p)
                    else uiText(R.string.deleted_notes_stay_here_for_30_days_then_their_private_contents_are_permanently_erased),
                )
            }
            // Tell the user when there are no deleted notes to restore.
            if (entries.isEmpty()) item {
                OliveEmptyState(
                    icon = Icons.Outlined.DeleteOutline,
                    title = uiText(R.string.ui_trash_is_empty),
                    message = uiText(R.string.plan_trash_empty_help),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            items(entries, key = { it.id }) { entry ->
                Card(
                    (if (motion) Modifier.animateItem() else Modifier).fillMaxWidth().testTag("scratchpad_entry"),
                    colors = CardDefaults.cardColors(containerColor = noteShade(entry.kind), contentColor = Ink),
                    border = BorderStroke(1.dp, noteAccent(entry.kind).copy(alpha = .18f)),
                ) {
                    Column(
                        Modifier.padding(start = OliveSpace.lg, end = OliveSpace.lg, top = OliveSpace.md, bottom = OliveSpace.md),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        NoteKindLine(entry.kind, entry.attachmentIds.size, "trash_entry_attachment_icon")
                        Text(
                            entry.title.ifBlank { uiText(R.string.untitled_entry) },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        NoteBodyPreview(entry.body, 3)
                        if (entry.attachmentIds.isNotEmpty() && documentsController != null) {
                            NoteAttachmentPreviewStrip(
                                attachmentIds = entry.attachmentIds,
                                viewerUid = viewerUid,
                                controller = documentsController,
                            )
                        }
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            itemVerticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                OliveChip(
                                    text = if (PRIVATE_ENTRY_TRASH_RETENTION_MS < 60_000L)
                                        uiText(
                                            R.string.ui_value_seconds_remaining,
                                            entry.trashSecondsRemaining(now),
                                        )
                                    else uiText(
                                        R.string.ui_value_days_remaining,
                                        entry.trashDaysRemaining(now),
                                    ),
                                    tint = OliveTileColor.Honey,
                                )
                                Text(
                                    formatter.format(Instant.ofEpochMilli(entry.deletedAt ?: entry.updatedAt)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Muted,
                                )
                            }
                            OliveFilledTonalButton(
                                onClick = { restore(entry.id) },
                                contentPadding = PaddingValues(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
                                modifier = Modifier.testTag("restore_private_entry"),
                            ) {
                                Icon(Icons.Outlined.RestoreFromTrash, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.restore), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Revision history for a private note or incident: raised cards with soft olive badges and muted timestamps.
 *
 * @param close Action or callback executed for close.
 */
@Composable
internal fun PrivateEntryEditLog(
    entry: PrivateEntry,
    formatter: DateTimeFormatter,
    close: () -> Unit
) {
    val uiText = rememberResourceText()
    val motion = rememberOliveMotion()
    val listState = rememberLazyListState()
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
    }
    Column(Modifier.fillMaxSize()) {
        OliveTopBar(
            title = {},
            scrolled = scrolled,
            leading = {
                TextButton(onClick = close, modifier = Modifier.testTag("close_private_edit_log")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, null)
                    Spacer(Modifier.width(OliveSpace.xs))
                    Text(stringResource(R.string.close))
                }
            },
        )
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().oliveScrollbar(listState),
            state = listState,
            contentPadding = PaddingValues(
                start = OliveSpace.lg, end = OliveSpace.lg, top = OliveSpace.xs,
                bottom = maxOf(OliveSpace.xxl, LocalPrivateBottomClearance.current),
            ),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                    OliveLargeTitle(
                        stringResource(R.string.edit_log),
                        subtitle = entry.title.ifBlank { stringResource(R.string.untitled_entry) },
                    )
                    Text(
                        "${entry.edits.size} ${stringResource(R.string.revisions)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
            }
            items(entry.edits.asReversed(), key = { it.id }) { edit ->
                val revision = entry.edits.indexOf(edit) + 1
                Card(
                    (if (motion) Modifier.animateItem() else Modifier).fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = ElevatedPaper),
                ) {
                    Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                        ) {
                            Box(
                                Modifier.sizeIn(minWidth = 34.dp, minHeight = 34.dp)
                                    .clip(CircleShape)
                                    .background(OliveTint.Olive.soft)
                                    .padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    revision.toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = OliveTint.Olive.solid,
                                )
                            }
                            Column {
                                Text(
                                    "${stringResource(R.string.revision)} $revision",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    formatter.format(Instant.ofEpochMilli(edit.timestamp)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Muted,
                                )
                            }
                        }
                        edit.changes.forEach { change ->
                            Surface(
                                Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = NoteMutedSurface,
                            ) {
                                Column(
                                    Modifier.padding(OliveSpace.md),
                                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                                ) {
                                    Text(
                                        change.field,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        stringResource(R.string.before),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Muted,
                                    )
                                    Text(change.before.ifBlank { uiText(R.string.empty) })
                                    HorizontalDivider(Modifier.padding(vertical = OliveSpace.xs), color = OliveHairline)
                                    Text(
                                        stringResource(R.string.after),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Muted,
                                    )
                                    Text(change.after.ifBlank { uiText(R.string.empty) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class IncidentPicker { Date, Time }

/**
 * Renders the incident date time fields composable.
 *
 * @param enabled Whether the date and time fields accept input.
 * @param onDateChange Called when date change is triggered.
 * @param onTimeChange Called when time change is triggered.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IncidentDateTimeFields(
    date: String,
    time: String,
    enabled: Boolean,
    onDateChange: (String) -> Unit,
    onTimeChange: (String) -> Unit
) {
    var openPicker by remember { mutableStateOf<IncidentPicker?>(null) }
    val today = LocalDate.now()
    val initialDate = remember(date, today) { parseIncidentDate(date, today) }
    val initialTime = remember(time) { runCatching { LocalTime.parse(time) }.getOrNull() }
    val use24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val locale = LocalConfiguration.current.locales[0]
    val timePattern = DateFormat.getBestDateTimePattern(locale, if (use24Hour) "Hm" else "hm")
    val dateLabel = stringResource(R.string.incident_date)
    val timeLabel = stringResource(R.string.incident_time)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IncidentPickerField(
            label = dateLabel,
            value = initialDate?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)) ?: date,
            tag = "incident_date",
            enabled = enabled,
            icon = { Icon(Icons.Outlined.CalendarMonth, contentDescription = null) },
            clearLabel = stringResource(R.string.incident_clear_date),
            onClear = { onDateChange("") },
        ) { openPicker = IncidentPicker.Date }
        if (date.isNotBlank() && initialDate == null) {
            Text(stringResource(R.string.incident_date_invalid), color = MaterialTheme.colorScheme.error)
        }
        IncidentPickerField(
            label = timeLabel,
            value = initialTime?.format(DateTimeFormatter.ofPattern(timePattern, locale)) ?: time,
            tag = "incident_time",
            enabled = enabled,
            icon = { Icon(Icons.Outlined.AccessTime, contentDescription = null) },
            clearLabel = stringResource(R.string.incident_clear_time),
            onClear = { onTimeChange("") },
        ) { openPicker = IncidentPicker.Time }
    }

    when (openPicker) {
        IncidentPicker.Date -> {
            val calendarDate = initialDate ?: today
            val picker = rememberDatePickerState(
                initialSelectedDateMillis = calendarDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                yearRange = minOf(1900, calendarDate.year)..today.year,
                selectableDates = object : SelectableDates {
                    /**
                     * Checks whether selectable date.
                     *
                     * @param utcTimeMillis Duration or timestamp for utc time, in milliseconds.
                     * @return True when is selectable date.
                     */
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                        !Instant.ofEpochMilli(utcTimeMillis).atOffset(ZoneOffset.UTC).toLocalDate().isAfter(today)
                    /**
                     * Checks whether selectable year.
                     *
                     * @return True when is selectable year.
                     */
                    override fun isSelectableYear(year: Int): Boolean = year <= today.year
                },
            )
            DatePickerDialog(
                onDismissRequest = { openPicker = null },
                confirmButton = {
                    TextButton(
                        enabled = picker.selectedDateMillis != null,
                        modifier = Modifier.testTag("incident_date_apply"),
                        onClick = {
                            picker.selectedDateMillis?.let {
                                onDateChange(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate().toString())
                            }
                            openPicker = null
                        }
                    ) { Text(stringResource(R.string.apply)) }
                },
                dismissButton = {
                    TextButton(onClick = { openPicker = null }) { Text(stringResource(R.string.cancel)) }
                }
            ) {
                DatePicker(
                    state = picker,
                    modifier = Modifier.testTag("incident_calendar"),
                    showModeToggle = false
                )
            }
        }
        IncidentPicker.Time -> {
            val current = initialTime ?: LocalTime.now()
            val picker = rememberTimePickerState(current.hour, current.minute, is24Hour = use24Hour)
            Dialog(
                onDismissRequest = { openPicker = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    modifier = Modifier.padding(OliveSpace.lg).widthIn(max = 400.dp).fillMaxWidth()
                        .oliveLayer(OliveLevel.Floating, oliveBlockShape()),
                    shape = oliveBlockShape(),
                    color = RaisedPaper,
                ) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).padding(OliveSpace.lg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(R.string.select_time),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.Start)
                                .padding(bottom = OliveSpace.lg)
                                .semantics { heading() },
                        )
                        TimePicker(
                            state = picker,
                            modifier = Modifier.testTag("incident_clock"),
                            layoutType = TimePickerLayoutType.Vertical,
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.End),
                        ) {
                            TextButton(onClick = { openPicker = null }) { Text(stringResource(R.string.cancel)) }
                            TextButton(
                                modifier = Modifier.testTag("incident_time_apply"),
                                onClick = {
                                    onTimeChange(LocalTime.of(picker.hour, picker.minute).toString())
                                    openPicker = null
                                },
                            ) { Text(stringResource(R.string.apply), fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }
        null -> Unit
    }
}

/**
 * Renders the incident picker field composable.
 *
 * @param label Caption shown in the field and read by accessibility services.
 * @param enabled Whether the field is active; disabled fields use muted colors.
 * @param icon Leading icon drawn inside the field.
 * @param onClear Called when clear is triggered.
 * @param onClick Called when the field is tapped to choose an incident.
 */
@Composable
private fun IncidentPickerField(
    label: String,
    value: String,
    tag: String,
    enabled: Boolean,
    icon: @Composable () -> Unit,
    clearLabel: String,
    onClear: () -> Unit,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val fieldShape = MaterialTheme.shapes.medium
    Surface(
        modifier = Modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, fieldShape, rim = false),
        shape = fieldShape,
        color = if (enabled) ElevatedPaper else scheme.surfaceVariant,
        contentColor = if (enabled) Ink else scheme.onSurfaceVariant,
        border = BorderStroke(1.dp, if (enabled) OliveOutline else OliveHairline),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f)
                    .heightIn(min = 56.dp)
                    .testTag(tag)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                    .padding(start = OliveSpace.lg, end = OliveSpace.sm, top = OliveSpace.md, bottom = OliveSpace.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides if (enabled) scheme.primary else scheme.onSurfaceVariant,
                ) { icon() }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = Muted)
                    Text(
                        value.ifBlank { stringResource(R.string.olive_not_selected) },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (value.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                        color = if (value.isNotBlank() && enabled) Ink else Muted,
                    )
                }
            }
            if (value.isNotBlank()) {
                IconButton(
                    onClick = onClear,
                    enabled = enabled,
                    modifier = Modifier.padding(end = OliveSpace.xs).testTag("${tag}_clear"),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = clearLabel)
                }
            }
        }
    }
}

/**
 * Lets a note owner grant or revoke access to a private note or incident for accepted friends and safe contacts.
 *
 * @param entry Note or incident whose sharing list is being edited.
 * @param currentRecipientUids The accounts that currently hold access.
 * @param friends Accepted friends that can be granted access.
 * @param contacts The contact details available for this operation.
 * @param onDismiss Called when the user closes the sharing dialog.
 * @param onSave Runs when the user saves the edited information.
 */
@Composable
internal fun NoteSharingDialog(
    entry: PrivateEntry,
    currentRecipientUids: List<String>,
    friends: List<Friend>,
    contacts: List<SafeContact>,
    onDismiss: () -> Unit,
    onSave: (List<Friend>) -> Unit,
) {
    var selected by remember(entry.id, currentRecipientUids) {
        mutableStateOf(currentRecipientUids.toSet())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.notes_share_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                Text(
                    stringResource(R.string.notes_share_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
                if (friends.isEmpty()) {
                    Text(
                        stringResource(R.string.share_v4_needs_contact),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                }
                friends.forEach { friend ->
                    val canToggle = friend.uid in selected || selected.size < 10
                    // The whole row is one control so TalkBack reads the name with the checkbox.
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .testTag("note_share_friend_${friend.uid}")
                            .toggleable(
                                value = friend.uid in selected,
                                enabled = canToggle,
                                role = Role.Checkbox,
                            ) { checked ->
                                selected = if (checked) selected + friend.uid else selected - friend.uid
                            }
                            .padding(end = OliveSpace.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val trusted = contacts.firstOrNull { it.linkedUid == friend.uid }
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            Checkbox(friend.uid in selected, null, enabled = canToggle)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                trusted?.name ?: friend.username,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (trusted != null) {
                                Text(
                                    "@${friend.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(friends.filter { it.uid in selected }) },
                enabled = selected != currentRecipientUids.toSet(),
                modifier = Modifier.testTag("note_share_save"),
            ) {
                Text(stringResource(if (currentRecipientUids.isEmpty()) R.string.share_v4_share else R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
