// Fitness cover users with a connected watch, shows today's heart rate summary.
package com.olive.app.ui.covers.fitness

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.repeatOnLifecycle
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.oliveScrollbar
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Shows the heart rate vitals: the latest reading, four daily measures, the day's chart,
 * the 14-day resting trend, then the range selector, watch status and a short note.
 *
 * @param snapshot Fitness snapshot with heart rate history and watch status.
 * @param listState Scroll state controlling the vitals [LazyColumn].
 */
@Composable
internal fun FitnessVitalsPage(
    snapshot: FitnessSnapshot,
    listState: LazyListState = rememberLazyListState(),
) {
    val history = snapshot.heartRateHistory
    var selectedDate by remember { mutableStateOf(history.lastOrNull()?.date ?: LocalDate.now()) }
    var userSelectedDate by remember { mutableStateOf(false) }
    LaunchedEffect(history) {
        if (!userSelectedDate && history.isNotEmpty()) {
            selectedDate = history.last().date
        }
    }
    val selectedVitals = history.firstOrNull { it.date == selectedDate }
    LazyColumn(
        modifier = Modifier.fillMaxSize().oliveScrollbar(listState).testTag("fitness_vitals"),
        state = listState,
        contentPadding = PaddingValues(FitSpace.lg),
        verticalArrangement = Arrangement.spacedBy(FitSpace.xl),
    ) {
        // Keys keep the page still when another day adds or removes a card.
        item(key = "hero") { VitalsHero(selectedVitals) }
        item(key = "tiles") { VitalsTiles(selectedVitals) }
        if (selectedVitals != null) {
            if (selectedVitals.samples.isNotEmpty()) item(key = "day") { HeartRateDayCard(selectedVitals) }
        } else {
            item {
                WatchMessageCard(
                    message = when {
                        history.isNotEmpty() -> stringResource(R.string.fitness_vitals_no_data)
                        snapshot.watchConnected -> stringResource(
                            R.string.fitness_vitals_waiting_for_reading
                        )
                        snapshot.watchSeenWithinFourteenDays -> stringResource(
                            R.string.fitness_vitals_no_recent_readings
                        )
                        else -> stringResource(R.string.fitness_vitals_watch_required)
                    },
                    title = if (history.isEmpty()) stringResource(R.string.fitheart_no_reading_title) else null,
                )
            }
        }
        if (history.isNotEmpty()) {
            item(key = "trend") { RestingTrendCard(history = history, selectedDate = selectedDate) }
            item(key = "graph") {
                HeartRateGraphCard(
                    history = history,
                    selectedDate = selectedDate,
                    onDateSelected = { date ->
                        userSelectedDate = true
                        selectedDate = date
                    },
                )
            }
        }
        if (selectedVitals != null) {
            item(key = "watch") { WatchStatusCard(selectedVitals, snapshot.watchConnected) }
            item {
                Text(
                    text = stringResource(R.string.fitness_vitals_resting_explanation),
                    color = FitColors.subtle,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/**
 * Two rows of two white tiles: resting, average, peak and lowest heart rate. Each has a coloured bar at its start edge.
 * Peak and lowest show the time of that reading when the watch recorded it.
 *
 * @param vitals Readings of the chosen day, or null when there are none.
 */
@Composable
private fun VitalsTiles(vitals: HeartRateVitals?) {
    val bpm = stringResource(R.string.fitness_bpm)
    val peakTime = vitals?.let { day -> day.samples.firstOrNull { it.bpm == day.peakBpm }?.recordedAt }?.let(::vitalsClock)
    val lowestTime = vitals?.let { day -> day.samples.firstOrNull { it.bpm == day.lowestBpm }?.recordedAt }?.let(::vitalsClock)
    val singleColumn = LocalConfiguration.current.screenWidthDp < 400 || LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    Column(verticalArrangement = Arrangement.spacedBy(FitSpace.lg)) {
        (0..3).toList().chunked(if (singleColumn) 1 else 2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.lg)) {
                pair.forEach { index ->
                    VitalsTile(
                        modifier = Modifier.weight(1f),
                        label = stringResource(when (index) {
                            0 -> R.string.fitness_resting_heart_rate
                            1 -> R.string.fitness_average_heart_rate
                            2 -> R.string.fitness_peak_heart_rate
                            else -> R.string.fitness_lowest_heart_rate
                        }),
                        tone = when (index) {
                            0 -> FitTone.Leaf
                            1 -> FitTone.Slate
                            2 -> FitTone.Ember
                            else -> FitTone.Water
                        },
                        value = when (index) {
                            0 -> vitals?.restingBpm
                            1 -> vitals?.averageBpm
                            2 -> vitals?.peakBpm
                            else -> vitals?.lowestBpm
                        }?.toString() ?: "—",
                        unit = bpm,
                        time = when (index) { 2 -> peakTime; 3 -> lowestTime; else -> null },
                    )
                }
            }
        }
    }
}

/**
 * One measure tile: a coloured bar at the start edge, the value with its unit, then the label and time.
 *
 * @param modifier Modifier applied to the tile.
 * @param label Name of the measure.
 * @param tone Colour of the start bar and the tile's accent.
 * @param value Number as text, or a dash when missing.
 * @param unit Unit shown after the value.
 * @param time Time of the reading, shown after the label when known.
 */
@Composable
private fun VitalsTile(
    modifier: Modifier,
    label: String,
    tone: FitTone,
    value: String,
    unit: String,
    time: String?,
) {
    val labelLine = if (time != null) stringResource(R.string.fitheart_with_time, label, time) else label
    FitCard(
        modifier.clearAndSetSemantics { contentDescription = "$labelLine, $value $unit" },
        padding = FitSpace.md,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(48.dp).clip(RoundedCornerShape(2.dp)).background(tone.vivid))
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        value,
                        color = FitColors.ink,
                        style = MaterialTheme.typography.headlineSmall.tabularDigits,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(unit, color = FitColors.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                Text(labelLine, color = FitColors.subtle, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/**
 * Draws up to 14 days of heart rate ranges, with tap and accessibility actions to change the chosen day.
 * Kept quiet at the end of the page.
 *
 * @param onDateSelected Called when date selected is triggered.
 */
@Composable
private fun HeartRateGraphCard(
    history: List<HeartRateVitals>,
    selectedDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
) {
    val overallLowest = history.minOfOrNull(HeartRateVitals::lowestBpm) ?: 0
    val overallPeak = history.maxOfOrNull(HeartRateVitals::peakBpm) ?: 0
    val selectedVitals = history.firstOrNull { it.date == selectedDate }
    val minimum = (floor(overallLowest / 25f) * 25f).coerceAtLeast(0f)
    val maximum = (ceil(overallPeak / 25f) * 25f).coerceAtLeast(minimum + 50f)
    val axisLabels = generateSequence(minimum.toInt()) { previous ->
        (previous + 25).takeIf { it <= maximum.toInt() }
    }.toList().asReversed()
    val endDate = LocalDate.now()
    val startDate = endDate.minusDays(13)
    val locale = LocalConfiguration.current.locales[0]
    val selectedDateText = selectedDate.format(
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    )
    val graphDescription = if (selectedVitals == null) {
        "$selectedDateText. ${stringResource(R.string.fitness_vitals_no_data)}"
    } else {
        buildString {
            append(selectedDateText)
            append(". ")
            append(stringResource(R.string.fitness_vitals_range, selectedVitals.lowestBpm, selectedVitals.peakBpm))
            append(". ")
            append(stringResource(R.string.fitness_vitals_average, selectedVitals.averageBpm))
        }
    }
    val previousDayLabel = stringResource(R.string.fitness_previous_day)
    val nextDayLabel = stringResource(R.string.fitness_next_day)

    FitCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = graphDescription },
            verticalArrangement = Arrangement.spacedBy(FitSpace.sm),
        ) {
            Text(
                text = stringResource(R.string.fitness_heart_rate_graph),
                color = FitColors.subtle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            Text(selectedDateText, color = FitColors.subtle, style = MaterialTheme.typography.labelLarge)
            if (selectedVitals != null) {
                Text(
                    text = stringResource(R.string.fitness_vitals_range, selectedVitals.lowestBpm, selectedVitals.peakBpm),
                    color = FitColors.ink,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().height(150.dp).clearAndSetSemantics {
                contentDescription = graphDescription
                customActions = listOf(
                    CustomAccessibilityAction(previousDayLabel) {
                        if (selectedDate > startDate) {
                            onDateSelected(selectedDate.minusDays(1))
                            true
                        } else false
                    },
                    CustomAccessibilityAction(nextDayLabel) {
                        if (selectedDate < endDate) {
                            onDateSelected(selectedDate.plusDays(1))
                            true
                        } else false
                    },
                )
            },
            contentAlignment = Alignment.Center,
        ) {
            val gridPrimary = FitColors.hairline
            val selectedBand = FitTone.Ember.soft
            val drawMuted = FitColors.subtle
            val reveal = rememberFitProgress(1f)
            val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
            val drawHeart = FitTone.Ember.vivid
            Canvas(
                Modifier.fillMaxSize().pointerInput(startDate, endDate, mirrored) {
                    detectTapGestures { tap ->
                        val left = 42.dp.toPx()
                        val right = size.width - 6.dp.toPx()
                        val x = if (mirrored) size.width - tap.x else tap.x
                        val dayIndex = (
                            ((x - left) / (right - left).coerceAtLeast(1f)) * 13f
                        ).roundToInt().coerceIn(0, 13)
                        onDateSelected(startDate.plusDays(dayIndex.toLong()))
                    }
                }
            ) {
                val left = 42.dp.toPx()
                val right = size.width - 6.dp.toPx()
                val top = 8.dp.toPx()
                val bottom = size.height - 22.dp.toPx()
                val width = right - left
                val height = bottom - top
                // Days run from the reading side, to match the numbers under the chart.
                fun dayX(index: Int) = (left + width * index / 13f).let { if (mirrored) size.width - it else it }
                axisLabels.forEachIndexed { index, _ ->
                    val y = top + height * index / (axisLabels.size - 1).coerceAtLeast(1).toFloat()
                    drawLine(
                        color = gridPrimary,
                        start = Offset(if (mirrored) size.width - left else left, y),
                        end = Offset(if (mirrored) size.width - right else right, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
                val selectedDayIndex = java.time.temporal.ChronoUnit.DAYS
                    .between(startDate, selectedDate).toInt().coerceIn(0, 13)
                val selectedX = dayX(selectedDayIndex)
                val dayWidth = width / 14f
                drawRoundRect(
                    color = selectedBand,
                    topLeft = Offset(selectedX - dayWidth / 2f, top),
                    size = Size(dayWidth, height),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                )
                history.forEach { day ->
                    val dayIndex = java.time.temporal.ChronoUnit.DAYS
                        .between(startDate, day.date).toInt().coerceIn(0, 13)
                    val x = dayX(dayIndex)
                    val lowFraction = (day.lowestBpm - minimum) / (maximum - minimum)
                    val peakFraction = (day.peakBpm - minimum) / (maximum - minimum)
                    val isSelected = day.date == selectedDate
                    drawLine(
                        color = if (isSelected) drawHeart else drawMuted,
                        start = Offset(x, bottom - height * lowFraction),
                        end = Offset(x, bottom - height * (lowFraction + (peakFraction - lowFraction) * reveal.value)),
                        strokeWidth = if (isSelected) 10.dp.toPx() else 7.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
            Column(
                modifier = Modifier.align(Alignment.CenterStart).height(128.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                axisLabels.forEach { label ->
                    Text(label.toString(), color = FitColors.subtle, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            (0L..13L).toList().chunked(5).forEach { week ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
                    week.forEach { offset ->
                        val date = startDate.plusDays(offset)
                        val selected = date == selectedDate
                        Box(
                            modifier = Modifier.weight(1f).height(48.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { onDateSelected(date) },
                                ).semantics {
                                    contentDescription = date.format(
                                        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) Box(
                                Modifier.fillMaxWidth().height(32.dp).background(FitTone.Ember.fill, RoundedCornerShape(10.dp)),
                            )
                            Text(
                                text = date.dayOfMonth.toString(),
                                color = if (selected) FitTone.Ember.onFill else FitColors.subtle,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                    repeat(5 - week.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * Explains whether recent Wear OS heart rate data is available.
 *
 * @param vitals Readings of the chosen day.
 * @param watchConnected Whether a watch is connected right now.
 */
@Composable
private fun WatchStatusCard(vitals: HeartRateVitals, watchConnected: Boolean) {
    val locale = LocalConfiguration.current.locales[0]
    val dateText = if (vitals.date == LocalDate.now()) {
        stringResource(R.string.today)
    } else {
        vitals.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    }
    val connectionText = stringResource(
        if (watchConnected) R.string.fitness_watch_connected else R.string.fitness_watch_not_connected
    )
    val updatedText = stringResource(R.string.fitness_vitals_updated, vitalsClock(vitals.lastUpdatedAt))
    FitCard(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$connectionText. $dateText. $updatedText" }) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FitSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FitIconBadge(Icons.Outlined.Watch, if (watchConnected) FitTone.Leaf else FitTone.Ember)
            Column(Modifier.weight(1f)) {
                Text(connectionText, fontWeight = FontWeight.SemiBold, color = FitColors.ink)
                Text(
                    stringResource(R.string.fitness_vitals_data_date, dateText),
                    color = FitColors.subtle, style = MaterialTheme.typography.labelMedium,
                )
                Text(updatedText, color = FitColors.subtle, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * Shows the plain empty state when no Wear OS heart rate data has been received.
 *
 * @param message Setup text explaining how to connect a watch.
 * @param title Optional short heading above the message.
 */
@Composable
private fun WatchMessageCard(message: String, title: String? = null) {
    FitEmptyState(Icons.Outlined.Watch, message, tone = FitTone.Ember, title = title)
}

/**
 * Asks for Health Connect permissions once per visit, when the cover opens for a signed-in account.
 *
 * @param enabled Whether the connection controls accept input.
 */
@Composable
internal fun FitnessHealthConnection(accountId: String, enabled: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var checked by androidx.compose.runtime.saveable.rememberSaveable(accountId) { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        FitnessHealthConnect.schedule(context, accountId)
    }
    LaunchedEffect(accountId, enabled, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            // Check once per cover visit, before launching, dismissal or permission-screen return must not loop.
            if (checked || !enabled || accountId == "guest" ||
                fitnessAuthenticatedUid() != accountId || !FitnessHealthConnect.available(context)) return@repeatOnLifecycle
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val wanted = FitnessHealthConnect.permissionsFor(client)
                val missing = wanted - client.permissionController.getGrantedPermissions()
                checked = true
                if (missing.isNotEmpty()) launcher.launch(missing)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
              catch (_: Exception) { /* An unavailable provider must not prevent the cover from opening. */ }
        }
    }
}

/** Shows the Health Connect privacy text in its own screen. */
internal class FitnessHealthPrivacyActivity : androidx.activity.ComponentActivity() {
    /**
     * Sets up the privacy text when Android creates the component.
     *
     * @param savedInstanceState Bundle restored from a previous instance, or null on a fresh launch.
     */
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(android.widget.TextView(this).apply {
            text = getString(R.string.fitness_health_privacy)
            textSize = 18f
            setPadding(32, 48, 32, 32)
        })
    }
}
