// Fitness home cards in the plain Rings look: the date, today's rings with legend, four tiles, the workout card and links.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

private fun fraction(value: Float, goal: Int) = (value / goal.coerceAtLeast(1)).coerceIn(0f, 1f)

/**
 * Counts goal days in a row. Today counts once its goal is reached, and does not break the run before that.
 *
 * @param history Saved days. The count can never be longer than this.
 */
internal fun fitnessStreak(stepsToday: Int, goal: Int, history: List<FitnessHistoryDay>, today: LocalDate = LocalDate.now()): Int {
    val target = goal.coerceAtLeast(1)
    val saved = history.associate { it.date to it.steps }
    val before = generateSequence(today.minusDays(1)) { it.minusDays(1) }
        .takeWhile { date -> (saved[date] ?: 0) >= target }
        .count()
    return if (stepsToday >= target) before + 1 else before
}

/** Today's date as a line under the tabs. */
@Composable
internal fun FitnessDateHeading() {
    val format = rememberFitDate("EEEEMMMMd")
    Text(
        format(LocalDate.now()), color = FitColors.subtle,
        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
    )
}

/**
 * Today's rings: steps, food and water as three thick concentric rings. The steps number sits in the middle,
 * and a legend beside the rings gives each value and goal.
 *
 * @param snapshot Today's totals and goals.
 */
@Composable
internal fun FitnessRingsHero(snapshot: FitnessSnapshot) {
    val profile = snapshot.profile
    val calories = snapshot.nutrition.calories
    val stepsLabel = stringResource(R.string.steps_today)
    val caloriesLabel = stringResource(R.string.calories)
    val waterLabel = stringResource(R.string.nutrition_water)
    val water = litresText(snapshot.waterTodayMl)
    val waterGoal = litresText(profile.waterGoalMl)
    val format = rememberFitFormat()
    val stepsUnit = stringResource(R.string.fitness_steps_unit)
    val kcalUnit = stringResource(R.string.fitness_kilocalories_unit)
    val ofSteps = stringResource(R.string.fitday_of, format(profile.stepGoal))
    val description = "${stringResource(R.string.today_summary)}. " +
        "$stepsLabel, ${snapshot.stepsToday}. ${stringResource(R.string.daily_step_goal)}, ${profile.stepGoal}. " +
        "${calories.displayAmount()} $caloriesLabel. $waterLabel, $water."
    val progress = listOf(
        fraction(snapshot.stepsToday.toFloat(), profile.stepGoal),
        fraction(calories, profile.calorieGoal),
        fraction(snapshot.waterTodayMl.toFloat(), profile.waterGoalMl),
    )
    val colours = listOf(FitTone.Ember.vivid, FitTone.Leaf.vivid, FitTone.Water.vivid)
    val tracks = listOf(FitTone.Ember.ringTrack, FitTone.Leaf.ringTrack, FitTone.Water.ringTrack)

    val rings: @Composable (Modifier) -> Unit = { modifier ->
        FitRings(progress, colours, modifier.size(176.dp), stroke = 13.dp, gap = 4.dp, tracks = tracks) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FitNumber(snapshot.stepsToday, style = MaterialTheme.typography.titleLarge, color = FitColors.ink)
                Text(ofSteps, color = FitColors.subtle, style = MaterialTheme.typography.labelSmall.tabularDigits)
            }
        }
    }
    val legend: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(FitSpace.md)) {
            LegendItem(
                colours[0], stepsLabel,
                "${(progress[0] * 100).roundToInt()}%",
                "${format(snapshot.stepsToday)} $stepsUnit",
            )
            LegendItem(
                colours[1], caloriesLabel,
                format(calories.roundToInt()),
                stringResource(R.string.fitday_of, "${format(profile.calorieGoal)} $kcalUnit"),
            )
            LegendItem(
                colours[2], waterLabel,
                water,
                stringResource(R.string.fitday_of, waterGoal),
            )
        }
    }
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    FitHero(Modifier.clearAndSetSemantics { contentDescription = description }) {
        if (large) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FitSpace.lg)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { rings(Modifier) }
                legend(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.lg), verticalAlignment = Alignment.CenterVertically) {
                rings(Modifier)
                legend(Modifier.weight(1f))
            }
        }
    }
}

/** One legend entry: a colour dot, the name, the big value and a line of detail. */
@Composable
private fun LegendItem(colour: Color, label: String, value: String, detail: String) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            Box(Modifier.size(10.dp).background(colour, CircleShape))
            Text(label, color = FitColors.subtle, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        Text(
            value, color = FitColors.ink, style = MaterialTheme.typography.titleLarge.tabularDigits,
            fontWeight = FontWeight.ExtraBold, maxLines = 1,
        )
        Text(detail, color = FitColors.subtle, style = MaterialTheme.typography.bodySmall.tabularDigits)
    }
}

/** Distance, active energy, food left and water left: four white tiles in a 2 by 2 grid, each with a bar along its bottom. */
@Composable
internal fun FitnessStatTiles(snapshot: FitnessSnapshot, onActivity: () -> Unit, onNutrition: () -> Unit) {
    val profile = snapshot.profile
    val steps = snapshot.stepsToday
    val format = rememberFitFormat()
    val stepShare = fraction(steps.toFloat(), profile.stepGoal)
    val kilometres = FitnessMath.distanceKm(steps, profile.heightCm)
    val burned = FitnessMath.walkingCalories(steps, profile)
    val foodLeft = (profile.calorieGoal - snapshot.nutrition.calories.roundToInt()).coerceAtLeast(0)
    val waterLeft = (profile.waterGoalMl - snapshot.waterTodayMl).coerceAtLeast(0)
    val kmUnit = stringResource(R.string.fitness_kilometres_unit)
    val kcalUnit = stringResource(R.string.fitness_kilocalories_unit)
    val tiles: List<@Composable (Modifier) -> Unit> = listOf(
        { m -> StatTile(m, Icons.Outlined.Route, FitTone.Ember,
            "${String.format(Locale.ROOT, "%.1f", kilometres)} $kmUnit",
            stringResource(R.string.distance), stepShare, onActivity) },
        { m -> StatTile(m, Icons.Outlined.LocalFireDepartment, FitTone.Ember,
            "${burned.roundToInt()} $kcalUnit",
            stringResource(R.string.active_calories), stepShare, onActivity) },
        { m -> StatTile(m, Icons.Outlined.Restaurant, FitTone.Leaf,
            "${format(foodLeft)} $kcalUnit",
            stringResource(R.string.fitday_food_left), fraction(foodLeft.toFloat(), profile.calorieGoal), onNutrition) },
        { m -> StatTile(m, Icons.Outlined.LocalDrink, FitTone.Water,
            stringResource(R.string.fitness_diary_volume, waterLeft),
            stringResource(R.string.fitday_water_left), fraction(waterLeft.toFloat(), profile.waterGoalMl), onNutrition) },
    )
    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
        Column(verticalArrangement = Arrangement.spacedBy(FitSpace.md)) { tiles.forEach { it(Modifier.fillMaxWidth()) } }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(FitSpace.md)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(FitSpace.md)) {
                tiles[0](Modifier.weight(1f).fillMaxHeight())
                tiles[1](Modifier.weight(1f).fillMaxHeight())
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(FitSpace.md)) {
                tiles[2](Modifier.weight(1f).fillMaxHeight())
                tiles[3](Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

/**
 * One white tile: a pale icon square, the big value, its label and a thin bar along the bottom edge.
 *
 * @param progress Share of the goal, from 0 to 1, drawn as the bar.
 */
@Composable
private fun StatTile(
    modifier: Modifier,
    icon: ImageVector,
    tone: FitTone,
    value: String,
    label: String,
    progress: Float,
    onClick: () -> Unit,
) {
    FitCard(modifier, onClick, padding = 0.dp, spacing = 0.dp) {
        Column(Modifier.fillMaxWidth().padding(FitSpace.lg), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
            FitIconBadge(icon, tone, size = 44.dp)
            Spacer(Modifier.height(FitSpace.xs))
            Text(
                value, style = MaterialTheme.typography.headlineSmall.tabularDigits,
                fontWeight = FontWeight.ExtraBold, color = FitColors.ink, maxLines = 1,
            )
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = FitColors.subtle)
        }
        FitProgressBar(progress, tone = tone, thickness = 6.dp)
    }
}

/**
 * The workout card. While a workout runs it shows that workout and opens Activity. Otherwise it shows the newest
 * finished workout, or offers to start one when there is none.
 *
 * @param active The workout being recorded now, or null.
 * @param last The newest finished workout, or null.
 * @param onStart Opens the activity page at the workout controls.
 * @param onOpen Opens the activity page.
 */
@Composable
internal fun FitnessWorkoutsCard(active: OutdoorWorkoutSnapshot?, last: OutdoorWorkoutSnapshot?, onStart: () -> Unit, onOpen: () -> Unit) {
    val kmUnit = stringResource(R.string.fitness_kilometres_unit)
    if (active != null) {
        val kilometres = (active.distanceMeters / 1000.0).toFloat().displayAmount()
        FitCard(Modifier.fillMaxWidth().testTag("fitday_workout_in_progress"), onOpen, padding = FitSpace.lg, spacing = FitSpace.md) {
            CaptionText(stringResource(R.string.fitday_workout_in_progress))
            WorkoutLine(active.type, "$kilometres $kmUnit")
        }
        return
    }
    if (last != null) {
        val kilometres = (last.distanceMeters / 1000.0).toFloat().displayAmount()
        val time = android.text.format.DateUtils.formatElapsedTime(last.elapsedMillis() / 1000)
        FitCard(Modifier.fillMaxWidth(), onOpen, padding = FitSpace.lg, spacing = FitSpace.md) {
            CaptionText(stringResource(R.string.fitday_last_workout, lastDateText(last)))
            WorkoutLine(last.type, "$kilometres $kmUnit · $time")
        }
        return
    }
    FitCard(Modifier.fillMaxWidth(), onStart, padding = FitSpace.lg, spacing = FitSpace.md) {
        CaptionText(stringResource(R.string.fb_fitness_start_workout))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.md), verticalAlignment = Alignment.CenterVertically) {
            OutdoorWorkoutType.entries.forEach { FitIconBadge(fitnessWorkoutIcon(it), fitnessWorkoutTone(it), size = 48.dp, filled = true) }
            Spacer(Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = FitColors.subtle)
        }
    }
}

/** The short date of a workout, such as Fri, Dec 25, or an empty string when it has no start time. */
@Composable
private fun lastDateText(workout: OutdoorWorkoutSnapshot): String {
    val format = rememberFitDate("EEEMMMd")
    return workout.startDate()?.let(format) ?: ""
}

/** Small caption above a card's main row. */
@Composable
private fun CaptionText(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = FitColors.subtle)
}

/** A solid icon square, the workout name, its detail and a chevron. */
@Composable
private fun WorkoutLine(type: OutdoorWorkoutType, detail: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.md), verticalAlignment = Alignment.CenterVertically) {
        FitIconBadge(fitnessWorkoutIcon(type), fitnessWorkoutTone(type), size = 48.dp, filled = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
            Text(workoutTypeLabel(type), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = FitColors.ink)
            Text(detail, style = MaterialTheme.typography.bodyMedium.tabularDigits, color = FitColors.subtle)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = FitColors.subtle)
    }
}

/** One tappable row: a pale icon square, a title, one line of detail and a chevron. */
@Composable
internal fun FitLinkCard(icon: ImageVector, tone: FitTone, title: String, detail: String, onClick: () -> Unit) {
    FitCard(Modifier.fillMaxWidth(), onClick) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FitSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FitIconBadge(icon, tone, size = 48.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = FitColors.subtle)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = FitColors.subtle)
        }
    }
}
