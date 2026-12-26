// Day helpers shared by the fitness home and history pages: which day a value belongs to, and how days are written.
package com.olive.app.ui.covers.fitness

import android.text.format.DateFormat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.olive.app.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The local date a workout started on, or null when no start time was recorded. */
internal fun OutdoorWorkoutSnapshot.startDate(): LocalDate? =
    startedAt.takeIf { it > 0L }?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }

/** Workouts that started on [date], earliest first. */
internal fun List<OutdoorWorkoutSnapshot>.startedOn(date: LocalDate): List<OutdoorWorkoutSnapshot> =
    filter { it.startDate() == date }.sortedBy { it.startedAt }

/** The name of a meal, as the phone's language writes it. */
@Composable
internal fun mealLabel(meal: MealType): String = stringResource(
    when (meal) {
        MealType.BREAKFAST -> R.string.fitness_diary_breakfast
        MealType.LUNCH -> R.string.fitness_diary_lunch
        MealType.DINNER -> R.string.fitness_diary_dinner
        MealType.SNACK -> R.string.fitness_diary_snacks
    },
)

/** Writes a date with the given Android skeleton, such as "MMMd", in the phone's language. Remembered per language. */
@Composable
internal fun rememberFitDate(skeleton: String): (LocalDate) -> String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale, skeleton) {
        val formatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
        val write: (LocalDate) -> String = { date -> date.format(formatter) }
        write
    }
}

/** A day written in full with its year, for spoken text. */
@Composable
internal fun rememberFitFullDate(): (LocalDate) -> String = rememberFitDate("yMMMMEEEEd")

/** Writes a distance in kilometres with two decimals. */
internal fun kilometresText(kilometres: Float): String = String.format(Locale.ROOT, "%.2f", kilometres)

/** Writes litres with at most two decimals and no trailing zeros, such as 1.25 or 2. */
internal fun litresText(ml: Int): String =
    String.format(Locale.ROOT, "%.2f", ml / 1000f).trimEnd('0').trimEnd('.') + " L"
