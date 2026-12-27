// Draws readable 14-day activity and nutrition history graphs.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private data class HistorySeries(
    val name: String,
    val color: Color,
    val values: List<Float>,
)

private data class ChartAxisScale(
    val maximum: Float,
    val increment: Float,
) {
    val labelsDescending: List<Float>
        get() {
            val intervalCount = (maximum / increment).roundToInt().coerceAtLeast(1)
            return (intervalCount downTo 0).map { interval -> increment * interval }
        }
}

/**
 * Draws the fitness history charts for the fitness cover.
 *
 * @param full Includes the title and the steps chart. The history page leaves both out, since it already shows them.
 */
@Composable
internal fun FitnessHistoryCharts(days: List<FitnessHistoryDay>, full: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (full) {
            FitnessHistoryHeader()
            FitnessStepsHistoryCard(days)
        }
        FitnessDistanceHistoryCard(days)
        FitnessCaloriesHistoryCard(days)
        FitnessMacrosHistoryCard(days)
    }
}

/**
 * Renders the header section introducing the fitness history charts screen.
 */
@Composable
private fun FitnessHistoryHeader() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.fitness_history_title),
            style = MaterialTheme.typography.titleLarge,
            color = FitColors.ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.fitness_history_description),
            style = MaterialTheme.typography.bodyMedium,
            color = FitColors.subtle,
        )
    }
}

/**
 * Renders the daily step count bar chart card.
 *
 * @param days Daily history entries to plot, in date order.
 */
@Composable
private fun FitnessStepsHistoryCard(days: List<FitnessHistoryDay>) {
    val stepsUnit = stringResource(R.string.fitness_steps_unit)
    HistoryLineChartCard(
        title = stringResource(R.string.fitness_steps),
        unit = stepsUnit,
        tone = FitTone.Ember,
        days = days,
        series = listOf(
            HistorySeries(
                stringResource(R.string.fitness_steps),
                FitTone.Ember.vivid,
                days.map { it.steps.toFloat() },
            )
        ),
        valueText = { it.roundToInt().toString() },
        useBars = true,
    )
}

/**
 * Renders the daily walking or running distance bar chart card.
 *
 * @param days Daily history entries to plot, in date order.
 */
@Composable
private fun FitnessDistanceHistoryCard(days: List<FitnessHistoryDay>) {
    val kilometresUnit = stringResource(R.string.fitness_kilometres_unit)
    HistoryLineChartCard(
        title = stringResource(R.string.distance),
        unit = kilometresUnit,
        tone = FitTone.Leaf,
        days = days,
        series = listOf(
            HistorySeries(
                stringResource(R.string.distance),
                FitTone.Leaf.vivid,
                days.map(FitnessHistoryDay::distanceKm),
            )
        ),
        valueText = { String.format(Locale.ROOT, "%.2f", it) },
        useBars = true,
    )
}

/**
 * Renders the daily calories burned versus consumed bar chart card.
 *
 * @param days Daily history entries to plot, in date order.
 */
@Composable
private fun FitnessCaloriesHistoryCard(days: List<FitnessHistoryDay>) {
    val kilocaloriesUnit = stringResource(R.string.fitness_kilocalories_unit)
    HistoryLineChartCard(
        title = stringResource(R.string.calories),
        unit = kilocaloriesUnit,
        tone = FitTone.Ember,
        days = days,
        series = listOf(
            HistorySeries(
                stringResource(R.string.fitness_calories_burned),
                FitTone.Ember.vivid,
                days.map(FitnessHistoryDay::caloriesBurned),
            ),
            HistorySeries(
                stringResource(R.string.fitness_calories_eaten),
                FitTone.Leaf.vivid,
                days.map(FitnessHistoryDay::caloriesEaten),
            ),
        ),
        valueText = { it.roundToInt().toString() },
        useBars = true,
    )
}

/**
 * Renders the daily protein, carbohydrate, and fat macronutrient breakdown chart card.
 *
 * @param days Daily history entries to plot, in date order.
 */
@Composable
private fun FitnessMacrosHistoryCard(days: List<FitnessHistoryDay>) {
    val gramsUnit = stringResource(R.string.fitness_grams_unit)
    HistoryLineChartCard(
        title = stringResource(R.string.fitness_macros),
        unit = gramsUnit,
        tone = FitTone.Slate,
        days = days,
        series = listOf(
            HistorySeries(
                stringResource(R.string.protein),
                FitTone.Water.vivid,
                days.map(FitnessHistoryDay::proteinGrams),
            ),
            HistorySeries(
                stringResource(R.string.fitness_carbs),
                FitTone.Ember.vivid,
                days.map(FitnessHistoryDay::carbohydrateGrams),
            ),
            HistorySeries(
                stringResource(R.string.fat),
                FitTone.Slate.vivid,
                days.map(FitnessHistoryDay::fatGrams),
            ),
        ),
        valueText = { it.roundToInt().toString() },
        useBars = false,
    )
}

/**
 * Groups a graph, its legend, and the latest values for one fitness measure.
 *
 * @param title Heading shown above the chart card.
 * @param valueText Formats a raw series value for the legend and labels.
 * @param useBars Whether to use bars.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryLineChartCard(
    title: String,
    unit: String,
    days: List<FitnessHistoryDay>,
    series: List<HistorySeries>,
    valueText: (Float) -> String,
    useBars: Boolean,
    tone: FitTone,
) {
    val highestValue = series.maxOfOrNull { line -> line.values.maxOrNull() ?: 0f }
        ?.coerceAtLeast(1f) ?: 1f
    val axisScale = calculateChartAxisScale(highestValue)
    val chartDescription = pluralStringResource(
        R.plurals.fitness_chart_description,
        days.size,
        title,
        days.size,
    )
    val averageDescriptions = series.map { line ->
        val average = if (line.values.isEmpty()) 0f else line.values.average().toFloat()
        stringResource(
            R.string.fitness_chart_average,
            line.name,
            valueText(average),
            unit,
        )
    }
    val overviewDescription = buildString {
        append(chartDescription)
        append(' ')
        averageDescriptions.forEach { average ->
            append(average)
            append(' ')
        }
    }

    val empty = series.all { line -> line.values.none { it > 0f } }
    FitCard(Modifier.fillMaxWidth(), spacing = FitSpace.md) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
                contentDescription = overviewDescription
            },
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.fitness_history_daily_total),
                    color = FitColors.subtle,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (!empty) FitChip(
                stringResource(R.string.fitness_history_max, valueText(highestValue), unit),
                tone,
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            series.forEach { line -> HistoryLegendItem(line, unit, valueText) }
        }

        if (empty) Text(
            stringResource(R.string.fitness_fitpages_no_history),
            color = FitColors.subtle,
            style = MaterialTheme.typography.bodyMedium,
        )

        else {
            HistoryChart(
                series = series,
                axisScale = axisScale,
                description = chartDescription,
                useBars = useBars,
                valueText = valueText,
            )
            HistoryDateAxis(days)
        }
    }
}

/**
 * Names one line in the graph and shows its latest recorded value.
 *
 * @param valueText Formats the latest value of the series for display.
 */
@Composable
private fun HistoryLegendItem(
    series: HistorySeries,
    unit: String,
    valueText: (Float) -> String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Spacer(Modifier.size(12.dp).background(series.color, CircleShape))
        Column {
            Text(series.name, color = FitColors.ink, style = MaterialTheme.typography.labelMedium)
            Text(
                stringResource(
                    R.string.fitness_history_latest,
                    valueText(series.values.lastOrNull() ?: 0f),
                    unit,
                ),
                color = FitColors.subtle,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

/**
 * Draws the graph lines or bars and labels its vertical scale.
 *
 * @param useBars Whether to use bars.
 * @param valueText Formats axis and label values for display.
 */
@Composable
private fun HistoryChart(
    series: List<HistorySeries>,
    axisScale: ChartAxisScale,
    description: String,
    useBars: Boolean,
    valueText: (Float) -> String,
) {
    val fontScale = LocalDensity.current.fontScale
    // Bars and lines grow from the baseline the first time the chart shows.
    val reveal = rememberFitProgress(1f)
    Row(Modifier.fillMaxWidth().height(160.dp * fontScale.coerceAtLeast(1f))) {
        Column(
            modifier = Modifier.width(52.dp * fontScale.coerceIn(1f, 1.65f)).fillMaxHeight().padding(vertical = 8.dp)
                .clearAndSetSemantics { },
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End,
        ) {
            // Put the largest scale label at the top of the graph.
            axisScale.labelsDescending.forEach { axisValue ->
                Text(
                    text = valueText(axisValue),
                    color = FitColors.subtle,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        val chartGridColor = FitColors.hairline
        Canvas(
            modifier = Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics {
                contentDescription = description
            }
        ) {
            val horizontalPadding = 6.dp.toPx()
            val verticalPadding = 8.dp.toPx()
            val chartWidth = size.width - horizontalPadding * 2f
            val chartHeight = size.height - verticalPadding * 2f

            val axisLabels = axisScale.labelsDescending
            // Draw a guide line beside every vertical-axis label.
            axisLabels.forEachIndexed { index, _ ->
                val y = verticalPadding + chartHeight * index / (axisLabels.size - 1).coerceAtLeast(1).toFloat()
                drawLine(
                    color = chartGridColor,
                    start = Offset(horizontalPadding, y),
                    end = Offset(size.width - horizontalPadding, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            // Distance and calorie charts use bars to compare each day.
            if (useBars) {
                drawHistoryBars(
                    series,
                    axisScale.maximum / reveal.value.coerceAtLeast(.001f),
                    horizontalPadding,
                    verticalPadding,
                    chartWidth,
                    chartHeight,
                )
                return@Canvas
            }

            // Draw one colored line for each measure in the chart.
            series.forEach { line ->
                if (line.values.isEmpty()) return@forEach
                val path = Path()
                // Place each reading at its matching day on the graph.
                line.values.forEachIndexed { index, value ->
                    val fraction = if (line.values.size == 1) 0.5f else {
                        index.toFloat() / (line.values.size - 1).toFloat()
                    }
                    val x = horizontalPadding + chartWidth * fraction
                    val safeValue = value.takeIf(Float::isFinite)?.coerceAtLeast(0f) ?: 0f
                    val y = verticalPadding + chartHeight * (1f - reveal.value * safeValue / axisScale.maximum)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = line.color,
                    style = Stroke(
                        width = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                // Mark the daily readings so they are easy to pick out.
                line.values.forEachIndexed { index, value ->
                    val fraction = if (line.values.size == 1) 0.5f else {
                        index.toFloat() / (line.values.size - 1).toFloat()
                    }
                    val x = horizontalPadding + chartWidth * fraction
                    val safeValue = value.takeIf(Float::isFinite)?.coerceAtLeast(0f) ?: 0f
                    val y = verticalPadding + chartHeight * (1f - reveal.value * safeValue / axisScale.maximum)
                    drawCircle(line.color, radius = 3.dp.toPx(), center = Offset(x, y))
                }
            }
        }
    }
}

/**
 * Fitness history graphs, chooses readable, even Y-axis increments instead of arbitrary fractions.
 */
private fun calculateChartAxisScale(highestValue: Float): ChartAxisScale {
    val safeHighest = highestValue.takeIf(Float::isFinite)?.coerceAtLeast(1f) ?: 1f
    val roughIncrement = safeHighest / 5f
    val magnitude = 10f.pow(floor(log10(roughIncrement)))
    val normalizedIncrement = roughIncrement / magnitude
    val roundedIncrement = when {
        normalizedIncrement <= 1f -> 1f
        normalizedIncrement <= 2f -> 2f
        normalizedIncrement <= 2.5f -> 2.5f
        normalizedIncrement <= 5f -> 5f
        else -> 10f
    }
    val increment = roundedIncrement * magnitude
    val maximum = ceil(safeHighest / increment) * increment
    return ChartAxisScale(maximum = maximum, increment = increment)
}

/**
 * Draws separate bars for each daily measure in the fitness history chart.
 *
 * @receiver The drawing scope for the history chart.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHistoryBars(
    series: List<HistorySeries>,
    highestValue: Float,
    horizontalPadding: Float,
    verticalPadding: Float,
    chartWidth: Float,
    chartHeight: Float,
) {
    val dayCount = series.maxOfOrNull { it.values.size } ?: return
    if (dayCount == 0) return
    val groupWidth = chartWidth / dayCount.toFloat()
    val barCount = series.size.coerceAtLeast(1)
    val barWidth = (groupWidth * 0.7f / barCount).coerceAtLeast(2.dp.toPx())

    // Give each measure its own position inside the day's bar group.
    series.forEachIndexed { seriesIndex, line ->
        // Skip empty readings and draw the rest from the chart baseline.
        line.values.forEachIndexed { dayIndex, rawValue ->
            val value = rawValue.takeIf(Float::isFinite)?.coerceAtLeast(0f) ?: 0f
            if (value == 0f) return@forEachIndexed
            val centreOffset = (seriesIndex - (barCount - 1) / 2f) * barWidth
            val x = horizontalPadding + groupWidth * (dayIndex + 0.5f) + centreOffset
            val baseline = verticalPadding + chartHeight
            val top = verticalPadding + chartHeight * (1f - value / highestValue)
            drawLine(
                color = line.color,
                start = Offset(x, baseline),
                end = Offset(x, top),
                strokeWidth = barWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Labels the first, middle, and last day shown in the graph.
 */
@Composable
private fun HistoryDateAxis(days: List<FitnessHistoryDay>) {
    if (days.isEmpty()) return
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = DateTimeFormatter.ofPattern("MMM d", locale)
    val middle = days[days.lastIndex / 2].date.format(dateFormat)
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
        Spacer(Modifier.width(50.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(days.first().date.format(dateFormat), color = FitColors.subtle, style = MaterialTheme.typography.labelSmall)
            Text(middle, color = FitColors.subtle, style = MaterialTheme.typography.labelSmall)
            Text(days.last().date.format(dateFormat), color = FitColors.subtle, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/**
 * The activity page's leading card: today's steps in a thick coral ring, with distance and energy beside it.
 *
 * @param snapshot Fitness snapshot with today's totals and recent history.
 */
@Composable
internal fun FitnessActivityDashboard(snapshot: FitnessSnapshot) {
    val distance = FitnessMath.distanceKm(snapshot.stepsToday, snapshot.profile.heightCm)
    val burned = FitnessMath.walkingCalories(snapshot.stepsToday, snapshot.profile)
    val progress = (
        snapshot.stepsToday.toFloat() / snapshot.profile.stepGoal.coerceAtLeast(1)
    ).coerceIn(0f, 1f)
    val description = pluralStringResource(
        R.plurals.fitness_activity_dashboard_description,
        snapshot.stepsToday,
        snapshot.stepsToday,
        distance,
        burned,
    )

    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val ring: @Composable (Modifier) -> Unit = { modifier ->
        FitRing(progress, modifier.size(160.dp), FitTone.Ember, stroke = 16.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FitNumber(snapshot.stepsToday, style = MaterialTheme.typography.headlineMedium, color = FitColors.ink)
                Text(
                    stringResource(R.string.fitness_steps_unit), color = FitColors.subtle,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
    val metrics: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(FitSpace.md)) {
            DashboardMetric(
                Icons.Outlined.Route, FitTone.Leaf,
                String.format(Locale.ROOT, "%.2f", distance),
                stringResource(R.string.fitness_kilometres_unit),
            )
            DashboardMetric(
                Icons.Outlined.LocalFireDepartment, FitTone.Ember,
                burned.roundToInt().toString(),
                stringResource(R.string.fitness_kilocalories_unit),
            )
        }
    }
    FitHero(Modifier.clearAndSetSemantics { contentDescription = description }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FitSpace.lg)) {
            Text(
                stringResource(R.string.daily_activity),
                color = FitColors.ink,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            if (large) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ring(Modifier) }
                metrics(Modifier.fillMaxWidth())
            } else Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FitSpace.lg),
            ) {
                ring(Modifier)
                metrics(Modifier.weight(1f))
            }
        }
    }
}

/**
 * One metric on the activity card: a pale icon square, the value and its unit.
 *
 * @param label Caption shown beside the value.
 */
@Composable
private fun DashboardMetric(icon: ImageVector, tone: FitTone, value: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.md)) {
        FitIconBadge(icon, tone, size = 44.dp)
        Column {
            Text(value, color = FitColors.ink, style = MaterialTheme.typography.headlineSmall.tabularDigits, fontWeight = FontWeight.ExtraBold)
            Text(label, color = FitColors.subtle, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * The distance, calories and macros charts, shown below the history page's day list.
 *
 * @param days Daily history entries to plot, in date order.
 */
@Composable
internal fun FitnessHistoryMoreCharts(days: List<FitnessHistoryDay>) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        FitnessDistanceHistoryCard(days)
        FitnessCaloriesHistoryCard(days)
        FitnessMacrosHistoryCard(days)
    }
}
