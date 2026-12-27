// The last 14 days in the plain Rings look: measure tabs, a three-ring day for each date, bars with the goal,
// a list of days that opens one in place, and the distance, calories and macros charts below.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.oliveScrollbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.roundToInt

/** One day's numbers for the history, from saved history or from today's live snapshot. */
internal class HistoryFigures(
    val date: LocalDate,
    val steps: Int,
    val calories: Float,
    val water: Int,
    val workouts: Int,
)

/**
 * Builds the 14 days, oldest first. Today comes from the live snapshot; earlier days from saved history.
 */
internal fun historyFigures(
    snapshot: FitnessSnapshot,
    history: List<FitnessHistoryDay>,
    workouts: List<OutdoorWorkoutSnapshot>,
    today: LocalDate,
): List<HistoryFigures> = (13 downTo 0).map { ago ->
    val date = today.minusDays(ago.toLong())
    val count = workouts.startedOn(date).size
    if (ago == 0) {
        HistoryFigures(date, snapshot.stepsToday, snapshot.nutrition.calories, snapshot.waterTodayMl, count)
    } else {
        val saved = history.firstOrNull { it.date == date }
        HistoryFigures(date, saved?.steps ?: 0, saved?.caloriesEaten ?: 0f, saved?.waterMl ?: 0, count)
    }
}

/** The three choices in the tabs, in tab order. */
private const val MEASURE_STEPS = 0
private const val MEASURE_WORKOUTS = 1
private const val MEASURE_FOOD = 2

/**
 * Shows the last 14 days. Tapping a ring, a bar or a row chooses that day; the chosen day's details open in its row.
 *
 * @param daysAgo The chosen day, counted back from today, from 0 to 13.
 * @param onDay Called with the days before today of a tapped day.
 * @param loadDay Reads one saved day, with its food, water and heart rate.
 */
@Composable
internal fun FitnessHistoryPage(
    snapshot: FitnessSnapshot,
    history: List<FitnessHistoryDay>,
    workouts: List<OutdoorWorkoutSnapshot>,
    daysAgo: Int,
    onDay: (Int) -> Unit,
    loadDay: (LocalDate) -> FitnessSnapshot,
) {
    val today = LocalDate.now()
    val selected = daysAgo.coerceIn(0, 13)
    val date = today.minusDays(selected.toLong())
    val figures = remember(snapshot, history, workouts, today) { historyFigures(snapshot, history, workouts, today) }
    var measure by rememberSaveable { mutableIntStateOf(MEASURE_STEPS) }
    val profile = snapshot.profile
    val format = rememberFitFormat()
    val stepsUnit = stringResource(R.string.fitness_steps_unit)
    val kcalUnit = stringResource(R.string.fitness_kilocalories_unit)
    val mlUnit = stringResource(R.string.nutrition_volume_unit)
    val valueText: (Int) -> String = { value ->
        when (measure) {
            MEASURE_STEPS -> "${format(value)} $stepsUnit"
            MEASURE_FOOD -> "${format(value)} $kcalUnit"
            MEASURE_WORKOUTS -> value.toString()
            else -> "${format(value)} $mlUnit"
        }
    }
    val tabs = listOf(
        FitTab(stringResource(R.string.fitness_steps)),
        FitTab(stringResource(R.string.fitday_tab_workouts)),
        FitTab(stringResource(R.string.fitday_tab_food)),
    )
    val goal: Float? = when (measure) {
        MEASURE_STEPS -> profile.stepGoal.toFloat()
        MEASURE_FOOD -> profile.calorieGoal.toFloat()
        else -> null
    }
    val values = figures.map { figure ->
        when (measure) {
            MEASURE_STEPS -> figure.steps.toFloat()
            MEASURE_FOOD -> figure.calories
            else -> figure.workouts.toFloat()
        }
    }
    val tone = when (measure) {
        MEASURE_STEPS -> FitTone.Ember
        MEASURE_FOOD -> FitTone.Leaf
        else -> FitTone.Slate
    }

    // The chosen day's details come from storage on a background thread. The last day read stays until the new one is ready.
    var loaded by remember { mutableStateOf<Pair<LocalDate, FitnessSnapshot>?>(null) }
    LaunchedEffect(date, figures) {
        val day = withContext(Dispatchers.IO) { loadDay(date) }
        loaded = date to day
    }

    val list = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().oliveScrollbar(list).testTag("fitness_history"),
        state = list,
        contentPadding = PaddingValues(FitSpace.lg),
        verticalArrangement = Arrangement.spacedBy(FitSpace.xl),
    ) {
        item {
            FitSlidingTabs(tabs = tabs, selected = measure, enabled = true, onSelect = { measure = it })
        }
        item {
            FitHistoryRingsCard(figures, profile, selected, onDay)
        }
        item {
            FitHistoryBarsCard(
                figures = figures,
                values = values,
                goal = goal,
                tone = tone,
                title = stringResource(R.string.fitday_per_day, tabs[measure].label),
                valueText = valueText,
                selected = selected,
                onDay = onDay,
            )
        }
        item {
            FitHistoryDaysCard(
                figures = figures,
                workouts = workouts,
                selected = selected,
                loaded = loaded,
                onDay = onDay,
            )
        }
        item { FitnessHistoryMoreCharts(history) }
    }
}

/** Fourteen days, each a three-ring figure (steps, food, water), with weekday above and date below. */
@Composable
private fun FitHistoryRingsCard(figures: List<HistoryFigures>, profile: FitnessProfile, selected: Int, onDay: (Int) -> Unit) {
    val fullDate = rememberFitFullDate()
    val monthDay = rememberFitDate("MMMd")
    val weekday = rememberFitDate("EEEEE")
    val format = rememberFitFormat()
    val stepsUnit = stringResource(R.string.fitness_steps_unit)
    val kcalUnit = stringResource(R.string.fitness_kilocalories_unit)
    val selectedText = stringResource(R.string.fitday_selected)
    val range = stringResource(R.string.fitday_date_range, monthDay(figures.first().date), monthDay(figures.last().date))
    FitCard(Modifier.fillMaxWidth(), padding = FitSpace.lg, spacing = FitSpace.md) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.sm), verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            CardTitle(stringResource(R.string.fitday_last_days))
            Text(range, style = MaterialTheme.typography.labelMedium.tabularDigits, color = FitColors.subtle)
        }
        val columns = if (LocalConfiguration.current.screenWidthDp < 420) 4 else 7
        figures.indices.toList().chunked(columns).forEach { dates ->
            Row(Modifier.fillMaxWidth()) {
                for (index in dates) {
                    val figure = figures[index]
                    val ago = 13 - index
                    val isSelected = ago == selected
                    val spoken = buildString {
                        append(fullDate(figure.date)).append(". ")
                        append("${format(figure.steps)} $stepsUnit, ${format(figure.calories.roundToInt())} $kcalUnit, ")
                        append(stringResource(R.string.fitness_diary_volume, figure.water))
                        if (isSelected) append(". ").append(selectedText)
                    }
                    DayRingCell(
                        figure = figure,
                        weekday = weekday(figure.date),
                        number = figure.date.dayOfMonth.toString(),
                        progress = listOf(
                            (figure.steps / profile.stepGoal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
                            (figure.calories / profile.calorieGoal.coerceAtLeast(1)).coerceIn(0f, 1f),
                            (figure.water / profile.waterGoalMl.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
                        ),
                        isSelected = isSelected,
                        spoken = spoken,
                        onClick = { onDay(ago) },
                    )
                }
                repeat(columns - dates.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.lg), verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            LegendDot(FitTone.Ember, stringResource(R.string.fitness_steps))
            LegendDot(FitTone.Leaf, stringResource(R.string.fitday_tab_food))
            LegendDot(FitTone.Water, stringResource(R.string.nutrition_water))
        }
    }
}

/** One day in the grid: three concentric rings, the weekday above and the date below. The chosen day shows a pale pill. */
@Composable
private fun RowScope.DayRingCell(
    figure: HistoryFigures,
    weekday: String,
    number: String,
    progress: List<Float>,
    isSelected: Boolean,
    spoken: String,
    onClick: () -> Unit,
) {
    Column(
        Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = spoken
                selected = isSelected
            }
            .padding(vertical = FitSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FitSpace.xs),
    ) {
        Text(weekday, style = MaterialTheme.typography.labelSmall, color = FitColors.subtle, maxLines = 1)
        FitRings(
            progress,
            listOf(FitTone.Ember.vivid, FitTone.Leaf.vivid, FitTone.Water.vivid),
            Modifier.size(40.dp),
            stroke = 4.dp,
            gap = 1.dp,
            tracks = listOf(FitTone.Ember.ringTrack, FitTone.Leaf.ringTrack, FitTone.Water.ringTrack),
        )
        Box(
            Modifier.clip(CircleShape).background(if (isSelected) FitTone.Leaf.soft else Color.Transparent)
                .padding(horizontal = FitSpace.xs, vertical = FitSpace.xs),
        ) {
            Text(
                number, style = MaterialTheme.typography.labelLarge.tabularDigits, fontWeight = FontWeight.ExtraBold,
                color = if (isSelected) FitTone.Leaf.solid else FitColors.ink, maxLines = 1,
            )
        }
    }
}

/** A coloured dot and its name, for the ring legend. */
@Composable
private fun LegendDot(tone: FitTone, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
        Box(Modifier.size(10.dp).background(tone.vivid, CircleShape))
        Text(label, style = MaterialTheme.typography.labelMedium, color = FitColors.subtle)
    }
}

/** Bars for the chosen measure over the 14 days, with the average and the goal line. Tapping a bar picks its day. */
@Composable
private fun FitHistoryBarsCard(
    figures: List<HistoryFigures>,
    values: List<Float>,
    goal: Float?,
    tone: FitTone,
    title: String,
    valueText: (Int) -> String,
    selected: Int,
    onDay: (Int) -> Unit,
) {
    val average = if (values.isEmpty()) 0 else values.average().roundToInt()
    val averageText = stringResource(R.string.fitday_average, valueText(average))
    val goalText = goal?.let { stringResource(R.string.fitday_goal_line, valueText(it.roundToInt())) }
    val description = listOfNotNull(title, averageText, goalText).joinToString(". ")
    FitCard(Modifier.fillMaxWidth(), padding = FitSpace.lg, spacing = FitSpace.md) {
        CardTitle(title)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.sm), verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            Text(averageText, style = MaterialTheme.typography.bodyMedium.tabularDigits, color = FitColors.subtle)
            if (goalText != null) Text(goalText, style = MaterialTheme.typography.bodyMedium.tabularDigits, color = FitColors.subtle)
        }
        FitBarChart(
            values = values,
            description = description,
            tone = tone,
            labels = figures.map { it.date.dayOfMonth.toString() },
            goal = goal,
            highlight = 13 - selected,
            chartHeight = 150.dp,
            onSelect = { index -> onDay(13 - index) },
        )
    }
}

/**
 * The 14 days as rows, newest first. Each row shows the day, its workout, steps and food. The chosen row opens its
 * details in place.
 */
@Composable
private fun FitHistoryDaysCard(
    figures: List<HistoryFigures>,
    workouts: List<OutdoorWorkoutSnapshot>,
    selected: Int,
    loaded: Pair<LocalDate, FitnessSnapshot>?,
    onDay: (Int) -> Unit,
) {
    val fullDate = rememberFitFullDate()
    val dayLabel = rememberFitDate("EEEd")
    val format = rememberFitFormat()
    val todayText = stringResource(R.string.today)
    val noWorkouts = stringResource(R.string.fitday_no_workouts)
    val kmUnit = stringResource(R.string.fitness_kilometres_unit)
    val selectedText = stringResource(R.string.fitday_selected)
    FitCard(Modifier.fillMaxWidth().testTag("fitness_history_days"), padding = FitSpace.lg, spacing = 0.dp) {
        for (ago in 0..13) {
            val figure = figures[13 - ago]
            val isSelected = ago == selected
            val first = figure.date
            val workout = workouts.startedOn(first).firstOrNull()
            val workoutLine = if (workout == null) noWorkouts else {
                val km = (workout.distanceMeters / 1000.0).toFloat().displayAmount()
                "${workoutTypeLabel(workout.type)} · $km $kmUnit"
            }
            val name = if (ago == 0) todayText else dayLabel(first)
            val spoken = buildString {
                append(fullDate(first)).append(". ").append(workoutLine).append(". ")
                append(format(figure.steps)).append(". ").append(format(figure.calories.roundToInt()))
                if (isSelected) append(". ").append(selectedText)
            }
            Row(
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { onDay(ago) }
                    .clearAndSetSemantics {
                        contentDescription = spoken
                        this.selected = isSelected
                    }
                    .padding(vertical = FitSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name, Modifier.width(92.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = FitColors.ink, maxLines = 1)
                Column(Modifier.weight(1f)) {
                    Text(
                        workoutLine, style = MaterialTheme.typography.bodySmall,
                        color = FitColors.subtle, maxLines = 1,
                    )
                }
                Text(
                    format(figure.steps), style = MaterialTheme.typography.titleSmall.tabularDigits,
                    fontWeight = FontWeight.ExtraBold, color = FitTone.Ember.solid,
                )
                Spacer(Modifier.width(FitSpace.md))
                Text(
                    format(figure.calories.roundToInt()), style = MaterialTheme.typography.titleSmall.tabularDigits,
                    fontWeight = FontWeight.ExtraBold, color = FitTone.Leaf.solid,
                )
            }
            if (isSelected) FitHistoryDayDetails(date = first, loaded = loaded, workouts = workouts)
            if (ago < 13) Box(Modifier.fillMaxWidth().height(1.dp).background(FitColors.hairline))
        }
    }
}

@Composable
private fun CardTitle(title: String) {
    Text(
        title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold,
        color = FitColors.ink, modifier = Modifier.semantics { heading() },
    )
}
