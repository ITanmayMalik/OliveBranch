// Fitness cover home dashboard: activity rings, quick stats, weekly steps, macros and workouts.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveCard as Card
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DateTextStyle
import kotlin.math.roundToInt

// The hero is always dark, in both themes, so these accents keep their contrast.
private val HeroTop = Color(0xFF0D2118)
private val HeroBottom = Color(0xFF15573A)
private val HeroSubtle = Color(0xFFD5E5DA)
private val RingSteps = Color(0xFFB7F56B)
private val RingCalories = Color(0xFFFF9B73)
private val RingWater = Color(0xFF7FD0FF)

private fun fraction(value: Float, goal: Int) = (value / goal.coerceAtLeast(1)).coerceIn(0f, 1f)

/** Today's date as the page heading. */
@Composable
internal fun FitnessDateHeading() {
    val locale = LocalConfiguration.current.locales[0]
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
    Column {
        Text(
            stringResource(R.string.today),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Ink,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            LocalDate.now().format(DateTimeFormatter.ofPattern(pattern, locale)),
            style = MaterialTheme.typography.bodyMedium,
            color = FitnessSubtle,
        )
    }
}

/**
 * Three activity rings for steps, calories and water with their values beside them.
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
    val water = stringResource(R.string.fitness_diary_volume, snapshot.waterTodayMl)
    val waterGoal = stringResource(R.string.fitness_diary_volume, profile.waterGoalMl)
    val description = "${stringResource(R.string.today_summary)}. " +
        "$stepsLabel, ${snapshot.stepsToday}. ${stringResource(R.string.daily_step_goal)}, ${profile.stepGoal}. " +
        "${calories.displayAmount()} $caloriesLabel. $waterLabel, $water."
    val progress = listOf(
        fraction(snapshot.stepsToday.toFloat(), profile.stepGoal),
        fraction(calories, profile.calorieGoal),
        fraction(snapshot.waterTodayMl.toFloat(), profile.waterGoalMl),
    )
    val colours = listOf(RingSteps, RingCalories, RingWater)

    val rings: @Composable () -> Unit = {
        Box(Modifier.size(148.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val width = 13.dp.toPx()
                val gap = 4.dp.toPx()
                progress.forEachIndexed { index, value ->
                    val inset = width / 2f + index * (width + gap)
                    val ring = Size(size.width - inset * 2f, size.height - inset * 2f)
                    val corner = Offset(inset, inset)
                    drawArc(colours[index].copy(alpha = .2f), 0f, 360f, false, corner, ring, style = Stroke(width))
                    if (value > 0f) drawArc(colours[index], -90f, 360f * value, false, corner, ring,
                        style = Stroke(width, cap = StrokeCap.Round))
                }
            }
            Text("${(progress[0] * 100).roundToInt()}%", color = Color.White,
                style = MaterialTheme.typography.titleMedium.tabularDigits, fontWeight = FontWeight.Bold)
        }
    }
    val legend: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            RingLegend(RingSteps, stepsLabel, snapshot.stepsToday.toString(), profile.stepGoal.toString())
            RingLegend(RingCalories, caloriesLabel, calories.displayAmount(), profile.calorieGoal.toString())
            RingLegend(RingWater, waterLabel, water, waterGoal)
        }
    }
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(HeroTop, HeroBottom)))
            .clearAndSetSemantics { contentDescription = description }
            .padding(OliveSpace.lg),
    ) {
        if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
            Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                rings()
                legend(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
                verticalAlignment = Alignment.CenterVertically) {
                rings()
                legend(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RingLegend(colour: Color, label: String, value: String, goal: String) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(10.dp).background(colour, CircleShape))
            Text(label, color = HeroSubtle, style = MaterialTheme.typography.labelMedium)
        }
        Text(value, color = Color.White, style = MaterialTheme.typography.titleLarge.tabularDigits,
            fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.fb_fitness_of, value, goal), color = HeroSubtle,
            style = MaterialTheme.typography.labelSmall.tabularDigits)
    }
}

/** A plain or tappable dashboard card with the shared fitness look. */
@Composable
private fun DashboardCard(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = FitnessCardShape,
        colors = CardDefaults.cardColors(containerColor = ElevatedPaper, contentColor = Ink),
        border = FitnessCardBorder,
        elevation = FitnessCardElevation,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            content = content)
    }
}

/** Distance, walking energy and today's average heart rate. */
@Composable
internal fun FitnessStatTiles(snapshot: FitnessSnapshot, onActivity: () -> Unit, onVitals: () -> Unit) {
    val distance = FitnessMath.distanceKm(snapshot.stepsToday, snapshot.profile.heightCm).displayAmount()
    val burned = FitnessMath.walkingCalories(snapshot.stepsToday, snapshot.profile).displayAmount()
    val heart = snapshot.heartRateVitals?.takeIf { it.date == LocalDate.now() }?.averageBpm?.toString() ?: "—"
    val tiles: List<@Composable (Modifier) -> Unit> = listOf(
        { m -> StatTile(m, Icons.Outlined.Route, OliveTileColor.Sky, distance,
            stringResource(R.string.fitness_kilometres_unit), stringResource(R.string.distance), onActivity) },
        { m -> StatTile(m, Icons.Outlined.LocalFireDepartment, OliveTileColor.Honey, burned,
            stringResource(R.string.fitness_kilocalories_unit), stringResource(R.string.active_calories), onActivity) },
        { m -> StatTile(m, Icons.Outlined.FavoriteBorder, OliveTileColor.Rose, heart,
            stringResource(R.string.fitness_bpm), stringResource(R.string.fb_fitness_heart_rate), onVitals) },
    )
    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) { tiles.forEach { it(Modifier.fillMaxWidth()) } }
    } else {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            tiles.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

@Composable
private fun StatTile(
    modifier: Modifier,
    icon: ImageVector,
    tint: Color,
    value: String,
    unit: String,
    label: String,
    onClick: () -> Unit,
) {
    DashboardCard(onClick, modifier) {
        OliveIconBadge(icon, tint, 36.dp)
        Text(value, style = MaterialTheme.typography.titleLarge.tabularDigits, fontWeight = FontWeight.Bold)
        Text(unit, style = MaterialTheme.typography.labelSmall, color = FitnessSubtle)
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/** Steps for the last seven days with the daily goal marked. */
@Composable
internal fun FitnessWeekCard(snapshot: FitnessSnapshot, history: List<FitnessHistoryDay>, onClick: () -> Unit) {
    val today = LocalDate.now()
    val goal = snapshot.profile.stepGoal.coerceAtLeast(1)
    val saved = history.associate { it.date to it.steps }
    val week = (6L downTo 0L).map { ago ->
        val date = today.minusDays(ago)
        date to if (ago == 0L) snapshot.stepsToday else saved[date] ?: 0
    }
    val average = week.sumOf { it.second } / week.size
    val reached = week.count { it.second >= goal }
    val top = maxOf(goal, week.maxOf { it.second }).toFloat()
    val locale = LocalConfiguration.current.locales[0]
    val bar = MaterialTheme.colorScheme.primary
    val track = OliveProgressTrack
    val goalLine = Muted
    DashboardCard(onClick, Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.fb_fitness_week))
        Text(stringResource(R.string.fb_fitness_week_average, average.toString()),
            style = MaterialTheme.typography.bodySmall.tabularDigits, color = FitnessSubtle)
        Box(Modifier.fillMaxWidth().height(96.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val y = size.height * (1f - goal / top)
                drawLine(goalLine, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
            }
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                week.forEach { (date, steps) ->
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                        .background(track.copy(alpha = .45f)), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight((steps / top).coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(8.dp)).background(if (date == today) bar else bar.copy(alpha = .6f)))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            week.forEach { (date, _) ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(date.dayOfWeek.getDisplayName(DateTextStyle.NARROW_STANDALONE, locale),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (date == today) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Text(stringResource(R.string.fb_fitness_goal_days, reached, week.size),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** Protein, carbs and fat against their daily goals, with the calories still available. */
@Composable
internal fun FitnessMacrosCard(snapshot: FitnessSnapshot, onClick: () -> Unit) {
    val totals = snapshot.nutrition
    val profile = snapshot.profile
    val left = profile.calorieGoal - totals.calories.roundToInt()
    DashboardCard(onClick, Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.nutrition))
        Text(
            if (left >= 0) stringResource(R.string.fb_fitness_kcal_left, left)
            else stringResource(R.string.fb_fitness_kcal_over, -left),
            style = MaterialTheme.typography.bodySmall.tabularDigits, color = FitnessSubtle,
        )
        MacroBar(stringResource(R.string.protein), totals.proteinGrams, profile.proteinGoal, ProteinGreen)
        MacroBar(stringResource(R.string.fitness_carbs), totals.carbohydrateGrams, profile.carbohydrateGoal, CarbohydrateGold)
        MacroBar(stringResource(R.string.fat), totals.fatGrams, profile.fatGoal, FatPlum)
    }
}

@Composable
private fun MacroBar(label: String, grams: Float, goal: Int, tint: Color) {
    val colour = oliveReadableTint(tint, ElevatedPaper)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text("${grams.displayAmount()} / $goal g", style = MaterialTheme.typography.labelMedium.tabularDigits,
                color = FitnessSubtle)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(OliveProgressTrack)) {
            Box(Modifier.fillMaxWidth(fraction(grams, goal)).fillMaxHeight().background(colour, CircleShape))
        }
    }
}

/** Shortcut to outdoor workouts, showing the newest finished one. */
@Composable
internal fun FitnessWorkoutsCard(last: OutdoorWorkoutSnapshot?, onClick: () -> Unit) {
    DashboardCard(onClick, Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { CardTitle(stringResource(R.string.fb_fitness_start_workout)) }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            OliveIconBadge(Icons.AutoMirrored.Outlined.DirectionsWalk, OliveTileColor.Leaf, 48.dp)
            OliveIconBadge(Icons.AutoMirrored.Outlined.DirectionsRun, OliveTileColor.Honey, 48.dp)
            OliveIconBadge(Icons.AutoMirrored.Outlined.DirectionsBike, OliveTileColor.Sky, 48.dp)
        }
        if (last != null) {
            val type = stringResource(when (last.type) {
                OutdoorWorkoutType.WALK -> R.string.fitness_walking
                OutdoorWorkoutType.RUN -> R.string.fitness_running
                OutdoorWorkoutType.CYCLE -> R.string.fitness_cycling
                OutdoorWorkoutType.HIKE -> R.string.fitness_hiking
            })
            val kilometres = (last.distanceMeters / 1000.0).toFloat().displayAmount()
            val time = android.text.format.DateUtils.formatElapsedTime(last.elapsedMillis() / 1000)
            Text("$type · $kilometres ${stringResource(R.string.fitness_kilometres_unit)} · $time",
                style = MaterialTheme.typography.bodySmall.tabularDigits, color = FitnessSubtle)
        }
    }
}

@Composable
private fun CardTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        modifier = Modifier.semantics { heading() })
}
