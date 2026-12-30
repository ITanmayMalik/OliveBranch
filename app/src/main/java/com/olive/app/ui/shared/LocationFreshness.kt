// Keeps the live and last known labels true while a map stays open without new data.
package com.olive.app.ui.shared

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.olive.app.R
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.location.withFreshness
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

internal const val FRESHNESS_CHECK_MILLIS = 5_000L

/** The current time, read again every few seconds and whenever [key] changes. */
@Composable
internal fun rememberFreshnessClock(key: Any?, clock: () -> Long = System::currentTimeMillis): Long {
    var now by remember(key) { mutableLongStateOf(clock()) }
    LaunchedEffect(key) {
        while (true) {
            delay(FRESHNESS_CHECK_MILLIS.milliseconds)
            now = clock()
        }
    }
    return now
}

/** The points as they may be shown at [now]. */
@Composable
internal fun rememberFreshPoints(points: List<MapLocationPoint>, now: Long): List<MapLocationPoint> {
    val last = remember { arrayOf(points) }
    val fresh = points.withFreshness(now)
    // Handing the map an equal list again would make it redraw every few seconds.
    if (fresh != last[0]) last[0] = fresh
    return last[0]
}

/** A date and time in the language of the app. */
internal fun localizedDateTime(context: Context, millis: Long): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(context.resources.configuration.locales[0])
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(millis))

/** "Last known location", then its age and its time. An age is left out when the time lies in the future. */
internal fun lastKnownText(context: Context, updatedAt: Long, now: Long): String {
    val label = context.getString(R.string.location_last_known)
    if (updatedAt <= 0) return label
    val time = localizedDateTime(context, updatedAt)
    val age = positionAge(context, now - updatedAt) ?: return context.getString(R.string.emergency_position_time, label, time)
    return context.getString(R.string.emergency_position_age_time, label, age, time)
}

private fun positionAge(context: Context, millis: Long): String? {
    val minutes = (millis / 60_000).toInt()
    return when {
        millis < 0 -> null
        minutes < 1 -> context.getString(R.string.emergency_position_age_now)
        minutes < 60 -> context.resources.getQuantityString(R.plurals.emergency_position_age_minutes, minutes, minutes)
        minutes < 24 * 60 -> (minutes / 60).let { context.resources.getQuantityString(R.plurals.emergency_position_age_hours, it, it) }
        else -> (minutes / (24 * 60)).let { context.resources.getQuantityString(R.plurals.emergency_position_age_days, it, it) }
    }
}
