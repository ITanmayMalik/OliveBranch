// Starts and controls private GPS-tracked outdoor workouts.
package com.olive.app.ui.covers.fitness

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.requestFocusSafely
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

/**
 * Shows the workout tiles and the start button, or the live map, stats and controls while a workout runs.
 * Recent workouts sit under it unless [showRecent] is false, for a page that draws them itself.
 *
 * @param enabled Whether the workout controls accept input.
 * @param workoutStore Optional local [FitnessWorkoutStore] instance for workout persistence.
 * @param initialState Optional preloaded active workout and recent history pair.
 * @param showRecent Whether the recent workouts list is drawn under the card.
 * @param heartRate Latest heart rate data. The arc only shows a reading from the last two minutes.
 */
@Composable
internal fun FitnessOutdoorWorkoutCard(
    accountId: String,
    enabled: Boolean,
    workoutStore: FitnessWorkoutStore? = null,
    initialState: Pair<OutdoorWorkoutSnapshot, List<OutdoorWorkoutSnapshot>>? = null,
    showRecent: Boolean = true,
    heartRate: HeartRateVitals? = null,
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
    val headingFocus = remember { FocusRequester() }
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
    // Keep focus in the card when starting or finishing changes its controls.
    LaunchedEffect(workout.active) {
        if (workout.active != previousActive) {
            previousActive = workout.active
            withFrameNanos { }
            headingFocus.requestFocusSafely()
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

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FitSpace.md)) {
        if (workout.active) {
            ActiveWorkoutContent(
                workout = workout,
                currentTime = currentTime,
                enabled = enabled,
                heartRate = heartRate,
                headingFocus = headingFocus,
                onPause = { FitnessWorkoutController.pause(context, accountId) },
                onResume = { FitnessWorkoutController.resume(context, accountId) },
                onFinish = { FitnessWorkoutController.finish(context, accountId) },
            )
        } else {
            Text(
                stringResource(R.string.fitmove_start_title),
                color = FitColors.ink,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.focusRequester(headingFocus).focusable().semantics { heading() },
            )
            WorkoutTypeSelector(selectedType) { selectedType = it }
            FitButton(
                onClick = { startWorkout(selectedType) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                tone = FitTone.Leaf,
            ) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(28.dp))
                Spacer(Modifier.size(FitSpace.sm))
                Text(stringResource(R.string.fitness_start_outdoor_workout), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (permissionDenied) {
                Row(
                    Modifier.fillMaxWidth().clip(FitShape.tile).background(FitTone.Ember.soft)
                        .padding(FitSpace.md)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FitSpace.sm),
                ) {
                    Icon(Icons.Outlined.LocationOff, null, Modifier.size(24.dp), tint = FitTone.Ember.solid)
                    Text(
                        stringResource(R.string.fitness_precise_location_required),
                        color = FitColors.ink,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (showRecent && recentWorkouts.isNotEmpty()) {
                FitnessRecentWorkouts(recentWorkouts)
            }
        }
    }
}

/**
 * The live workout: the map in a rounded card, the stats card, and the pause and finish pills.
 * The map opens full screen, where the same stats card and pills sit under it.
 *
 * @param enabled Whether the live workout controls accept input.
 * @param heartRate Heart rate data used for the current reading.
 * @param headingFocus Focus target moved here when a workout starts or ends.
 * @param onPause Called when pause is triggered.
 * @param onResume Called when resume is triggered.
 * @param onFinish Called when finish is triggered.
 */
@Composable
private fun ActiveWorkoutContent(
    workout: OutdoorWorkoutSnapshot,
    currentTime: Long,
    enabled: Boolean,
    heartRate: HeartRateVitals?,
    headingFocus: FocusRequester,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
) {
    val elapsed = workout.elapsedMillis(currentTime)
    val pace = FitnessWorkoutMath.paceMinutesPerKilometre(workout.distanceMeters, elapsed)
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val typeLabel = workoutTypeLabel(workout.type)
    val mapState = remember(workout.startedAt) { FitnessWorkoutMapState() }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    val bpm = heartRate?.samples?.lastOrNull()
        ?.takeIf { currentTime - it.recordedAt in 0..FITMOVE_HEART_FRESH_MS }?.bpm

    val stats: @Composable (Modifier, Modifier) -> Unit = { modifier, heading ->
        WorkoutStatsCard(
            elapsed = formatWorkoutDuration(elapsed),
            distance = formatWorkoutDistance(workout.distanceMeters),
            pace = formatWorkoutPace(pace),
            paused = workout.paused,
            stacked = stacked,
            heartBpm = bpm,
            modifier = modifier,
            headingModifier = heading,
        )
    }
    val pills: @Composable (Modifier) -> Unit = { modifier ->
        WorkoutPills(
            paused = workout.paused,
            enabled = enabled,
            stacked = stacked,
            onPause = onPause,
            onResume = onResume,
            onFinish = onFinish,
            modifier = modifier,
        )
    }

    FitChip(typeLabel, fitnessWorkoutTone(workout.type), icon = fitnessWorkoutIcon(workout.type))
    val mapModifier = Modifier.fillMaxWidth().height(300.dp).clip(FitShape.card)
    if (fullScreen) {
        // Only one map is live at a time; this keeps the card from jumping behind the full screen view.
        Box(mapModifier.background(FitColors.track))
    } else {
        FitnessWorkoutMapSurface(workout, typeLabel, mapState, mapModifier) { fullScreen = true }
    }
    stats(Modifier.fillMaxWidth(), Modifier.focusRequester(headingFocus).focusable())
    pills(Modifier.fillMaxWidth())

    if (fullScreen) {
        FitnessWorkoutFullScreen(workout, typeLabel, mapState, onExit = { fullScreen = false }) {
            // Large text makes the panel scroll instead of pushing the map off the screen.
            val panel = if (stacked) Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()) else Modifier
            Column(
                Modifier.fillMaxWidth().background(FitColors.page).navigationBarsPadding()
                    .then(panel).padding(FitSpace.lg),
                verticalArrangement = Arrangement.spacedBy(FitSpace.md),
            ) {
                stats(Modifier.fillMaxWidth(), Modifier)
                pills(Modifier.fillMaxWidth())
            }
        }
    }
}
