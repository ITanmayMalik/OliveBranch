// The chosen day's details, shown inside its row on the history page: steps, distance, energy, water, food, heart and workouts.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * The details of one day, opened in its row. [loaded] is the last day read from storage; it stays on screen, faded,
 * until the chosen [date] is ready.
 *
 * @param date The chosen day.
 * @param loaded The day read from storage, with the date it was read for.
 * @param workouts Outdoor workouts, used for the workouts that started on [date].
 */
@Composable
internal fun FitHistoryDayDetails(date: LocalDate, loaded: Pair<LocalDate, FitnessSnapshot>?, workouts: List<OutdoorWorkoutSnapshot>) {
    val format = rememberFitFormat()
    val details = loaded?.second
    val fresh = loaded?.first == date
    val stepsUnit = stringResource(R.string.fitness_steps_unit)
    val kmUnit = stringResource(R.string.fitness_kilometres_unit)
    val kcalUnit = stringResource(R.string.fitness_kilocalories_unit)
    val gramsUnit = stringResource(R.string.fitness_grams_unit)
    Column(
        Modifier.fillMaxWidth().padding(top = FitSpace.sm, bottom = FitSpace.md),
        verticalArrangement = Arrangement.spacedBy(FitSpace.md),
    ) {
        if (details == null) {
            Text(stringResource(R.string.fitday_loading_day), style = MaterialTheme.typography.bodyMedium, color = FitColors.subtle)
            return@Column
        }
        val profile = details.profile
        val steps = details.stepsToday
        val kilometres = FitnessMath.distanceKm(steps, profile.heightCm)
        val burned = FitnessMath.walkingCalories(steps, profile)
        val totals = details.nutrition
        val meals = MealType.values().map { meal -> meal to details.foodsToday.filter { it.meal == meal } }
            .filter { it.second.isNotEmpty() }
        val vitals = details.heartRateVitals?.takeIf { it.date == date }
        val dayWorkouts = workouts.startedOn(date)
        val nothing = steps == 0 && details.waterTodayMl == 0 && details.foodsToday.isEmpty() && vitals == null && dayWorkouts.isEmpty()
        if (!fresh) Text(stringResource(R.string.fitday_loading_day), style = MaterialTheme.typography.bodySmall, color = FitColors.subtle)
        if (nothing) Text(stringResource(R.string.fitday_day_empty), style = MaterialTheme.typography.bodyMedium, color = FitColors.subtle)

        DayRow(Icons.AutoMirrored.Outlined.DirectionsWalk, FitTone.Ember, stringResource(R.string.fitness_steps), "${format(steps)} $stepsUnit")
        DayRow(Icons.Outlined.Route, FitTone.Leaf, stringResource(R.string.distance), "${kilometresText(kilometres)} $kmUnit")
        DayRow(Icons.Outlined.LocalFireDepartment, FitTone.Ember, stringResource(R.string.active_calories), "${burned.roundToInt()} $kcalUnit")
        DayRow(Icons.Outlined.LocalDrink, FitTone.Water, stringResource(R.string.nutrition_water), stringResource(R.string.fitness_diary_volume, details.waterTodayMl))
        DayRow(Icons.Outlined.Restaurant, FitTone.Leaf, stringResource(R.string.calories), "${totals.calories.roundToInt()} $kcalUnit")
        val protein = stringResource(R.string.protein)
        val carbs = stringResource(R.string.fitness_carbs)
        val fat = stringResource(R.string.fat)
        DayRow(
            Icons.Outlined.Restaurant, FitTone.Slate, stringResource(R.string.fitness_macros),
            "$protein ${totals.proteinGrams.roundToInt()} $gramsUnit · " +
                "$carbs ${totals.carbohydrateGrams.roundToInt()} $gramsUnit · " +
                "$fat ${totals.fatGrams.roundToInt()} $gramsUnit",
        )
        if (meals.isNotEmpty()) {
            Text(stringResource(R.string.meals), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold)
            meals.forEach { (meal, items) ->
                val kcal = items.sumOf { (it.food.calories * it.servings).toDouble() }.toFloat().roundToInt()
                DayRow(Icons.Outlined.Restaurant, FitTone.Leaf, mealLabel(meal), stringResource(R.string.fitness_diary_energy, kcal.toString()))
            }
        }
        DayRow(
            Icons.Outlined.FavoriteBorder, FitTone.Ember, stringResource(R.string.fb_fitness_heart_rate),
            vitals?.let { stringResource(R.string.fitday_heart_range, it.averageBpm, it.peakBpm) }
                ?: stringResource(R.string.fitness_fitpages_no_history),
        )
        DayRow(
            Icons.AutoMirrored.Outlined.DirectionsRun, FitTone.Slate, stringResource(R.string.fitday_tab_workouts),
            if (dayWorkouts.isEmpty()) stringResource(R.string.fitday_no_workouts) else dayWorkouts.size.toString(),
        )
        dayWorkouts.forEach { workout ->
            val km = (workout.distanceMeters / 1000.0).toFloat().displayAmount()
            Text(
                "${workoutTypeLabel(workout.type)} · $km $kmUnit",
                Modifier.padding(start = 52.dp),
                style = MaterialTheme.typography.bodySmall, color = FitColors.subtle,
            )
        }
    }
}

/** One labelled value: a pale icon square, the name and the value on the right. */
@Composable
private fun DayRow(icon: ImageVector, tone: FitTone, label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FitSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FitIconBadge(icon, tone, size = 40.dp)
        // A long value goes under its label, so neither is squeezed.
        if (value.length > 18) Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = FitColors.ink)
            Text(
                value, style = MaterialTheme.typography.bodyMedium.tabularDigits, fontWeight = FontWeight.Bold, color = FitColors.subtle,
            )
        } else {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = FitColors.ink)
            Text(
                value, style = MaterialTheme.typography.bodyLarge.tabularDigits, fontWeight = FontWeight.ExtraBold,
                color = FitColors.ink, textAlign = TextAlign.End,
            )
        }
    }
}
