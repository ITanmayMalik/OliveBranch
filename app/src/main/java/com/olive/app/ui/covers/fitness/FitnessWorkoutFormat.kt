// Labels, icons, accent colours and number formats for outdoor workouts.
package com.olive.app.ui.covers.fitness

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.olive.app.R
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Solid accent for each workout type, shared by its start tile and its row icon. */
internal fun fitnessWorkoutTone(type: OutdoorWorkoutType): FitTone = when (type) {
    OutdoorWorkoutType.WALK -> FitTone.Water
    OutdoorWorkoutType.RUN -> FitTone.Ember
    OutdoorWorkoutType.CYCLE -> FitTone.Leaf
    OutdoorWorkoutType.HIKE -> FitTone.Slate
}

/** Picks the icon that stands for a workout type. */
internal fun fitnessWorkoutIcon(type: OutdoorWorkoutType): ImageVector = when (type) {
    OutdoorWorkoutType.WALK -> Icons.AutoMirrored.Outlined.DirectionsWalk
    OutdoorWorkoutType.RUN -> Icons.AutoMirrored.Outlined.DirectionsRun
    OutdoorWorkoutType.CYCLE -> Icons.AutoMirrored.Outlined.DirectionsBike
    OutdoorWorkoutType.HIKE -> Icons.Outlined.Hiking
}

/** The localized name of the workout type. */
@Composable
internal fun workoutTypeLabel(type: OutdoorWorkoutType) = stringResource(
    // Gives each workout type its translated label.
    when (type) {
        OutdoorWorkoutType.WALK -> R.string.fitness_walking
        OutdoorWorkoutType.RUN -> R.string.fitness_running
        OutdoorWorkoutType.CYCLE -> R.string.fitness_cycling
        OutdoorWorkoutType.HIKE -> R.string.fitness_hiking
    }
)

/** Formats workout metres as kilometres. */
internal fun formatWorkoutDistance(distanceMeters: Double) =
    String.format(Locale.ROOT, "%.2f km", distanceMeters / 1_000.0)

/**
 * Formats workout time as hours, minutes, and seconds.
 *
 * @param elapsedMillis Elapsed time to format, in milliseconds.
 */
internal fun formatWorkoutDuration(elapsedMillis: Long): String {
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

/** Formats average workout pace in minutes per kilometre. */
internal fun formatWorkoutPace(pace: Double?) = pace?.let {
    val minutes = it.toInt()
    val seconds = ((it - minutes) * 60.0).toInt().coerceIn(0, 59)
    String.format(Locale.ROOT, "%d:%02d /km", minutes, seconds)
} ?: "--"

/**
 * Formats the completed workout date for recent history.
 *
 * @param timestamp Completion time of the workout, in epoch milliseconds.
 */
internal fun formatWorkoutDate(timestamp: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp))

