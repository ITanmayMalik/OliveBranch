// Lists their private account activity.
package com.olive.app.ui.users.user.dashboard

import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.olive.app.R
import com.olive.app.notification.OliveNotificationManager
import com.olive.app.ui.shared.LocalizedIcon as Icon
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Tap a range edge to choose its local calendar date first and clock time second. UI sizing, date/time controls split the row evenly with 8dp gaps and 14x12dp button content padding.
 *
 * @param label Label shown above the date control.
 * @param onChange Called with the chosen epoch milliseconds, or null when the date is cleared.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityDateTimePicker(
    label: String,
    value: Long?,
    tag: String,
    onChange: (Long?) -> Unit
) {
    val uiText = rememberResourceText()
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    var pendingDate by remember { mutableStateOf<LocalDate?>(null) }
    val zone = ZoneId.systemDefault()
    val locale = remember { Locale.getDefault() }
    val display = value?.let {
        DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", locale).withZone(zone)
            .format(Instant.ofEpochMilli(it))
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = { showDate = true },
            modifier = Modifier.weight(1f).testTag(tag),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(24.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(
                    display ?: uiText(R.string.olive_not_selected),
                    color = if (value == null) Muted else MaterialTheme.colorScheme.onSurface
                )
            }
            Icon(Icons.Outlined.AccessTime, null)
        }
        if (value != null) TextButton(onClick = { onChange(null) }) { Text(stringResource(R.string.clear)) }
    }
    // Run this part only when show date key value.
    if (showDate) key(value) {
        val initial = value ?: System.currentTimeMillis()
        val localDate = Instant.ofEpochMilli(initial).atZone(zone).toLocalDate()
        val utcDate = localDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val picker = rememberDatePickerState(initialSelectedDateMillis = utcDate)
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pendingDate = picker.selectedDateMillis?.let {
                        Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                    } ?: localDate
                    showDate = false
                    showTime = true
                }) { Text(stringResource(R.string.next)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDate = false
                }) { Text(stringResource(R.string.cancel)) }
            }) {
            DatePicker(state = picker, modifier = Modifier.testTag("${tag}_calendar"))
        }
    }
    // Skip the next action unless show time key pending date, value.
    if (showTime) key(pendingDate, value) {
        val initial = value?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
            ?: java.time.LocalTime.now(zone)
        val picker = rememberTimePickerState(
            initialHour = initial.hour,
            initialMinute = initial.minute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTime = false },
            title = { Text(stringResource(R.string.select_time)) },
            text = {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TimePicker(state = picker, modifier = Modifier.testTag("${tag}_clock"))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val date = pendingDate ?: LocalDate.now(zone)
                    onChange(
                        date.atTime(picker.hour, picker.minute).atZone(zone).toInstant()
                            .toEpochMilli()
                    )
                    showTime = false
                }) { Text(stringResource(R.string.apply)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showTime = false
                }) { Text(stringResource(R.string.cancel)) }
            })
    }
}

/**
 * Activity stays grouped on the overview, then See more opens one searchable category at a time. UI sizing/text, activity uses 24dp page padding, 14dp row gaps, 16dp cards, titleLarge sections, and bodySmall timestamps.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun ActivityHistory(session: SessionViewModel) {
    val uiText = rememberResourceText()
    var from by remember { mutableStateOf<Long?>(null) }
    var to by remember { mutableStateOf<Long?>(null) }
    /**
     * Keeps history rows that fall inside the dates chosen by the user.
     */
    fun inRange(time: Long) =
        (from == null || time >= from!!) && (to == null || time <= to!! + 59_999)

    val settings = session.settingsHistory.filter { inRange(it.timestamp) }
    val triggers = session.triggerHistory.filter { inRange(it.timestamp) }
    val attempts = session.attempts.filter { inRange(it.timestamp) }
    val privacy = session.privacyHistory.filter { inRange(it.timestamp) }
    val selected = session.activityCategory
    /**
     * Computes visible.
     *
     * @param T The type of item being filtered for display in recent activity.
     */
    fun <T> visible(category: ActivityCategory, rows: List<T>) =
        if (selected == category) rows else rows.take(5)

    val listState = rememberLazyListState()
    var lastCategory by remember { mutableStateOf(selected) }
    val wt = LocalWalkthroughDirective.current
    LaunchedEffect(wt?.stepId, wt?.action) {
        if (wt?.action == "activity_scroll_logs") {
            try {
                listState.animateScrollToItem(1)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Ignore scroll cancellation or layout changes during rapid walkthrough navigation.
            }
        }
    }
    LaunchedEffect(selected) {
        if (selected != lastCategory) {
            lastCategory = selected
            listState.scrollToItem(0)
        }
    }
    val pageTitle = if (selected == null) uiText(R.string.account_activity) else when (selected) {
        ActivityCategory.Settings -> uiText(R.string.settings_history)
        ActivityCategory.Triggers -> uiText(R.string.trigger_history)
        ActivityCategory.PinAttempts -> uiText(R.string.pin_attempt_history)
        ActivityCategory.Privacy -> uiText(R.string.privacy_events)
    }
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(pageTitle) {
        withFrameNanos { }
        titleFocus.requestFocusSafely()
    }
    Column(Modifier.fillMaxSize()) {
        // Aligns the back arrow with PrivateFrame's PageTopBar across all private pages.
        Row(
            Modifier.fillMaxWidth()
                .padding(
                    start = OliveSpace.sm,
                    end = OliveSpace.lg + LocalTopEndReserve.current,
                    top = OliveSpace.xs,
                    bottom = OliveSpace.xs,
                )
                .heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            OliveIconButton(
                onClick = session::activityBack,
                modifier = Modifier.testTag("activity_back"),
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    if (selected == null) uiText(R.string.safe_home) else uiText(R.string.all_activity),
                )
            }
            Text(
                pageTitle,
                Modifier.weight(1f).focusRequester(titleFocus).focusable().semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (selected != null) {
                TextButton(onClick = session::activityBack) {
                    Text(uiText(R.string.all_activity))
                }
            }
        }
        com.olive.app.ui.shared.LocalPrivateBarFooter.current?.invoke()
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().oliveScrollbar(listState).testTag("activity_list"),
            state = listState,
            contentPadding = PaddingValues(
                start = OliveSpace.lg,
                end = OliveSpace.lg,
                top = OliveSpace.xs,
                bottom = LocalPrivateBottomClearance.current,
            ),
        ) {
            if (session.loadingHistory || session.historyLoadFailed) {
                item {
                    if (session.loadingHistory) LoadingSkeleton(SkeletonLayout.History, rows = 3)
                    else AccessibleMessage(stringResource(R.string.account_history_load_failed))
                }
                return@LazyColumn
            }
            item {
                ActivityCategoryChips(selected) { if (it == null) session.activityBack() else session.showActivityCategory(it) }
                // The hint goes away as soon as there is any history to read.
                if (selected == null && settings.isEmpty() && triggers.isEmpty() && attempts.isEmpty() && privacy.isEmpty()) {
                    OliveHint(uiText(R.string.activity_idea_private), Modifier.padding(top = OliveSpace.md))
                }
                OliveSection(Modifier.padding(top = OliveSpace.md).walkthroughTarget("activity_date_filters")) {
                    Column(Modifier.padding(OliveSpace.md), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                        ActivityDateTimePicker(uiText(R.string.from), from, "activity_from") { from = it }
                        ActivityDateTimePicker(uiText(R.string.to), to, "activity_to") { to = it }
                    }
                }
            }
            if (selected == null || selected == ActivityCategory.Settings) {
                item {
                    ActivitySectionTitle(
                        stringResource(R.string.settings_history),
                        Icons.Outlined.Settings,
                        OliveTint.Olive,
                        OliveTint.Olive.shape,
                        Modifier.walkthroughTarget("activity_settings_section"),
                    )
                }
                if (settings.isEmpty()) item { ActivityEmptyRow(stringResource(R.string.no_settings_activity_yet)) }
                val shown = visible(ActivityCategory.Settings, settings)
                val times = shown.map { it.timestamp }
                itemsIndexed(shown, key = { _, event -> event.id }) { index, event ->
                    ActivityTimelineRow(activityRowPlace(times, index), event.timestamp, "settings_history_row") {
                        Text("${event.area} · ${event.action}", fontWeight = FontWeight.SemiBold)
                        event.changes.forEach { change ->
                            Text(
                                "${change.field}: ${
                                    change.before.ifBlank {
                                        uiText(
                                            R.string.empty
                                        )
                                    }
                                } → ${change.after.ifBlank { uiText(R.string.empty) }}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                // The summary shows only the five newest setting changes.
                if (selected == null && settings.size > 5) item {
                    SeeMoreButton { session.showActivityCategory(ActivityCategory.Settings) }
                }
            }
            // Show trigger history on the summary and its full category page.
            if (selected == null || selected == ActivityCategory.Triggers) {
                item { ActivitySectionTitle(stringResource(R.string.trigger_history), Icons.Outlined.Warning, OliveTint.Gold, OliveTint.Gold.shape) }
                if (triggers.isEmpty()) item { ActivityEmptyRow(stringResource(R.string.no_trigger_activity_yet)) }
                val shown = visible(ActivityCategory.Triggers, triggers)
                val times = shown.map { it.timestamp }
                itemsIndexed(shown, key = { _, event -> event.id }) { index, event ->
                    ActivityTimelineRow(activityRowPlace(times, index), event.timestamp, "trigger_history_row") {
                        Text(event.source, fontWeight = FontWeight.SemiBold)
                        if (event.pinAttempts > 0) Text(
                            "${stringResource(R.string.pin_attempts)}: ${event.pinAttempts} · ${
                                // Translates the stored result of the last PIN attempt.
                                when (event.lastResult) {
                                    "Accepted" -> uiText(R.string.accepted); "Incorrect PIN" -> uiText(
                                    R.string.incorrect_pin
                                ); "No PIN attempt" -> uiText(
                                    R.string.no_pin_attempt
                                ); else -> event.lastResult
                                }
                            }",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                // The summary shows only the five newest trigger events.
                if (selected == null && triggers.size > 5) item {
                    SeeMoreButton { session.showActivityCategory(ActivityCategory.Triggers) }
                }
            }
            // Show failed PIN attempts on the summary and their full category page.
            if (selected == null || selected == ActivityCategory.PinAttempts) {
                item { ActivitySectionTitle(stringResource(R.string.pin_attempt_history), Icons.Outlined.Lock, OliveTint.Clay, OliveTint.Clay.shape) }
                // Tell the user when no failed private entry attempts were recorded.
                if (attempts.isEmpty()) item { ActivityEmptyRow(stringResource(R.string.no_failed_attempts_recorded)) }
                val shown = visible(ActivityCategory.PinAttempts, attempts)
                val times = shown.map { it.timestamp }
                itemsIndexed(shown, key = { _, attempt -> attempt.id }) { index, attempt ->
                    ActivityTimelineRow(activityRowPlace(times, index), attempt.timestamp, "attempt_row") {
                        Text(stringResource(R.string.incorrect_pin))
                    }
                }
                // The summary shows only the five newest failed attempts.
                if (selected == null && attempts.size > 5) item {
                    SeeMoreButton { session.showActivityCategory(ActivityCategory.PinAttempts) }
                }
            }
            if (selected == null || selected == ActivityCategory.Privacy) {
                item { ActivitySectionTitle(stringResource(R.string.privacy_events), Icons.Outlined.Visibility, OliveTint.Sky, OliveTint.Sky.shape) }
                // Tell the user when Android has not reported any screen capture events.
                if (privacy.isEmpty()) item { ActivityEmptyRow(stringResource(R.string.no_capture_events_reported_by_android)) }
                val shown = visible(ActivityCategory.Privacy, privacy)
                val times = shown.map { it.timestamp }
                itemsIndexed(shown, key = { _, event -> event.id }) { index, event ->
                    ActivityTimelineRow(activityRowPlace(times, index), event.timestamp) {
                        Text(event.action)
                    }
                }
                // The summary shows only the five newest privacy events.
                if (selected == null && privacy.size > 5) item {
                    SeeMoreButton { session.showActivityCategory(ActivityCategory.Privacy) }
                }
            }
        }
    }
}

/** Shows every category on one scrollable row, so the filter stays compact and visible. */
@Composable
private fun ActivityCategoryChips(selected: ActivityCategory?, onSelect: (ActivityCategory?) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup()
            .padding(top = OliveSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        (listOf<ActivityCategory?>(null) + ActivityCategory.entries).forEach { category ->
            val active = category == selected
            com.olive.app.ui.shared.OliveFilterChip(
                selected = active,
                onClick = { if (!active) onSelect(category) },
                label = {
                    Text(
                        stringResource(when (category) {
                            null -> R.string.support_tab_all
                            ActivityCategory.Settings -> R.string.settings
                            ActivityCategory.Triggers -> R.string.v4_activity_triggers
                            ActivityCategory.PinAttempts -> R.string.v4_activity_pin
                            ActivityCategory.Privacy -> R.string.v4_activity_privacy
                        }),
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                colors = oliveFilterChipColors(),
                shape = OlivePill,
                border = oliveFilterChipBorder(active),
                modifier = Modifier.heightIn(min = 48.dp)
                    .testTag("activity_filter_${category?.name?.lowercase(Locale.ROOT) ?: "all"}"),
            )
        }
    }
}

/** Opens the full list of one category from the overview. */
@Composable
private fun SeeMoreButton(onClick: () -> Unit) {
    OliveFilledTonalButton(onClick, Modifier.fillMaxWidth().padding(top = OliveSpace.sm)) {
        Text(stringResource(R.string.see_more))
    }
}

private enum class ReadinessIssue(val explanation: Int, val action: Int, val icon: ImageVector) {
    Location(R.string.emergency_readiness_location, R.string.emergency_readiness_allow_location, Icons.Outlined.LocationOn),
    DeviceLocation(R.string.emergency_readiness_device_location, R.string.emergency_readiness_enable_location, Icons.Outlined.MyLocation),
    Background(R.string.emergency_readiness_background, R.string.emergency_readiness_allow_background, Icons.Outlined.Explore),
    AppNotifications(R.string.emergency_readiness_notifications, R.string.emergency_readiness_notification_settings, Icons.Outlined.Notifications),
    TrackingNotifications(R.string.emergency_readiness_notifications, R.string.emergency_readiness_notification_settings, Icons.Outlined.Notifications),
}

/**
 * Computes emergency readiness issues for this context.
 *
 * @receiver The Android context used to read permission and system settings.
 */
private fun Context.emergencyReadinessIssues(localMode: Boolean): List<ReadinessIssue> = buildList {
    /**
     * Computes granted.
     */
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this@emergencyReadinessIssues, permission) == PackageManager.PERMISSION_GRANTED

    val hasLocation = granted(Manifest.permission.ACCESS_COARSE_LOCATION) || granted(Manifest.permission.ACCESS_FINE_LOCATION)
    if (!hasLocation) add(ReadinessIssue.Location)
    val locationManager = getSystemService(LocationManager::class.java)
    if (locationManager != null && !LocationManagerCompat.isLocationEnabled(locationManager)) {
        add(ReadinessIssue.DeviceLocation)
    }

    if (!localMode) {
        if (hasLocation && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        ) {
            add(ReadinessIssue.Background)
        }
        val channel = getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(OliveNotificationManager.CHANNEL_LOCATION)
        when {
            !NotificationManagerCompat.from(this@emergencyReadinessIssues).areNotificationsEnabled() ->
                add(ReadinessIssue.AppNotifications)
            channel?.importance == NotificationManager.IMPORTANCE_NONE -> add(ReadinessIssue.TrackingNotifications)
        }
    }
}

/**
 * Renders the emergency readiness card composable.
 */
@Composable
internal fun EmergencyReadinessCard(accountId: String, localMode: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val requestLocation = LocalLocationPermissionRequest.current
    val requestBackground = LocalBackgroundLocationPermissionRequest.current
    val openSystem = LocalSafeSystemLauncher.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) {
        context.getSharedPreferences("olive_emergency_readiness", Context.MODE_PRIVATE)
    }
    val snoozeKey = "snoozed_until:$accountId"
    var remindAt by remember(snoozeKey) { mutableLongStateOf(preferences.getLong(snoozeKey, 0L)) }
    var issues by remember(accountId, localMode) { mutableStateOf(emptyList<ReadinessIssue>()) }
    var opening by remember(accountId) { mutableStateOf(false) }
    var settingsError by remember(accountId) { mutableStateOf(false) }
    /**
     * Checks the target.
     */
    fun check() {
        issues = if (System.currentTimeMillis() < remindAt) emptyList()
        else context.emergencyReadinessIssues(localMode)
    }
    LaunchedEffect(context, lifecycle, accountId, localMode) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                check()
                delay(5.minutes)
            }
        }
    }
    if (issues.isEmpty()) return

    /**
     * Opens settings.
     *
     * @param intent Android intent containing the action and optional extras for this component.
     */
    fun openSettings(intent: Intent) {
        settingsError = !openSystem(intent)
    }
    /**
     * Requests access.
     *
     * @param request Function used to transform or provide request.
     */
    fun requestAccess(request: suspend () -> Boolean) {
        opening = true
        scope.launch {
            try {
                request()
                check()
            } finally {
                opening = false
            }
        }
    }
    OliveSection(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                Text(
                    stringResource(R.string.emergency_readiness_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(stringResource(R.string.resources_readiness_intro), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            issues.forEach { issue ->
                HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                Row(horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                    OliveIconBadge(issue.icon, OliveTileColor.Sky, 42.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                        Text(stringResource(issue.explanation), style = MaterialTheme.typography.bodyMedium)
                        if (issue == ReadinessIssue.Background && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            Text(
                                stringResource(
                                    R.string.emergency_readiness_location_settings_path,
                                    context.packageManager.backgroundPermissionOptionLabel.toString(),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        OliveFilledTonalButton(
                            enabled = !opening,
                            onClick = {
                                settingsError = false
                                when (issue) {
                                    ReadinessIssue.Location -> requestAccess(requestLocation)
                                    ReadinessIssue.Background -> requestBackground?.let { requestAccess(it) } ?: check()
                                    ReadinessIssue.DeviceLocation -> openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                    ReadinessIssue.AppNotifications -> openSettings(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                    )
                                    ReadinessIssue.TrackingNotifications -> openSettings(
                                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            .putExtra(Settings.EXTRA_CHANNEL_ID, OliveNotificationManager.CHANNEL_LOCATION),
                                    )
                                }
                            },
                        ) { Text(stringResource(issue.action)) }
                    }
                }
            }
            if (settingsError) Text(
                stringResource(R.string.app_permissions_settings_unavailable),
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(enabled = !opening, onClick = {
                remindAt = System.currentTimeMillis() + 1.days.inWholeMilliseconds
                preferences.edit { putLong(snoozeKey, remindAt) }
                issues = emptyList()
            }) { Text(stringResource(R.string.emergency_readiness_remind_later)) }
        }
    }
}
