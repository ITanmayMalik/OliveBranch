// The fitness cover's activity page: start a workout, this week's steps, recent workouts and today's totals.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.oliveScrollbar
import kotlin.math.roundToInt

/** Position of the workout card in the activity list. The card is the first item. */
internal const val ACTIVITY_WORKOUT_ITEM = 0

/**
 * Draws the fitness activity page for the fitness cover. While a workout runs, the page shows only the workout.
 *
 * @param snapshot Latest fitness snapshot shown on the page.
 * @param history Saved daily totals, used for the weekly steps.
 * @param enabled Whether the workout card accepts input.
 * @param listState Scroll state controlling the activity [LazyColumn].
 * @param workoutStore Optional local workout store override.
 * @param onOpenHistory Opens the 14 day history page.
 * @param initialWorkoutState Optional initial workout snapshot and recent history tuple.
 */
@Composable
internal fun FitnessActivityPage(
    snapshot: FitnessSnapshot,
    history: List<FitnessHistoryDay>,
    accountId: String,
    enabled: Boolean,
    listState: LazyListState,
    workoutStore: FitnessWorkoutStore?,
    initialWorkoutState: Pair<OutdoorWorkoutSnapshot, List<OutdoorWorkoutSnapshot>>?,
    onOpenHistory: () -> Unit,
) {
    val context = LocalContext.current
    val store = workoutStore ?: remember(context, accountId) { FitnessWorkoutStore(context, accountId) }
    val active by rememberWorkoutActive(store, initialWorkoutState?.first?.active)
    LazyColumn(
        Modifier.fillMaxSize().oliveScrollbar(listState).testTag("fitness_activity"),
        state = listState,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(FitSpace.lg),
    ) {
        item {
            FitnessOutdoorWorkoutCard(
                accountId, enabled, workoutStore = store, initialState = initialWorkoutState,
                showRecent = false, heartRate = snapshot.heartRateVitals,
            )
        }
        if (!active) {
            item { FitnessActivityWeekCard(snapshot, history) }
            item { FitnessRecentWorkoutsSection(store, initialWorkoutState, onOpenHistory) }
            item { FitnessTodayRow(snapshot) }
        }
    }
}

/**
 * Whether a workout is running, kept up to date with the saved workout.
 *
 * @param initial Starting value, from the preloaded workout state when there is one.
 */
@Composable
private fun rememberWorkoutActive(store: FitnessWorkoutStore, initial: Boolean?): State<Boolean> {
    val active = remember(store) { mutableStateOf(initial ?: store.snapshot().active) }
    DisposableEffect(store) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            active.value = store.snapshot().active
        }
        store.preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { store.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return active
}

/**
 * Today's distance and active calories, as one quiet white row at the end of the page.
 *
 * @param snapshot Today's live snapshot.
 */
@Composable
private fun FitnessTodayRow(snapshot: FitnessSnapshot) {
    val steps = snapshot.stepsToday
    val distance = formatWorkoutDistance(FitnessMath.distanceKm(steps, snapshot.profile.heightCm).toDouble() * 1_000.0)
    val kcal = FitnessMath.walkingCalories(steps, snapshot.profile).roundToInt()
    val kcalText = "$kcal ${stringResource(R.string.fitness_kilocalories_unit)}"
    FitCard(Modifier.fillMaxWidth(), padding = FitSpace.md) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.today), color = FitColors.ink,
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "${stringResource(R.string.distance)} $distance", color = FitColors.subtle,
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.width(FitSpace.md))
            Text(
                "${stringResource(R.string.active_calories)} $kcalText", color = FitColors.subtle,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
