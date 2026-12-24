// Starts and controls private GPS-tracked outdoor workouts.
package com.olive.app.ui.covers.fitness

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveCard as Card
import com.olive.app.ui.shared.OliveFilledTonalButton as FilledTonalButton
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.olive.app.R
import com.olive.app.data.location.LocationRoute
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.location.RouteCoordinate
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.user.location.InteractiveLocationMap
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/**
 * Shows workout type, live controls, route, and recent outdoor workouts.
 *
 * @param enabled Whether the workout controls accept input.
 * @param workoutStore Optional local [FitnessWorkoutStore] instance for workout persistence.
 * @param initialState Optional preloaded active workout and recent history pair.
 */
@Composable
internal fun FitnessOutdoorWorkoutCard(
    accountId: String,
    enabled: Boolean,
    workoutStore: FitnessWorkoutStore? = null,
    initialState: Pair<OutdoorWorkoutSnapshot, List<OutdoorWorkoutSnapshot>>? = null,
) {
    val context = LocalContext.current
    val store = workoutStore ?: remember(context, accountId) { FitnessWorkoutStore(context, accountId) }
    var workout by remember(store) { mutableStateOf(initialState?.first ?: store.snapshot()) }
    var recentWorkouts by remember(store) { mutableStateOf(initialState?.second ?: store.history()) }
    var currentTime by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedType by remember { mutableStateOf(OutdoorWorkoutType.WALK) }
    var pendingType by remember { mutableStateOf<OutdoorWorkoutType?>(null) }
    var permissionDenied by remember { mutableStateOf(false) }
    var previousActive by remember { mutableStateOf(workout.active) }
    val workoutHeadingFocus = remember { FocusRequester() }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val type = pendingType
        pendingType = null
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true && type != null) {
            permissionDenied = false
            FitnessWorkoutController.start(context, accountId, type)
        } else {
            permissionDenied = true
        }
    }

    DisposableEffect(store) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            workout = store.snapshot()
            recentWorkouts = store.history()
            currentTime = System.currentTimeMillis()
        }
        store.preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { store.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    // Refreshes the elapsed workout timer and route once per second only while a workout is active.
    LaunchedEffect(store, workout.active) {
        if (!workout.active) return@LaunchedEffect
        while (true) {
            delay(1_000L.milliseconds)
            val refreshed = store.snapshot()
            workout = refreshed
            if (!refreshed.active) recentWorkouts = store.history()
            currentTime = System.currentTimeMillis()
        }
    }
    // Keep focus in the workout card when starting or finishing changes its controls.
    LaunchedEffect(workout.active) {
        if (workout.active != previousActive) {
            previousActive = workout.active
            withFrameNanos { }
            workoutHeadingFocus.requestFocusSafely()
        }
    }

    /**
     * Starts GPS tracking now, or asks for precise location first.
     */
    fun startWorkout(type: OutdoorWorkoutType) {
        val preciseLocationGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (preciseLocationGranted) {
            FitnessWorkoutController.start(context, accountId, type)
        } else {
            pendingType = type
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
            )
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = FitnessCardShape,
            colors = CardDefaults.cardColors(containerColor = ElevatedPaper, contentColor = Ink),
            border = FitnessCardBorder,
            elevation = FitnessCardElevation,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(OliveSpace.lg),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val workoutTitle = stringResource(R.string.fitness_outdoor_workout)
                    val workoutSubtitle = stringResource(R.string.fitness_outdoor_workout_description)
                    OliveIconBadge(Icons.Outlined.Terrain, OliveTileColor.Leaf, 40.dp, filled = false)
                    Column(
                        Modifier.weight(1f).focusRequester(workoutHeadingFocus).focusable()
                            .clearAndSetSemantics {
                                contentDescription = "$workoutTitle. $workoutSubtitle"
                                heading()
                            },
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            workoutTitle,
                            color = Ink,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            workoutSubtitle,
                            color = Muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                // Show live controls during a workout. Otherwise show the start choices.
                if (workout.active) {
                    ActiveWorkoutContent(
                        workout = workout,
                        currentTime = currentTime,
                        enabled = enabled,
                        onPause = { FitnessWorkoutController.pause(context, accountId) },
                        onResume = { FitnessWorkoutController.resume(context, accountId) },
                        onFinish = { FitnessWorkoutController.finish(context, accountId) },
                    )
                } else {
                    WorkoutTypeSelector(selectedType) { selectedType = it }
                    Button(
                        onClick = { startWorkout(selectedType) },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null)
                        Spacer(Modifier.size(OliveSpace.sm))
                        Text(stringResource(R.string.fitness_start_outdoor_workout))
                    }
                    if (permissionDenied) {
                        OliveNotice(
                            stringResource(R.string.fitness_precise_location_required),
                            modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                            icon = Icons.Outlined.LocationOff,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        if (!workout.active && recentWorkouts.isNotEmpty()) {
            RecentWorkoutHistory(recentWorkouts)
        }
    }
}

/**
 * Draws the workout type selector for the fitness cover.
 *
 * @param onSelected Receives the selected workout type.
 */
@Composable
private fun WorkoutTypeSelector(
    selected: OutdoorWorkoutType,
    onSelected: (OutdoorWorkoutType) -> Unit,
) {
    val perRow = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
        OutdoorWorkoutType.entries.chunked(perRow).forEach { types ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                types.forEach { type -> WorkoutTypeChip(Modifier.weight(1f), type, selected, onSelected) }
            }
        }
    }
}

/**
 * Draws one selectable walking, running, cycling, or hiking option.
 *
 * @param modifier Modifier applied to the option button.
 * @param onSelected Receives the workout type chosen by the user.
 */
@Composable
private fun WorkoutTypeChip(
    modifier: Modifier,
    type: OutdoorWorkoutType,
    selected: OutdoorWorkoutType,
    onSelected: (OutdoorWorkoutType) -> Unit,
) {
    val label = workoutTypeLabel(type)
    FilterChip(
        selected = selected == type,
        onClick = { onSelected(type) },
        label = { Text(label) },
        leadingIcon = { Icon(fitnessWorkoutIcon(type), null, Modifier.size(20.dp)) },
        shape = RoundedCornerShape(12.dp),
        colors = com.olive.app.ui.shared.oliveFilterChipColors(),
        border = com.olive.app.ui.shared.oliveFilterChipBorder(selected == type),
        modifier = modifier.heightIn(min = 48.dp),
    )
}

/** Picks the icon that stands for a workout type. */
private fun fitnessWorkoutIcon(type: OutdoorWorkoutType): ImageVector = when (type) {
    OutdoorWorkoutType.WALK -> Icons.AutoMirrored.Outlined.DirectionsWalk
    OutdoorWorkoutType.RUN -> Icons.AutoMirrored.Outlined.DirectionsRun
    OutdoorWorkoutType.CYCLE -> Icons.AutoMirrored.Outlined.DirectionsBike
    OutdoorWorkoutType.HIKE -> Icons.Outlined.Hiking
}

/**
 * Shows live distance, duration, pace, map, pause, and finish controls.
 *
 * @param enabled Whether the live workout controls accept input.
 * @param onPause Called when pause is triggered.
 * @param onResume Called when resume is triggered.
 * @param onFinish Called when finish is triggered.
 */
@Composable
private fun ActiveWorkoutContent(
    workout: OutdoorWorkoutSnapshot,
    currentTime: Long,
    enabled: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
) {
    val elapsed = workout.elapsedMillis(currentTime)
    val pace = FitnessWorkoutMath.paceMinutesPerKilometre(workout.distanceMeters, elapsed)
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    OliveChip(workoutTypeLabel(workout.type), icon = fitnessWorkoutIcon(workout.type))
    WorkoutLocationMap(workout, elapsed)
    WorkoutMetric(
        formatDistance(workout.distanceMeters),
        stringResource(R.string.distance),
        MaterialTheme.typography.displayMedium,
        Modifier.fillMaxWidth(),
    )
    val timeMetric: @Composable (Modifier) -> Unit = { modifier ->
        WorkoutMetric(
            formatDuration(elapsed),
            stringResource(R.string.fitness_duration),
            MaterialTheme.typography.headlineMedium,
            modifier,
        )
    }
    val paceMetric: @Composable (Modifier) -> Unit = { modifier ->
        WorkoutMetric(
            formatPace(pace),
            stringResource(R.string.fitness_pace),
            MaterialTheme.typography.headlineMedium,
            modifier,
        )
    }
    val pauseButton: @Composable (Modifier) -> Unit = { modifier ->
        FilledTonalButton(
            onClick = if (workout.paused) onResume else onPause,
            enabled = enabled,
            modifier = modifier.heightIn(min = 64.dp),
        ) {
            Icon(if (workout.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, null)
            Spacer(Modifier.size(OliveSpace.xs))
            Text(
                stringResource(
                    if (workout.paused) R.string.fitness_resume else R.string.fitness_pause
                )
            )
        }
    }
    val finishButton: @Composable (Modifier) -> Unit = { modifier ->
        Button(
            onClick = onFinish,
            enabled = enabled,
            modifier = modifier.heightIn(min = 64.dp),
            colors = ButtonDefaults.buttonColors(containerColor = FitnessStopRed, contentColor = Paper),
        ) {
            Icon(Icons.Outlined.Stop, null)
            Spacer(Modifier.size(OliveSpace.xs))
            Text(stringResource(R.string.fitness_finish))
        }
    }
    if (stacked) {
        timeMetric(Modifier.fillMaxWidth())
        paceMetric(Modifier.fillMaxWidth())
        pauseButton(Modifier.fillMaxWidth())
        finishButton(Modifier.fillMaxWidth())
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            timeMetric(Modifier.weight(1f))
            paceMetric(Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            pauseButton(Modifier.weight(1f))
            finishButton(Modifier.weight(1f))
        }
    }
}

/**
 * Draws the workout location map for the fitness cover.
 *
 * @param elapsedMillis Elapsed workout time, in milliseconds.
 */
@Composable
private fun WorkoutLocationMap(workout: OutdoorWorkoutSnapshot, elapsedMillis: Long) {
    val points = workout.route
    Box(
        modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp)).background(OliveTrack),
        contentAlignment = Alignment.Center,
    ) {
        // Hide the route map until the workout has at least one GPS point.
        if (points.isEmpty()) {
            Column(
                Modifier.padding(OliveSpace.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Icon(Icons.Outlined.GpsNotFixed, null, Modifier.size(32.dp), tint = Muted)
                Text(
                    stringResource(R.string.fitness_waiting_for_gps),
                    color = Muted,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val latest = points.last()
            val marker = MapLocationPoint(
                uid = FITNESS_WORKOUT_MAP_UID,
                name = workoutTypeLabel(workout.type),
                latitude = latest.latitude,
                longitude = latest.longitude,
                updatedAt = latest.recordedAt,
                live = workout.active && !workout.paused,
            )
            val route = points.takeIf { it.size >= 2 }?.let { routePoints ->
                LocationRoute(
                    coordinates = routePoints.map {
                        RouteCoordinate(it.latitude, it.longitude)
                    },
                    distanceMeters = workout.distanceMeters,
                    durationSeconds = elapsedMillis / 1_000.0,
                    directions = emptyList(),
                )
            }
            InteractiveLocationMap(
                points = listOf(marker),
                ownPointUid = FITNESS_WORKOUT_MAP_UID,
                showOwnPointInBlue = true,
                route = route,
                navigationActive = workout.active && !workout.paused,
                modifier = Modifier.fillMaxWidth().height(220.dp),
            )
        }
    }
}

/**
 * Shows up to five recent outdoor workouts.
 */
@Composable
private fun RecentWorkoutHistory(workouts: List<OutdoorWorkoutSnapshot>) {
    val recent = workouts.take(5)
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Text(
            stringResource(R.string.fitness_recent_outdoor_workouts),
            style = MaterialTheme.typography.titleLarge,
            color = Ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        FitnessFoodCard {
            recent.forEachIndexed { index, workout ->
                val workoutDescription = buildString {
                    append(workoutTypeLabel(workout.type))
                    append(". ${formatWorkoutDate(workout.finishedAt)}. ")
                    append("${stringResource(R.string.distance)}, ${formatDistance(workout.distanceMeters)}. ")
                    append("${stringResource(R.string.fitness_duration)}, ${formatDuration(workout.elapsedMillis())}.")
                }
                OliveRow(
                    title = workoutTypeLabel(workout.type),
                    subtitle = formatWorkoutDate(workout.finishedAt),
                    value = "${formatDistance(workout.distanceMeters)} \u00B7 ${formatDuration(workout.elapsedMillis())}",
                    icon = fitnessWorkoutIcon(workout.type),
                    divider = index < recent.lastIndex,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = workoutDescription },
                )
            }
        }
    }
}

/**
 * Draws one large live workout value and its label.
 *
 * @param label Caption shown beneath the live value.
 * @param style Type size of the value.
 */
@Composable
private fun WorkoutMetric(value: String, label: String, style: TextStyle, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.clearAndSetSemantics {
            contentDescription = "$label, $value"
        },
    ) {
        Text(value, color = Ink, style = style.tabularDigits, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(label, color = Muted, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

/**
 * Formats the workout type label shown by the fitness cover.
 *
 * @return The localized name of the workout type.
 */
@Composable
private fun workoutTypeLabel(type: OutdoorWorkoutType) = stringResource(
    // Gives each workout type its translated label.
    when (type) {
        OutdoorWorkoutType.WALK -> R.string.fitness_walking
        OutdoorWorkoutType.RUN -> R.string.fitness_running
        OutdoorWorkoutType.CYCLE -> R.string.fitness_cycling
        OutdoorWorkoutType.HIKE -> R.string.fitness_hiking
    }
)

/**
 * Formats workout metres as kilometres.
 */
private fun formatDistance(distanceMeters: Double) =
    String.format(Locale.ROOT, "%.2f km", distanceMeters / 1_000.0)

/**
 * Formats workout time as hours, minutes, and seconds.
 *
 * @param elapsedMillis Elapsed time to format, in milliseconds.
 */
private fun formatDuration(elapsedMillis: Long): String {
    val totalSeconds = elapsedMillis / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}

/**
 * Formats average workout pace in minutes per kilometre.
 */
private fun formatPace(pace: Double?) = pace?.let {
    val minutes = it.toInt()
    val seconds = ((it - minutes) * 60.0).toInt().coerceIn(0, 59)
    String.format(Locale.ROOT, "%d:%02d /km", minutes, seconds)
} ?: "--"

/**
 * Formats the completed workout date for recent history.
 *
 * @param timestamp Completion time of the workout, in epoch milliseconds.
 */
private fun formatWorkoutDate(timestamp: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp))

private const val FITNESS_WORKOUT_MAP_UID = "private-fitness-workout"
