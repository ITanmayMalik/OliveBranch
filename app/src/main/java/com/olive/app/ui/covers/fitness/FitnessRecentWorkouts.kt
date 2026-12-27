// Recent outdoor workouts: one white card of rows, each with a solid icon square, name, date and distance, and minutes.
package com.olive.app.ui.covers.fitness

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R

/**
 * Keeps the recent workouts list in step with the saved workouts.
 *
 * @param initialState Optional preloaded active workout and recent history pair.
 * @param onOpenHistory Opens the 14 day history page from the History link.
 */
@Composable
internal fun FitnessRecentWorkoutsSection(
    store: FitnessWorkoutStore,
    initialState: Pair<OutdoorWorkoutSnapshot, List<OutdoorWorkoutSnapshot>>? = null,
    onOpenHistory: () -> Unit,
) {
    var recent by remember(store) { mutableStateOf(initialState?.second ?: store.history()) }
    DisposableEffect(store) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> recent = store.history() }
        store.preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { store.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    if (recent.isNotEmpty()) FitnessRecentWorkouts(recent, onOpenHistory)
}

/**
 * Up to five recent outdoor workouts in one white card, with rows separated by hairlines.
 *
 * @param workouts Saved workouts, newest first.
 * @param onOpenHistory Opens the history page from the History link. Null hides the link.
 */
@Composable
internal fun FitnessRecentWorkouts(workouts: List<OutdoorWorkoutSnapshot>, onOpenHistory: (() -> Unit)? = null) {
    val recent = workouts.take(5)
    Column(verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
        FitSectionHeader(
            stringResource(R.string.fitness_recent_outdoor_workouts),
            action = if (onOpenHistory != null) stringResource(R.string.fitmove_history_link) else null,
            onAction = onOpenHistory,
        )
        FitCard(Modifier.fillMaxWidth(), padding = FitSpace.xs, spacing = 0.dp) {
            recent.forEachIndexed { index, workout ->
                FitnessRecentWorkoutRow(workout)
                if (index < recent.lastIndex) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(FitColors.hairline))
                }
            }
        }
    }
}

/**
 * One saved workout: solid icon square, name, date and distance, and minutes at the end.
 *
 * @param workout The finished workout to describe.
 */
@Composable
private fun FitnessRecentWorkoutRow(workout: OutdoorWorkoutSnapshot) {
    val tone = fitnessWorkoutTone(workout.type)
    val type = workoutTypeLabel(workout.type)
    val elapsed = workout.elapsedMillis()
    val minutes = (elapsed / 60_000L).coerceAtLeast(0L).toInt()
    val distance = formatWorkoutDistance(workout.distanceMeters)
    val date = formatWorkoutDate(workout.finishedAt)
    val pace = formatWorkoutPace(FitnessWorkoutMath.paceMinutesPerKilometre(workout.distanceMeters, elapsed))
    val description = buildString {
        append("$type. $date. ")
        append("${stringResource(R.string.distance)}, $distance. ")
        append("${stringResource(R.string.fitness_duration)}, ${formatWorkoutDuration(elapsed)}. ")
        append("${stringResource(R.string.fitness_pace)}, $pace.")
    }
    val minutesText = stringResource(R.string.fitmove_minutes, minutes)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = FitSpace.md, vertical = FitSpace.sm)
            .clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FitSpace.md),
    ) {
        FitIconBadge(fitnessWorkoutIcon(workout.type), tone, size = 40.dp, filled = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
            Text(type, color = FitColors.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold)
            Text("$date \u00B7 $distance", color = FitColors.subtle, style = MaterialTheme.typography.bodySmall, maxLines = 2)
        }
        Text(
            minutesText, color = FitColors.ink, style = MaterialTheme.typography.titleSmall.tabularDigits,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}
